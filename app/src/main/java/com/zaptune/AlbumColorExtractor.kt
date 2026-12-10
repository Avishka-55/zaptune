package com.zaptune

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

/**
 * Ultra-fast (~0.6ms), zero-dependency multi-color extractor for album covers
 * and YouTube thumbnails. Samples a 24x24 scaled copy, extracts primary +
 * secondary vibrant hue buckets, and derives:
 * - eye-friendly darkened backdrop + secondary glow for Now Playing / Lyrics
 * - crisp high-contrast UI accents for BOTH Dark Mode and Daylight Light Mode
 *   so text, tabs, progress bars, and buttons always stay razor-sharp.
 */
object AlbumColorExtractor {

    data class ThemeColors(
        val backdrop: Int,
        val lyricsBackdrop: Int,
        val waveAccent: Int,
        val secondaryBackdrop: Int = Color.parseColor("#2A1628"),
        val uiAccentDark: Int = Color.parseColor("#FF7A18"),
        val uiAccentLight: Int = Color.parseColor("#EA580C"),
        val secondaryAccentDark: Int = Color.parseColor("#FF3D77"),
        val secondaryAccentLight: Int = Color.parseColor("#E11D60"),
        val ambientTintDark: Int = Color.parseColor("#FF7A18"),
        val ambientTintLight: Int = Color.parseColor("#FFE4D0")
    )

    val DEFAULT = ThemeColors(
        backdrop = Color.parseColor("#1A172B"),
        lyricsBackdrop = Color.parseColor("#131120"),
        waveAccent = Color.parseColor("#FF7A18"),
        secondaryBackdrop = Color.parseColor("#2B1628"),
        uiAccentDark = Color.parseColor("#FF7A18"),
        uiAccentLight = Color.parseColor("#EA580C"),
        secondaryAccentDark = Color.parseColor("#FF3D77"),
        secondaryAccentLight = Color.parseColor("#E11D60"),
        ambientTintDark = Color.parseColor("#FF7A18"),
        ambientTintLight = Color.parseColor("#FFE4D0")
    )

