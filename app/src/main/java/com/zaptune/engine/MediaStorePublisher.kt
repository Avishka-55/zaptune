package com.zaptune.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Publishes a finished download from the app's private staging dir into the
 * public Downloads folder, so the user can find it in their Files app.
 *
 * API 29+ (scoped storage, including his Android 10 device): inserts into
 * MediaStore.Downloads with RELATIVE_PATH Download/ZapTune, using the
 * IS_PENDING dance so the file only appears once fully written. Below
 * API 29, falls back to a plain copy into the public Downloads dir
 * (WRITE_EXTERNAL_STORAGE is already declared with maxSdk 28).
 *
 * Not yet wired into DownloadService: the service needs to know the final
 * output filename first (runner final-path reporting, TODO) so it can
 * publish exactly the file that just finished, rather than everything in
 * staging.
 */
object MediaStorePublisher {

    private const val TAG = "MediaStorePublisher"

    /**
     * Copy [stagedFile] to Downloads/ZapTune, or to
     * Downloads/ZapTune/[subfolder] when one is given (playlist
     * downloads land in a folder named after the playlist). Returns
     * its Uri, or null.
     */
    fun publish(
        context: Context,
        stagedFile: File,
        displayName: String,
        subfolder: String? = null
    ): Uri? {
        val preferSd = DownloadPrefs.isSdCardStorageSelected(context)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (preferSd) {
                    val sdVolume = findSdCardVolumeName(context)
                    if (sdVolume != null) {
                        val sdUri = try {
                            publishScoped(context, stagedFile, displayName, subfolder, sdVolume)
                        } catch (e: Exception) {
                            Log.w(TAG, "SD card publish failed on volume=$sdVolume; falling back to Main storage", e)
                            null
                        }
                        if (sdUri != null) return sdUri
                    } else {
                        Log.w(TAG, "SD card selected but unavailable; falling back to Main storage")
                    }
                }
                publishScoped(
                    context,
                    stagedFile,
                    displayName,
                    subfolder,
                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
            } else {
                publishLegacy(context, stagedFile, displayName, subfolder, preferSd)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Publish failed", e)
            null
        }
    }

