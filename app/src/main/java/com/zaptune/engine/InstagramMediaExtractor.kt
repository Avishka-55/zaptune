package com.zaptune.engine

import android.net.Uri
import android.text.Html
import com.zaptune.youtube.YouTubeSessionConfig
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Lightweight, zero-login native Kotlin extractor for public Instagram photo
 * posts, multi-photo carousels, and mixed image+video carousels.
 *
 * Extraction layers (tried in order so changes on one endpoint don't break it):
 * 1. Public captioned embed page (`/p/<code>/embed/captioned/`) — parses
 *    `contextJSON` (full sidecar carousel + highest-res `display_resources`)
 *    and falls back to embedded HTML `<img>`/`<video>` tags.
 * 2. Public JSON endpoint (`/p/<code>/?__a=1&__d=dis`) — recovers full-res
 *    `image_versions2.candidates` / `carousel_media` when embed is incomplete.
 * 3. Post page Open Graph tags (`og:image`, `og:video`, `og:title`) — last
 *    resort fallback for single-image posts.
 *
 * Always selects the largest pixel area URL (never the preview thumbnail) and
 * downloads original bytes with zero re-compression.
 */
object InstagramMediaExtractor {

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Mobile Safari/537.36"

    private const val DESKTOP_UA = YouTubeSessionConfig.DESKTOP_WEB_UA
    private const val IG_WEB_APP_ID = "936619743392459"

    data class MediaItem(
        val index: Int, // 0-based position in the post
        val mediaUrl: String, // Always highest available resolution
        val thumbUrl: String, // Smaller URL for fast preview strip loading
        val isVideo: Boolean,
        val width: Int = 0,
        val height: Int = 0
    ) {
        val resolutionLabel: String
            get() {
                if (width > 0 && height > 0) {
                    val shortSide = minOf(width, height)
                    return if (isVideo) "${shortSide}p" else "${width}×${height}"
                }
                return if (isVideo) "MP4" else "HD"
            }
    }

    data class Post(
        val shortcode: String,
        val canonicalUrl: String,
        val title: String,
        val author: String,
        val items: List<MediaItem>
    ) {
        val imageCount: Int get() = items.count { !it.isVideo }
        val videoCount: Int get() = items.count { it.isVideo }
        val hasImages: Boolean get() = items.any { !it.isVideo }
        val isCarousel: Boolean get() = items.size > 1
    }

    data class Result(
        val post: Post? = null,
        val errorMessage: String? = null,
        val requiresLogin: Boolean = false
    )

    fun isInstagramUrl(url: String): Boolean {
        val host = try {
            Uri.parse(url.trim()).host?.lowercase(Locale.US)
                ?.removePrefix("www.")
                ?.removePrefix("m.")
        } catch (_: Exception) {
            null
        } ?: return false
        return host == "instagram.com" || host == "instagr.am"
    }

    /**
     * Returns true for Instagram post/share links that may contain photos or
     * carousels (`/p/`, `/share/p/`, `/share/<token>`). Pure `/reel/` links go
     * straight to the existing video sheet for instant response.
     */
    fun isPhotoOrCarouselCandidate(url: String): Boolean {
        if (!isInstagramUrl(url)) return false
        val path = try {
            Uri.parse(url.trim()).path?.lowercase(Locale.US).orEmpty()
        } catch (_: Exception) {
            return false
        }
        return path.contains("/p/") ||
            path.startsWith("/share/")
    }

    fun isReelOrVideoUrl(url: String): Boolean {
        if (!isInstagramUrl(url)) return false
        val path = try {
            Uri.parse(url.trim()).path?.lowercase(Locale.US).orEmpty()
        } catch (_: Exception) {
            return false
        }
        return path.contains("/reel/") || path.contains("/reels/") || path.contains("/tv/")
    }

    /** Extracts a post shortcode from `/p/<code>`, `/<user>/p/<code>`, `/reel/<code>`, etc. */
    fun extractShortcode(url: String): String? {
        val path = try {
            Uri.parse(url.trim()).path.orEmpty()
        } catch (_: Exception) {
            return null
        }
        val match = Regex("""/(?:p|reel|reels|tv)/([A-Za-z0-9_-]{5,30})""").find(path)
        return match?.groupValues?.getOrNull(1)
    }

    /**
     * Resolves Instagram share redirects (e.g. `instagram.com/share/p/...`) and
     * extracts best-quality photos/videos. Always call off the main thread.
     */
    fun extract(rawUrl: String): Result {
        val trimmed = rawUrl.trim()
        if (!isInstagramUrl(trimmed)) {
            return Result(errorMessage = "Not an Instagram link.")
        }

        val canonicalUrl = resolveRedirectIfNeeded(trimmed)
        val shortcode = extractShortcode(canonicalUrl)
            ?: extractShortcode(trimmed)
            ?: return Result(
                errorMessage = if (canonicalUrl.contains("/stories/", ignoreCase = true)) {
                    "Instagram Stories require login. Public posts and carousels are supported."
                } else {
                    "Couldn't detect an Instagram post ID from this link."
                },
                requiresLogin = canonicalUrl.contains("/stories/", ignoreCase = true)
            )

        val cleanPostUrl = "https://www.instagram.com/p/$shortcode/"
        var sawLoginWall = false
        var sawRateLimit = false
        var bestPartial: Post? = null

        // Layer 1: Captioned embed page (most reliable anonymous endpoint)
        val embedOutcome = fetchEmbedCaptioned(shortcode, cleanPostUrl)
        if (embedOutcome.requiresLogin) sawLoginWall = true
        if (embedOutcome.rateLimited) sawRateLimit = true
        embedOutcome.post?.let { post ->
            if (post.items.isNotEmpty()) {
                // If it's already a carousel or has multiple items, prefer it immediately
                // unless we want to double-check for higher-res image_versions2? Embed
                // contextJSON already ships full-res display_resources (1080/1440px)!
                if (post.items.size > 1 || post.items.first().width >= 640) {
                    return Result(post = post)
                }
                bestPartial = post
            }
        }

        // Layer 2: Public JSON endpoint (`?__a=1&__d=dis`)
        val jsonOutcome = fetchPublicJson(shortcode, cleanPostUrl)
        if (jsonOutcome.requiresLogin) sawLoginWall = true
        if (jsonOutcome.rateLimited) sawRateLimit = true
        jsonOutcome.post?.let { post ->
            if (post.items.isNotEmpty()) {
                val chosen = pickRicherPost(bestPartial, post)
                if (chosen != null) return Result(post = chosen)
            }
        }

        // Layer 3: Main post page Open Graph fallback (single image/video)
        val ogOutcome = fetchOpenGraphFallback(shortcode, cleanPostUrl)
        if (ogOutcome.requiresLogin) sawLoginWall = true
        if (ogOutcome.rateLimited) sawRateLimit = true
        ogOutcome.post?.let { post ->
            if (post.items.isNotEmpty()) {
                val chosen = pickRicherPost(bestPartial, post)
                if (chosen != null) return Result(post = chosen)
            }
        }

        bestPartial?.let { return Result(post = it) }

        val err = when {
            sawLoginWall ->
                "This post may be private or require Instagram login. Public posts and carousels work without login."
            sawRateLimit ->
                "Instagram temporarily limited requests. Please wait a moment and try again."
            else ->
                "Couldn't load images from this Instagram post. It may be private, deleted, or temporarily blocked."
        }
        return Result(errorMessage = err, requiresLogin = sawLoginWall)
    }

    /** Generates a clean, collision-free filename inside `Downloads/ZapTune/Instagram`. */
    fun fileNameForSlide(
        shortcode: String,
        slideIndex: Int,
        totalSlides: Int,
        mediaUrl: String,
        isVideo: Boolean
    ): String {
        val safeCode = shortcode.replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifBlank { "post" }
        val ext = extensionForUrl(mediaUrl, isVideo)
        return if (totalSlides <= 1) {
            "instagram_$safeCode.$ext"
        } else {
            val num = (slideIndex + 1).toString().padStart(if (totalSlides >= 100) 3 else 2, '0')
            "instagram_${safeCode}_$num.$ext"
        }
    }

    fun extensionForUrl(url: String, isVideo: Boolean): String {
        if (isVideo) return "mp4"
        // Instagram CDN often keeps ".png" in the path while transcoding via ?stp=dst-jpg / dst-webp
        val stp = try {
            Uri.parse(url).getQueryParameter("stp")?.lowercase(Locale.US).orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (stp.contains("dst-jpg") || stp.contains("dst-jpeg")) return "jpg"
        if (stp.contains("dst-webp")) return "webp"
        if (stp.contains("dst-png")) return "png"
        val path = try {
            Uri.parse(url).path?.lowercase(Locale.US).orEmpty()
        } catch (_: Exception) {
            url.substringBefore('?').lowercase(Locale.US)
        }
        return when {
            path.endsWith(".png") -> "png"
            path.endsWith(".webp") -> "webp"
            path.endsWith(".gif") -> "gif"
            path.endsWith(".jpeg") || path.endsWith(".jpg") -> "jpg"
            else -> "jpg"
        }
    }

    private data class LayerOutcome(
        val post: Post? = null,
        val requiresLogin: Boolean = false,
        val rateLimited: Boolean = false
    )

    private fun pickRicherPost(a: Post?, b: Post?): Post? {
        if (a == null) return b
        if (b == null) return a
        if (b.items.size != a.items.size) {
            return if (b.items.size > a.items.size) b else a
        }
        val aArea = a.items.sumOf { (it.width.toLong() * it.height.toLong()) }
        val bArea = b.items.sumOf { (it.width.toLong() * it.height.toLong()) }
        return if (bArea >= aArea) b else a
    }

    private fun resolveRedirectIfNeeded(url: String): String {
        if (!url.contains("/share/", ignoreCase = true) && !url.contains("instagr.am", ignoreCase = true)) {
            return url
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            YouTubeSessionConfig.anonymousOkHttpClient.newCall(req).execute().use { resp ->
                resp.request.url.toString().ifBlank { url }
            }
        } catch (_: Exception) {
            url
        }
    }

    private fun fetchEmbedCaptioned(shortcode: String, canonicalUrl: String): LayerOutcome {
        val embedUrl = "https://www.instagram.com/p/$shortcode/embed/captioned/"
        val headerProfiles = listOf(
            // Profile 1: Cross-site iframe navigation (returns full contextJSON + all carousel slides)
            mapOf(
                "User-Agent" to DESKTOP_UA,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "en-US,en;q=0.9",
                "Sec-Fetch-Dest" to "iframe",
                "Sec-Fetch-Mode" to "navigate",
                "Sec-Fetch-Site" to "cross-site"
            ),
            // Profile 2: Minimal UA fallback (also serves embed HTML if iframe headers ever change)
            mapOf(
                "User-Agent" to "Mozilla/5.0",
                "Accept" to "text/html,*/*;q=0.8",
                "Accept-Language" to "en-US,en;q=0.9"
            )
        )
        var sawLogin = false
        var sawRateLimit = false
        for (headers in headerProfiles) {
            try {
                val reqBuilder = Request.Builder().url(embedUrl)
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                YouTubeSessionConfig.anonymousOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 429) {
                        sawRateLimit = true
                        return@use
                    }
                    val finalUrl = resp.request.url.toString()
                    if (finalUrl.contains("/accounts/login", ignoreCase = true)) {
                        sawLogin = true
                        return@use
                    }
                    val html = resp.body?.string().orEmpty()
                    if (html.isBlank()) return@use

                    val parsedFromContext = parseEmbedContextJson(html, shortcode, canonicalUrl)
                    if (parsedFromContext != null && parsedFromContext.items.isNotEmpty()) {
                        return LayerOutcome(post = parsedFromContext)
                    }

                    val parsedFromHtml = parseEmbedHtmlFallback(html, shortcode, canonicalUrl)
                    if (parsedFromHtml != null && parsedFromHtml.items.isNotEmpty()) {
                        return LayerOutcome(post = parsedFromHtml)
                    }

                    if (html.contains("EmbedIsBroken", ignoreCase = false) ||
                        html.contains("This post is private", ignoreCase = true) ||
                        html.contains("login_and_signup_page", ignoreCase = true)
                    ) {
                        sawLogin = true
                    }
                }
            } catch (_: Exception) {
            }
        }
        return LayerOutcome(requiresLogin = sawLogin, rateLimited = sawRateLimit)
    }

    private fun parseEmbedContextJson(html: String, shortcode: String, canonicalUrl: String): Post? {
        // Format A: "contextJSON":"{\"context\":...}"
        val contextString = extractJsonStringField(html, "contextJSON")
            ?.let { unescapeJsonString(it) }
        if (!contextString.isNullOrBlank()) {
            try {
                val root = JSONObject(contextString)
                val gqlData = root.optJSONObject("gql_data")
                val media = gqlData?.optJSONObject("shortcode_media")
                    ?: root.optJSONObject("shortcode_media")
                if (media != null) {
                    val post = parseGraphqlShortcodeMedia(media, shortcode, canonicalUrl)
                    if (post != null && post.items.isNotEmpty()) return post
                }
            } catch (_: Exception) {
            }
        }

        // Format B: window.__additionalDataLoaded('extra', {"graphql":{"shortcode_media":{...}}})
        val marker = "__additionalDataLoaded"
        val idx = html.indexOf(marker)
        if (idx >= 0) {
            val startBrace = html.indexOf('{', idx)
            if (startBrace >= 0) {
                val jsonText = extractBalancedJsonObject(html, startBrace)
                if (!jsonText.isNullOrBlank()) {
                    try {
                        val root = JSONObject(jsonText)
                        val media = root.optJSONObject("graphql")?.optJSONObject("shortcode_media")
                            ?: root.optJSONObject("shortcode_media")
                        if (media != null) {
                            val post = parseGraphqlShortcodeMedia(media, shortcode, canonicalUrl)
                            if (post != null && post.items.isNotEmpty()) return post
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return null
    }

    private fun parseEmbedHtmlFallback(html: String, shortcode: String, canonicalUrl: String): Post? {
        val items = mutableListOf<MediaItem>()

        // Video embed tag if present
        val videoMatch = Regex("""<video[^>]+src="([^"]+)"""", RegexOption.IGNORE_CASE).find(html)
        val videoUrl = videoMatch?.groupValues?.getOrNull(1)?.let { unescapeHtmlUrl(it) }
        val posterUrl = Regex("""<video[^>]+poster="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)?.let { unescapeHtmlUrl(it) }

        if (!videoUrl.isNullOrBlank() && isValidMediaUrl(videoUrl)) {
            items.add(
                MediaItem(
                    index = 0,
                    mediaUrl = videoUrl,
                    thumbUrl = posterUrl?.takeIf { isValidMediaUrl(it) } ?: videoUrl,
                    isVideo = true
                )
            )
        } else {
            // Collect EmbeddedMediaImage tag(s) — pick largest srcset candidate when present!
            val imgTagRegex = Regex(
                """<img[^>]*class="[^"]*EmbeddedMediaImage[^"]*"[^>]*>""",
                RegexOption.IGNORE_CASE
            )
            imgTagRegex.findAll(html).forEach { match ->
                val tag = match.value
                val src = Regex("""\bsrc="([^"]+)"""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.getOrNull(1)?.let { unescapeHtmlUrl(it) }
                    .orEmpty()
                val srcset = Regex("""\bsrcset="([^"]+)"""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.getOrNull(1)?.let { unescapeHtmlUrl(it) }
                    .orEmpty()
                val bestSrc = pickBestFromSrcset(srcset) ?: src.takeIf { isValidMediaUrl(it) }
                if (!bestSrc.isNullOrBlank() && items.none { it.mediaUrl == bestSrc }) {
                    items.add(
                        MediaItem(
                            index = items.size,
                            mediaUrl = bestSrc,
                            thumbUrl = src.takeIf { isValidMediaUrl(it) } ?: bestSrc,
                            isVideo = false
                        )
                    )
                }
            }
        }

        if (items.isEmpty()) return null

        val author = Regex("""class="UsernameText"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)?.let { unescapeHtml(it).trim() }.orEmpty()
        val caption = Regex("""class="Caption"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("""<a[^>]*class="CaptionUsername"[^>]*>.*?</a>""", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("""<[^>]+>"""), " ")
            ?.let { unescapeHtml(it).replace(Regex("""\s+"""), " ").trim() }
            .orEmpty()
            .take(140)

        val title = caption.ifBlank {
            if (author.isNotBlank()) "Post by @$author"
            else if (items.size > 1) "Instagram Carousel" else "Instagram Photo"
        }

        return Post(
            shortcode = shortcode,
            canonicalUrl = canonicalUrl,
            title = title,
            author = if (author.isNotBlank()) "@$author" else "Instagram",
            items = items
        )
    }

    private fun fetchPublicJson(shortcode: String, canonicalUrl: String): LayerOutcome {
        return try {
            val apiUrl = "https://www.instagram.com/p/$shortcode/?__a=1&__d=dis"
            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "application/json,text/plain,*/*")
                .header("X-IG-App-ID", IG_WEB_APP_ID)
                .header("Referer", canonicalUrl)
                .build()
            YouTubeSessionConfig.anonymousOkHttpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) return LayerOutcome(rateLimited = true)
                if (resp.code == 401 || resp.code == 403 ||
                    resp.request.url.toString().contains("/accounts/login", ignoreCase = true)
                ) {
                    return LayerOutcome(requiresLogin = true)
                }
                val body = resp.body?.string().orEmpty().trim()
                if (!body.startsWith("{")) return LayerOutcome()
                val root = JSONObject(body)

                // Shape 1: graphql.shortcode_media
                val gqlMedia = root.optJSONObject("graphql")?.optJSONObject("shortcode_media")
                    ?: root.optJSONObject("shortcode_media")
                if (gqlMedia != null) {
                    val post = parseGraphqlShortcodeMedia(gqlMedia, shortcode, canonicalUrl)
                    if (post != null && post.items.isNotEmpty()) return LayerOutcome(post = post)
                }

                // Shape 2: items[0] (v1 media JSON)
                val firstItem = root.optJSONArray("items")?.optJSONObject(0)
                if (firstItem != null) {
                    val post = parseV1MediaItem(firstItem, shortcode, canonicalUrl)
                    if (post != null && post.items.isNotEmpty()) return LayerOutcome(post = post)
                }

                LayerOutcome()
            }
        } catch (_: Exception) {
            LayerOutcome()
        }
    }

    private fun fetchOpenGraphFallback(shortcode: String, canonicalUrl: String): LayerOutcome {
        return try {
            val req = Request.Builder()
                .url(canonicalUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            YouTubeSessionConfig.anonymousOkHttpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) return LayerOutcome(rateLimited = true)
                val finalUrl = resp.request.url.toString()
                if (finalUrl.contains("/accounts/login", ignoreCase = true)) {
                    return LayerOutcome(requiresLogin = true)
                }
                val html = resp.body?.string().orEmpty()
                if (html.isBlank()) return LayerOutcome()

                val ogVideo = extractMetaProperty(html, "og:video")
                    ?.takeIf { isValidMediaUrl(it) }
                val ogImage = extractMetaProperty(html, "og:image")
                    ?.takeIf { isValidMediaUrl(it) }
                val ogTitle = extractMetaProperty(html, "og:title").orEmpty().trim()
                val ogDesc = extractMetaProperty(html, "og:description").orEmpty().trim()

                val items = mutableListOf<MediaItem>()
                if (ogVideo != null) {
                    items.add(
                        MediaItem(
                            index = 0,
                            mediaUrl = ogVideo,
                            thumbUrl = ogImage ?: ogVideo,
                            isVideo = true
                        )
                    )
                } else if (ogImage != null) {
                    items.add(
                        MediaItem(
                            index = 0,
                            mediaUrl = ogImage,
                            thumbUrl = ogImage,
                            isVideo = false
                        )
                    )
                }
                if (items.isEmpty()) return LayerOutcome()

                val title = cleanCaption(ogTitle.ifBlank { ogDesc })
                    .ifBlank { "Instagram Photo" }
                LayerOutcome(
                    post = Post(
                        shortcode = shortcode,
                        canonicalUrl = canonicalUrl,
                        title = title,
                        author = "Instagram",
                        items = items
                    )
                )
            }
        } catch (_: Exception) {
            LayerOutcome()
        }
    }

    private fun parseGraphqlShortcodeMedia(
        media: JSONObject,
        shortcode: String,
        canonicalUrl: String
    ): Post? {
        val owner = media.optJSONObject("owner")
        val username = owner?.optString("username").orEmpty().trim()
        val caption = media.optJSONObject("edge_media_to_caption")
            ?.optJSONArray("edges")
            ?.optJSONObject(0)
            ?.optJSONObject("node")
            ?.optString("text")
            .orEmpty()
            .let { cleanCaption(it) }

        val items = mutableListOf<MediaItem>()
        val sidecarEdges = media.optJSONObject("edge_sidecar_to_children")
            ?.optJSONArray("edges")

        if (sidecarEdges != null && sidecarEdges.length() > 0) {
            for (i in 0 until sidecarEdges.length()) {
                val node = sidecarEdges.optJSONObject(i)?.optJSONObject("node") ?: continue
                parseGraphqlNode(node, items.size)?.let { items.add(it) }
            }
        } else {
            parseGraphqlNode(media, 0)?.let { items.add(it) }
        }

        if (items.isEmpty()) return null
        val fallbackTitle = when {
            username.isNotBlank() && items.size > 1 -> "Carousel by @$username"
            username.isNotBlank() -> "Post by @$username"
            items.size > 1 -> "Instagram Carousel"
            else -> "Instagram Photo"
        }
        return Post(
            shortcode = media.optString("shortcode").ifBlank { shortcode },
            canonicalUrl = canonicalUrl,
            title = caption.ifBlank { fallbackTitle },
            author = if (username.isNotBlank()) "@$username" else "Instagram",
            items = items
        )
    }

    private fun parseGraphqlNode(node: JSONObject, index: Int): MediaItem? {
        val isVideo = node.optBoolean("is_video", false)
        val videoUrl = node.optString("video_url").takeIf { isValidMediaUrl(it) }

        val resources = node.optJSONArray("display_resources") ?: JSONArray()
        var bestImgUrl: String? = null
        var bestW = 0
        var bestH = 0
        var bestArea = -1L

        var thumbUrl: String? = null
        var thumbBestDiff = Int.MAX_VALUE

        for (i in 0 until resources.length()) {
            val r = resources.optJSONObject(i) ?: continue
            val src = r.optString("src").takeIf { isValidMediaUrl(it) } ?: continue
            val w = r.optInt("config_width", 0)
            val h = r.optInt("config_height", 0)
            val area = if (w > 0 && h > 0) w.toLong() * h.toLong() else 0L
            if (area > bestArea || bestImgUrl == null) {
                bestArea = area
                bestImgUrl = src
                bestW = w
                bestH = h
            }
            if (w > 0) {
                val diff = kotlin.math.abs(w - 480)
                if (diff < thumbBestDiff) {
                    thumbBestDiff = diff
                    thumbUrl = src
                }
            }
        }

        val displayUrl = node.optString("display_url").takeIf { isValidMediaUrl(it) }
        val dims = node.optJSONObject("dimensions")
        val dimW = dims?.optInt("width", 0) ?: 0
        val dimH = dims?.optInt("height", 0) ?: 0
        if (bestImgUrl == null && displayUrl != null) {
            bestImgUrl = displayUrl
            bestW = dimW
            bestH = dimH
        } else if (bestW == 0 && dimW > 0) {
            bestW = dimW
            bestH = dimH
        }

        val finalThumb = thumbUrl ?: node.optString("thumbnail_src").takeIf { isValidMediaUrl(it) }
            ?: displayUrl ?: bestImgUrl

        return if (isVideo && videoUrl != null) {
            MediaItem(
                index = index,
                mediaUrl = videoUrl,
                thumbUrl = finalThumb ?: videoUrl,
                isVideo = true,
                width = dimW.takeIf { it > 0 } ?: bestW,
                height = dimH.takeIf { it > 0 } ?: bestH
            )
        } else if (bestImgUrl != null) {
            MediaItem(
                index = index,
                mediaUrl = bestImgUrl,
                thumbUrl = finalThumb ?: bestImgUrl,
                isVideo = false,
                width = bestW,
                height = bestH
            )
        } else {
            null
        }
    }

    private fun parseV1MediaItem(
        item: JSONObject,
        shortcode: String,
        canonicalUrl: String
    ): Post? {
        val username = item.optJSONObject("user")?.optString("username").orEmpty().trim()
        val caption = item.optJSONObject("caption")?.optString("text").orEmpty()
            .let { cleanCaption(it) }

        val items = mutableListOf<MediaItem>()
        val carousel = item.optJSONArray("carousel_media")
        if (carousel != null && carousel.length() > 0) {
            for (i in 0 until carousel.length()) {
                val slide = carousel.optJSONObject(i) ?: continue
                parseV1Node(slide, items.size)?.let { items.add(it) }
            }
        } else {
            parseV1Node(item, 0)?.let { items.add(it) }
        }

        if (items.isEmpty()) return null
        val fallbackTitle = when {
            username.isNotBlank() && items.size > 1 -> "Carousel by @$username"
            username.isNotBlank() -> "Post by @$username"
            items.size > 1 -> "Instagram Carousel"
            else -> "Instagram Photo"
        }
        return Post(
            shortcode = item.optString("code").ifBlank { shortcode },
            canonicalUrl = canonicalUrl,
            title = caption.ifBlank { fallbackTitle },
            author = if (username.isNotBlank()) "@$username" else "Instagram",
            items = items
        )
    }

    private fun parseV1Node(node: JSONObject, index: Int): MediaItem? {
        val candidates = node.optJSONObject("image_versions2")?.optJSONArray("candidates")
        var bestImgUrl: String? = null
        var bestW = 0
        var bestH = 0
        var bestArea = -1L
        var thumbUrl: String? = null
        var thumbDiff = Int.MAX_VALUE

        if (candidates != null) {
            for (i in 0 until candidates.length()) {
                val c = candidates.optJSONObject(i) ?: continue
                val url = c.optString("url").takeIf { isValidMediaUrl(it) } ?: continue
                val w = c.optInt("width", 0)
                val h = c.optInt("height", 0)
                val area = w.toLong() * h.toLong()
                if (area > bestArea || bestImgUrl == null) {
                    bestArea = area
                    bestImgUrl = url
                    bestW = w
                    bestH = h
                }
                if (w > 0) {
                    val diff = kotlin.math.abs(w - 480)
                    if (diff < thumbDiff) {
                        thumbDiff = diff
                        thumbUrl = url
                    }
                }
            }
        }

        val videoVersions = node.optJSONArray("video_versions")
        var bestVideoUrl: String? = null
        var bestVidW = 0
        var bestVidH = 0
        var bestVidArea = -1L
        if (videoVersions != null) {
            for (i in 0 until videoVersions.length()) {
                val v = videoVersions.optJSONObject(i) ?: continue
                val url = v.optString("url").takeIf { isValidMediaUrl(it) } ?: continue
                val w = v.optInt("width", 0)
                val h = v.optInt("height", 0)
                val area = w.toLong() * h.toLong()
                if (area > bestVidArea || bestVideoUrl == null) {
                    bestVidArea = area
                    bestVideoUrl = url
                    bestVidW = w
                    bestVidH = h
                }
            }
        }

        val isVideo = node.optInt("media_type", 1) == 2 || bestVideoUrl != null
        return if (isVideo && bestVideoUrl != null) {
            MediaItem(
                index = index,
                mediaUrl = bestVideoUrl,
                thumbUrl = thumbUrl ?: bestImgUrl ?: bestVideoUrl,
                isVideo = true,
                width = bestVidW.takeIf { it > 0 } ?: bestW,
                height = bestVidH.takeIf { it > 0 } ?: bestH
            )
        } else if (bestImgUrl != null) {
            MediaItem(
                index = index,
                mediaUrl = bestImgUrl,
                thumbUrl = thumbUrl ?: bestImgUrl,
                isVideo = false,
                width = bestW,
                height = bestH
            )
        } else {
            null
        }
    }

    private fun extractMetaProperty(html: String, property: String): String? {
        val esc = Regex.escape(property)
        val patterns = listOf(
            Regex("""<meta[^>]+(?:property|name)="$esc"[^>]+content="([^"]*)"""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content="([^"]*)"[^>]+(?:property|name)="$esc"""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val raw = p.find(html)?.groupValues?.getOrNull(1)
            if (!raw.isNullOrBlank()) {
                return unescapeHtmlUrl(raw)
            }
        }
        return null
    }

    private fun pickBestFromSrcset(srcset: String): String? {
        if (srcset.isBlank()) return null
        var bestUrl: String? = null
        var bestWidth = -1
        for (entry in srcset.split(',')) {
            val parts = entry.trim().split(Regex("""\s+"""))
            val url = parts.firstOrNull()?.takeIf { isValidMediaUrl(it) } ?: continue
            val width = parts.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0
            if (width >= bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun extractJsonStringField(text: String, key: String): String? {
        // Linear O(n) scanner avoids regex backtracking / StackOverflowError on large contextJSON payloads.
        val needle = "\"$key\""
        var searchFrom = 0
        while (searchFrom < text.length) {
            val keyIdx = text.indexOf(needle, searchFrom)
            if (keyIdx < 0) return null
            var i = keyIdx + needle.length
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length || text[i] != ':') {
                searchFrom = keyIdx + needle.length
                continue
            }
            i++
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length || text[i] != '"') {
                searchFrom = i
                continue
            }
            val start = i + 1
            var j = start
            var escaped = false
            while (j < text.length) {
                val ch = text[j]
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    return text.substring(start, j)
                }
                j++
            }
            return null
        }
        return null
    }

    private fun unescapeJsonString(escaped: String): String {
        return try {
            JSONObject("{\"v\":\"$escaped\"}").getString("v")
        } catch (_: Exception) {
            escaped
                .replace("\\/", "/")
                .replace("\\\"", "\"")
                .replace("\\u0026", "&")
                .replace("\\u003C", "<")
                .replace("\\u003E", ">")
                .replace("\\\\", "\\")
        }
    }

    private fun extractBalancedJsonObject(text: String, startIndex: Int): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIndex until text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(startIndex, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun isValidMediaUrl(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val lower = url.lowercase(Locale.US)
        if (lower.contains("static.cdninstagram.com")) return false
        if (lower.contains("rsrc.php")) return false
        return true
    }

    private fun cleanCaption(raw: String): String {
        return raw.replace(Regex("""\s+"""), " ")
            .trim()
            .take(140)
    }

    private fun unescapeHtmlUrl(raw: String): String {
        return raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&#x2F;", "/")
            .trim()
    }

    @Suppress("DEPRECATION")
    private fun unescapeHtml(raw: String): String {
        return try {
            Html.fromHtml(raw).toString()
        } catch (_: Exception) {
            unescapeHtmlUrl(raw)
        }
    }
}