    fun extract(bitmap: Bitmap?): ThemeColors {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return DEFAULT
        }
        return try {
            val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            val pixels = IntArray(24 * 24)
            small.getPixels(pixels, 0, 24, 0, 0, 24, 24)
            if (small !== bitmap) small.recycle()

            // 18 hue buckets (20 deg each) weighted by saturation & mid-brightness
            val bucketWeight = FloatArray(18)
            val bucketR = FloatArray(18)
            val bucketG = FloatArray(18)
            val bucketB = FloatArray(18)
            var fallbackR = 0f
            var fallbackG = 0f
            var fallbackB = 0f
            var fallbackWeight = 0f
            val hsv = FloatArray(3)

            for (px in pixels) {
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                Color.RGBToHSV(r, g, b, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                if (v < 0.08f) continue
                fallbackR += r
                fallbackG += g
                fallbackB += b
                fallbackWeight += 1f
                if (sat < 0.14f || (v > 0.97f && sat < 0.25f)) continue

                val bucket = ((hsv[0] / 20f).toInt()).coerceIn(0, 17)
                val w = (0.35f + sat * 1.4f) * (0.4f + v * 0.6f)
                bucketWeight[bucket] += w
                bucketR[bucket] += r * w
                bucketG[bucket] += g * w
                bucketB[bucket] += b * w
            }

            var bestIdx = -1
            var bestW = 0f
            for (i in 0 until 18) {
                if (bucketWeight[i] > bestW) {
                    bestW = bucketWeight[i]
                    bestIdx = i
                }
            }

            // Pick a distinct secondary vibrant hue (>= 2 buckets / 40 deg away) for multi-color glow
            var secondIdx = -1
            var secondW = 0f
            if (bestIdx >= 0) {
                for (i in 0 until 18) {
                    val dist = minOf(abs(i - bestIdx), 18 - abs(i - bestIdx))
                    if (dist >= 2 && bucketWeight[i] > secondW) {
                        secondW = bucketWeight[i]
                        secondIdx = i
                    }
                }
            }

            val baseR: Int
            val baseG: Int
            val baseB: Int
            if (bestIdx >= 0 && bestW > 0.5f) {
                baseR = (bucketR[bestIdx] / bestW).toInt().coerceIn(0, 255)
                baseG = (bucketG[bestIdx] / bestW).toInt().coerceIn(0, 255)
                baseB = (bucketB[bestIdx] / bestW).toInt().coerceIn(0, 255)
            } else if (fallbackWeight > 0f) {
                baseR = (fallbackR / fallbackWeight).toInt().coerceIn(0, 255)
                baseG = (fallbackG / fallbackWeight).toInt().coerceIn(0, 255)
                baseB = (fallbackB / fallbackWeight).toInt().coerceIn(0, 255)
            } else {
                return DEFAULT
            }

            Color.RGBToHSV(baseR, baseG, baseB, hsv)
            val hue = hsv[0]
            val sat = hsv[1]
            val isNeutralCover = sat < 0.16f

            // Secondary hue: from 2nd distinct cover bucket, or analogous +30 deg shift
            val secHue: Float
            val secSat: Float
            if (secondIdx >= 0 && secondW > bestW * 0.16f) {
                val sr = (bucketR[secondIdx] / secondW).toInt().coerceIn(0, 255)
                val sg = (bucketG[secondIdx] / secondW).toInt().coerceIn(0, 255)
                val sb = (bucketB[secondIdx] / secondW).toInt().coerceIn(0, 255)
                val sHsv = FloatArray(3)
                Color.RGBToHSV(sr, sg, sb, sHsv)
                secHue = sHsv[0]
                secSat = sHsv[1].coerceIn(0.35f, 0.80f)
            } else {
                secHue = (hue + 32f) % 360f
                secSat = sat.coerceIn(0.32f, 0.72f)
            }

            // Rich darkened backdrop for Now Playing white text readability
            val isBrightHue = hue in 40f..170f
            val maxV = if (isBrightHue) 0.42f else 0.38f
            val minV = 0.20f
            val bgHsv = floatArrayOf(
                hue,
                sat.coerceIn(0.28f, 0.72f),
                max(minV, hsv[2] * 0.50f).coerceAtMost(maxV)
            )
            val backdrop = Color.HSVToColor(bgHsv)

            val secondaryBackdrop = Color.HSVToColor(
                floatArrayOf(
                    secHue,
                    secSat.coerceIn(0.32f, 0.72f),
                    (bgHsv[2] * 0.92f).coerceIn(0.18f, 0.36f)
                )
            )

            // Deeper variant for Full-Screen Live Lyrics readability
            val lyricsBackdrop = Color.HSVToColor(
                floatArrayOf(
                    hue,
                    sat.coerceIn(0.25f, 0.65f),
                    (bgHsv[2] * 0.66f).coerceIn(0.13f, 0.28f)
                )
            )

            // Soft pastel wave/accent tint harmonizing with cover color
            val waveAccent = Color.HSVToColor(
                floatArrayOf(hue, sat.coerceIn(0.20f, 0.48f), 0.94f)
            )

            // High-contrast UI accents for Dynamic Sync across Dark & Daylight Light modes
            val uiAccentDark: Int
            val uiAccentLight: Int
            val secAccentDark: Int
            val secAccentLight: Int
            if (isNeutralCover) {
                // Monochrome/grey cover -> keep refined ZapTune Sunset Orange/Pink
                uiAccentDark = DEFAULT.uiAccentDark
                uiAccentLight = DEFAULT.uiAccentLight
                secAccentDark = DEFAULT.secondaryAccentDark
                secAccentLight = DEFAULT.secondaryAccentLight
            } else {
                // Bright, vivid accent on dark surfaces (especially lifting deep blues/purples)
                val darkV = if (hue in 205f..285f) 0.96f else 0.93f
                val darkS = if (hue in 205f..285f) sat.coerceIn(0.55f, 0.76f) else sat.coerceIn(0.58f, 0.85f)
                uiAccentDark = Color.HSVToColor(floatArrayOf(hue, darkS, darkV))

                // Deeper, richer accent on white/off-white Daylight Light surfaces (crisp legibility)
                val lightV = if (hue in 38f..175f) 0.66f else 0.78f
                val lightS = sat.coerceIn(0.68f, 0.92f)
                uiAccentLight = Color.HSVToColor(floatArrayOf(hue, lightS, lightV))

                val secDarkV = if (secHue in 205f..285f) 0.95f else 0.90f
                secAccentDark = Color.HSVToColor(floatArrayOf(secHue, secSat.coerceIn(0.52f, 0.82f), secDarkV))

                val secLightV = if (secHue in 38f..175f) 0.64f else 0.76f
                secAccentLight = Color.HSVToColor(floatArrayOf(secHue, secSat.coerceIn(0.62f, 0.88f), secLightV))
            }

            val ambientTintDark = uiAccentDark
            val ambientTintLight = Color.HSVToColor(
                floatArrayOf(
                    if (isNeutralCover) 24f else hue,
                    0.22f,
                    0.99f
                )
            )

            ThemeColors(
                backdrop = backdrop,
                lyricsBackdrop = lyricsBackdrop,
                waveAccent = waveAccent,
                secondaryBackdrop = secondaryBackdrop,
                uiAccentDark = uiAccentDark,
                uiAccentLight = uiAccentLight,
                secondaryAccentDark = secAccentDark,
                secondaryAccentLight = secAccentLight,
                ambientTintDark = ambientTintDark,
                ambientTintLight = ambientTintLight
            )
        } catch (_: Throwable) {
            DEFAULT
        }
    }
}