    /** Returns the removable SD card MediaStore volume name on Android 10+, or null if absent. */
    fun findSdCardVolumeName(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val volumes = MediaStore.getExternalVolumeNames(context)
            volumes.firstOrNull { vol ->
                !vol.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY, ignoreCase = true) &&
                    !vol.equals("internal", ignoreCase = true) &&
                    vol.isNotBlank()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Returns the app's removable SD card Downloads dir for Android 5–9 (no SAF required). */
    fun findSdCardAppDownloadsDir(context: Context): File? {
        return try {
            val dirs = context.getExternalFilesDirs(Environment.DIRECTORY_DOWNLOADS) ?: return null
            dirs.firstOrNull { dir ->
                dir != null &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP &&
                    try {
                        Environment.isExternalStorageRemovable(dir) &&
                            Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
                    } catch (_: Exception) {
                        false
                    }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isSdCardAvailable(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            findSdCardVolumeName(context) != null
        } else {
            findSdCardAppDownloadsDir(context) != null
        }
    }

    fun sdCardFreeBytes(context: Context): Long? {
        return try {
            val sdDir = findSdCardAppDownloadsDir(context)
                ?: context.getExternalFilesDirs(null)?.firstOrNull { dir ->
                    dir != null && try {
                        Environment.isExternalStorageRemovable(dir) &&
                            Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
                    } catch (_: Exception) {
                        false
                    }
                }
                ?: return null
            StatFs(sdDir.absolutePath).availableBytes.takeIf { it >= 0L }
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    fun internalFreeBytes(): Long? {
        return try {
            StatFs(Environment.getExternalStorageDirectory().absolutePath)
                .availableBytes
                .takeIf { it >= 0L }
        } catch (_: Exception) {
            null
        }
    }

    fun formatBytesShort(bytes: Long?): String? {
        if (bytes == null || bytes < 0L) return null
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1f GB free", gb)
            else -> String.format(Locale.US, "%.0f MB free", bytes / (1024.0 * 1024.0))
        }
    }

    fun storageLocationStatus(context: Context): String {
        val sdSelected = DownloadPrefs.isSdCardStorageSelected(context)
        val sdReady = isSdCardAvailable(context)
        return when {
            sdSelected && sdReady -> {
                val free = formatBytesShort(sdCardFreeBytes(context))
                val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    "SD Card · Download/ZapTune"
                } else {
                    "SD Card · ZapTune app folder"
                }
                if (free != null) "$base · $free" else base
            }
            sdSelected && !sdReady -> {
                "SD Card not found — using Main storage"
            }
            else -> {
                val free = formatBytesShort(internalFreeBytes())
                if (free != null) "Main storage · Downloads/ZapTune · $free"
                else "Main storage · Downloads/ZapTune"
            }
        }
    }

    /** Publish a SAF content:// document URI (e.g. WhatsApp Status on Android 11+) into Downloads/ZapTune. */
    fun publishUri(
        context: Context,
        sourceUri: Uri,
        displayName: String,
        subfolder: String? = null
    ): Uri? {
        return try {
            val tmp = File(context.cacheDir, "status_tmp_${System.currentTimeMillis()}_$displayName")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            } ?: return null
            val res = publish(context, tmp, displayName, subfolder)
            tmp.delete()
            res
        } catch (e: Exception) {
            Log.e(TAG, "Publish URI failed", e)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun publishScoped(
        context: Context,
        stagedFile: File,
        displayName: String,
        subfolder: String?,
        volumeName: String = MediaStore.VOLUME_EXTERNAL_PRIMARY
    ): Uri? {
        val resolver = context.contentResolver
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/ZapTune" +
            (subfolder?.let { "/" + sanitizeSubfolder(it) } ?: "")
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeFor(displayName))
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(volumeName)
        val uri = resolver.insert(collection, values)
            ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(stagedFile).use { input ->
                    input.copyTo(out)
                }
            } ?: run {
                resolver.delete(uri, null, null)
                return null
            }
            val done = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
            return uri
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun publishLegacy(
        context: Context,
        stagedFile: File,
        displayName: String,
        subfolder: String?,
        preferSd: Boolean
    ): Uri? {
        val baseDir = if (preferSd) {
            findSdCardAppDownloadsDir(context)
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }
        var dir = File(baseDir, "ZapTune")
        if (!subfolder.isNullOrBlank()) {
            val cleanRel = sanitizeSubfolder(subfolder)
            cleanRel.split('/').filter { it.isNotBlank() }.forEach { seg ->
                dir = File(dir, seg)
            }
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val dest = File(dir, displayName)
        stagedFile.copyTo(dest, overwrite = true)
        return Uri.fromFile(dest)
    }

    /**
     * Sanitize a single folder segment or a nested relative path (e.g.
     * "YouTube/My Playlist" or "YouTube/Audio") so it can never escape
     * Downloads/ZapTune via "..", backslashes, or illegal filename chars.
     */
    fun sanitizeSubfolder(path: String): String {
        val segments = path.replace('\\', '/')
            .split('/')
            .map { sanitizeSegment(it) }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
        return if (segments.isEmpty()) "Playlist" else segments.joinToString("/")
    }

    fun sanitizeSegment(segment: String): String {
        return segment
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "-")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
            .take(80)
    }

    /** Detect the platform folder name from a download URL (created only on demand). */
    fun platformFolderForUrl(url: String): String {
        val host = try {
            Uri.parse(url).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: ""
        } catch (_: Exception) {
            ""
        }
        return when {
            host == "youtu.be" || host.endsWith("youtube.com") -> "YouTube"
            host.endsWith("tiktok.com") -> "TikTok"
            host.endsWith("instagram.com") || host == "instagr.am" -> "Instagram"
            host.endsWith("facebook.com") || host == "fb.watch" || host == "fb.com" -> "Facebook"
            host == "x.com" || host.endsWith(".x.com") || host.endsWith("twitter.com") || host == "t.co" -> "X"
            host.endsWith("reddit.com") || host == "redd.it" || host == "v.redd.it" -> "Reddit"
            host.endsWith("soundcloud.com") -> "SoundCloud"
            host.endsWith("vimeo.com") -> "Vimeo"
            host.endsWith("dailymotion.com") || host == "dai.ly" -> "Dailymotion"
            host.endsWith("twitch.tv") -> "Twitch"
            host.endsWith("pinterest.com") || host == "pin.it" -> "Pinterest"
            host.endsWith("snapchat.com") -> "Snapchat"
            host.endsWith("threads.net") || host.endsWith("threads.com") -> "Threads"
            else -> "Other"
        }
    }

    /**
     * Option 2B folder layout under Downloads/ZapTune/ (created on-demand):
     * - YouTube single audio  -> YouTube/Audio
     * - YouTube single video  -> YouTube/Video
     * - YouTube playlist      -> YouTube/<Playlist Title>
     * - Other platforms       -> <Platform> (or <Platform>/<Playlist Title>)
     */
    fun targetSubfolder(url: String, audioOnly: Boolean, playlistSubfolder: String?): String {
        val platform = platformFolderForUrl(url)
        val cleanPl = playlistSubfolder?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { sanitizeSubfolder(it) }
        return when {
            cleanPl != null -> "$platform/$cleanPl"
            platform == "YouTube" -> if (audioOnly) "YouTube/Audio" else "YouTube/Video"
            else -> platform
        }
    }

    fun mimeFor(displayName: String): String {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        com.zaptune.AudioFormats.mimeForExtension(ext)?.let { return it }
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }
    }
}
