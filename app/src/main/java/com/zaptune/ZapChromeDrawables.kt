package com.zaptune

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Custom Canvas drawables for ZapTune's signature flush curved top navbar,
 * smoked/daylight pill search bar, ambient spotlight backdrop, and multi-color
 * Now Playing backdrop — supporting BOTH Dark & Daylight Light modes plus live
 * Dynamic Album Color Sync.
 */
object ZapChromeDrawables {

    @Volatile
    private var cachedBrandLogo: Bitmap? = null

    private fun withAlpha(color: Int, alphaByte: Int): Int =
        (color and 0x00FFFFFF) or ((alphaByte.coerceIn(0, 255)) shl 24)

    /**
     * Extracts the official ZapTune Z-lightning-music-note foreground mark
     * tightly cropped from ic_launcher_foreground so it renders pixel-exact
     * without adaptive-icon padding.
     */
    fun getTightBrandLogo(context: Context): Bitmap? {
        cachedBrandLogo?.let { if (!it.isRecycled) return it }
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val raw = BitmapFactory.decodeResource(
            context.resources,
            R.mipmap.ic_launcher_foreground,
            opts
        ) ?: return null
        val w = raw.width
        val h = raw.height
        val pixels = IntArray(w * h)
        raw.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val alpha = (pixels[row + x] ushr 24) and 0xFF
                if (alpha > 12) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return raw
        val pad = 2
        val left = (minX - pad).coerceAtLeast(0)
        val top = (minY - pad).coerceAtLeast(0)
        val right = (maxX + pad + 1).coerceAtMost(w)
        val bottom = (maxY + pad + 1).coerceAtMost(h)
        val cropped = Bitmap.createBitmap(raw, left, top, right - left, bottom - top)
        if (cropped !== raw) raw.recycle()
        cachedBrandLogo = cropped
        return cropped
    }

    /**
     * Full-bleed flush top nav bar (square top corners, 32dp curved bottom corners)
     * adapting cleanly to Dark Mode, Daylight Light Mode, and Dynamic Album Color Sync.
     */
    class TopBarGlowDrawable(
        private val density: Float,
        private val isLightMode: Boolean = false
    ) : Drawable() {

        private var accentColor: Int = if (isLightMode) 0xFFEA580C.toInt() else 0xFFFF7A18.toInt()
        private var secondaryColor: Int = if (isLightMode) 0xFFE11D60.toInt() else 0xFFFF3D77.toInt()

        fun setAccentColors(primary: Int, secondary: Int) {
            if (accentColor != primary || secondaryColor != secondary) {
                accentColor = primary
                secondaryColor = secondary
                invalidateSelf()
            }
        }

        private val rect = RectF()
        private val strokeRect = RectF()
        private val arcLeft = RectF()
        private val arcRight = RectF()
        private val clipPath = Path()
        private val bottomArcPath = Path()
        private val matrix = Matrix()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bottomRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.35f * density
            strokeCap = Paint.Cap.ROUND
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            val w = b.width().toFloat()
            val h = b.height().toFloat()
            val bottomRadius = dp(32f).coerceAtMost(h * 0.55f)
            val radii = floatArrayOf(
                0f, 0f,
                0f, 0f,
                bottomRadius, bottomRadius,
                bottomRadius, bottomRadius
            )

            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            clipPath.reset()
            clipPath.addRoundRect(rect, radii, Path.Direction.CW)

            // 1. Body gradient (crisp white-warm in Light mode, midnight indigo in Dark mode)
            if (isLightMode) {
                val warmBottom = ZapThemeManager.blendColors(0xFFFFFFFF.toInt(), accentColor, 0.05f)
                fillPaint.shader = LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFFCFCFE.toInt(), warmBottom),
                    floatArrayOf(0f, 0.6f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                val topBg = ZapThemeManager.blendColors(0xFF232338.toInt(), accentColor, 0.05f)
                val midBg = ZapThemeManager.blendColors(0xFF1D1D2F.toInt(), accentColor, 0.04f)
                val botBg = ZapThemeManager.blendColors(0xFF171726.toInt(), accentColor, 0.06f)
                fillPaint.shader = LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    intArrayOf(topBg, midBg, botBg),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(clipPath, fillPaint)

            // 2. Clipped internal accent blooms
            val save = canvas.save()
            canvas.clipPath(clipPath)

            val brRadius = (h * 0.92f).coerceAtLeast(dp(58f))
            glowPaint.shader = RadialGradient(
                rect.right - dp(2f), rect.bottom - dp(2f),
                brRadius,
                if (isLightMode) {
                    intArrayOf(withAlpha(accentColor, 0x38), withAlpha(secondaryColor, 0x18), withAlpha(accentColor, 0x00))
                } else {
                    intArrayOf(withAlpha(accentColor, 0xC4), withAlpha(accentColor, 0x54), withAlpha(secondaryColor, 0x16), withAlpha(accentColor, 0x00))
                },
                if (isLightMode) floatArrayOf(0f, 0.48f, 1f) else floatArrayOf(0f, 0.34f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(rect.right - dp(2f), rect.bottom - dp(2f), brRadius, glowPaint)

            val blRadius = (h * 0.65f).coerceAtLeast(dp(42f))
            glowPaint.shader = RadialGradient(
                rect.left + dp(4f), rect.bottom - dp(2f),
                blRadius,
                if (isLightMode) {
                    intArrayOf(withAlpha(secondaryColor, 0x1C), withAlpha(accentColor, 0x0A), withAlpha(accentColor, 0x00))
                } else {
                    intArrayOf(withAlpha(accentColor, 0x52), withAlpha(accentColor, 0x18), withAlpha(accentColor, 0x00))
                },
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(rect.left + dp(4f), rect.bottom - dp(2f), blRadius, glowPaint)

            val cx = rect.centerX()
            if (!isLightMode) {
                val centerGrad = RadialGradient(
                    0f, 0f, 1f,
                    intArrayOf(withAlpha(accentColor, 0x62), withAlpha(accentColor, 0x2C), withAlpha(accentColor, 0x0C), withAlpha(accentColor, 0x00)),
                    floatArrayOf(0f, 0.38f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                matrix.reset()
                matrix.setScale(w * 0.32f, dp(14f))
                matrix.postTranslate(cx, rect.bottom)
                centerGrad.setLocalMatrix(matrix)
                glowPaint.shader = centerGrad
                canvas.drawRect(rect.left, rect.bottom - dp(18f), rect.right, rect.bottom, glowPaint)

                val softTint = ZapThemeManager.blendColors(accentColor, Color.WHITE, 0.65f)
                val coreGrad = RadialGradient(
                    0f, 0f, 1f,
                    intArrayOf(withAlpha(softTint, 0xB4), withAlpha(accentColor, 0x5E), withAlpha(accentColor, 0x00)),
                    floatArrayOf(0f, 0.44f, 1f),
                    Shader.TileMode.CLAMP
                )
                matrix.reset()
                matrix.setScale(dp(44f), dp(2.6f))
                matrix.postTranslate(cx, rect.bottom - dp(0.7f))
                coreGrad.setLocalMatrix(matrix)
                glowPaint.shader = coreGrad
                canvas.drawRect(cx - dp(48f), rect.bottom - dp(5f), cx + dp(48f), rect.bottom, glowPaint)
            }
            canvas.restoreToCount(save)

            // 3. Soft glowing bottom rim along bottom-left curve -> bottom -> bottom-right curve
            val halfStroke = bottomRimPaint.strokeWidth * 0.5f
            val r = (bottomRadius - halfStroke).coerceAtLeast(1f)
            strokeRect.set(rect.left + halfStroke, rect.top, rect.right - halfStroke, rect.bottom - halfStroke)
            arcLeft.set(strokeRect.left, strokeRect.bottom - 2f * r, strokeRect.left + 2f * r, strokeRect.bottom)
            arcRight.set(strokeRect.right - 2f * r, strokeRect.bottom - 2f * r, strokeRect.right, strokeRect.bottom)

            bottomArcPath.reset()
            bottomArcPath.moveTo(strokeRect.left, strokeRect.bottom - r - dp(6f))
            bottomArcPath.lineTo(strokeRect.left, strokeRect.bottom - r)
            bottomArcPath.arcTo(arcLeft, 180f, -90f, false)
            bottomArcPath.lineTo(strokeRect.right - r, strokeRect.bottom)
            bottomArcPath.arcTo(arcRight, 90f, -90f, false)
            bottomArcPath.lineTo(strokeRect.right, strokeRect.bottom - r - dp(8f))

            if (isLightMode) {
                bottomRimPaint.shader = LinearGradient(
                    strokeRect.left, strokeRect.bottom, strokeRect.right, strokeRect.bottom,
                    intArrayOf(
                        0xFFDDE0EC.toInt(),
                        withAlpha(accentColor, 0x44),
                        withAlpha(accentColor, 0x72),
                        withAlpha(accentColor, 0x44),
                        withAlpha(accentColor, 0x80)
                    ),
                    floatArrayOf(0f, 0.25f, 0.50f, 0.78f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                val centerTint = ZapThemeManager.blendColors(accentColor, Color.WHITE, 0.72f)
                val midTint = ZapThemeManager.blendColors(accentColor, Color.WHITE, 0.35f)
                bottomRimPaint.shader = LinearGradient(
                    strokeRect.left, strokeRect.bottom, strokeRect.right, strokeRect.bottom,
                    intArrayOf(
                        withAlpha(accentColor, 0x44),
                        withAlpha(accentColor, 0x72),
                        withAlpha(midTint, 0xB0),
                        withAlpha(centerTint, 0xD4),
                        withAlpha(midTint, 0xB0),
                        withAlpha(accentColor, 0x96),
                        withAlpha(accentColor, 0xC4)
                    ),
                    floatArrayOf(0f, 0.18f, 0.42f, 0.50f, 0.58f, 0.82f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(bottomArcPath, bottomRimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            glowPaint.alpha = alpha
            bottomRimPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * Capsule search bar matching Dark Mode, Daylight Light Mode, and Dynamic Color Sync.
     */
    class SearchPillGlowDrawable(
        private val density: Float,
        private val glowInsetYDp: Float = 12f,
        private val isLightMode: Boolean = false
    ) : Drawable() {

        private var accentColor: Int = if (isLightMode) 0xFFEA580C.toInt() else 0xFFFF7A18.toInt()

        fun setAccentColor(primary: Int) {
            if (accentColor != primary) {
                accentColor = primary
                invalidateSelf()
            }
        }

        private val pillRect = RectF()
        private val matrix = Matrix()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
        }
        private val warmRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.3f * density
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            val insetX = dp(1.5f)
            val insetY = dp(glowInsetYDp)
            pillRect.set(b.left + insetX, b.top + insetY, b.right - insetX, b.bottom - insetY)
            if (pillRect.height() <= 0f) return
            val radius = pillRect.height() * 0.5f
            val cx = pillRect.centerX()

            if (isLightMode) {
                // Soft subtle elevation shadow & gentle accent aura below crisp white pill
                val grad = RadialGradient(
                    0f, 0f, 1f,
                    intArrayOf(withAlpha(accentColor, 0x22), withAlpha(0x141522, 0x10), 0x00000000),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                matrix.reset()
                matrix.setScale(pillRect.width() * 0.44f, dp(12f))
                matrix.postTranslate(cx, pillRect.bottom + dp(2f))
                grad.setLocalMatrix(matrix)
                auraPaint.shader = grad
                canvas.drawRect(pillRect.left, pillRect.bottom - dp(4f), pillRect.right, pillRect.bottom + dp(12f), auraPaint)

                fillPaint.shader = LinearGradient(
                    pillRect.left, pillRect.top, pillRect.left, pillRect.bottom,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFFBFCFE.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(pillRect, radius, radius, fillPaint)

                rimPaint.color = 0xFFDCE0EC.toInt()
                canvas.drawRoundRect(pillRect, radius, radius, rimPaint)

                warmRimPaint.shader = LinearGradient(
                    pillRect.left, pillRect.top, pillRect.right, pillRect.top,
                    intArrayOf(0x00000000, withAlpha(accentColor, 0x48), withAlpha(accentColor, 0x70), withAlpha(accentColor, 0x48), 0x00000000),
                    floatArrayOf(0f, 0.28f, 0.50f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(pillRect, radius, radius, warmRimPaint)
                return
            }

            // Dark mode: rich atmospheric flares + dark smoked translucent capsule
            fun drawFlare(cy: Float, rx: Float, ry: Float, centerAlpha: Int) {
                val lightAccent = ZapThemeManager.blendColors(accentColor, Color.WHITE, 0.22f)
                val grad = RadialGradient(
                    0f, 0f, 1f,
                    intArrayOf(
                        withAlpha(lightAccent, centerAlpha),
                        withAlpha(accentColor, centerAlpha * 2 / 5),
                        withAlpha(accentColor, 0)
                    ),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
                matrix.reset()
                matrix.setScale(rx, ry)
                matrix.postTranslate(cx, cy)
                grad.setLocalMatrix(matrix)
                auraPaint.shader = grad
                canvas.drawRect(cx - rx, cy - ry, cx + rx, cy + ry, auraPaint)
            }
            drawFlare(pillRect.top, pillRect.width() * 0.28f, dp(10f), 0x44)
            drawFlare(pillRect.bottom, pillRect.width() * 0.30f, dp(11f), 0x4E)

            fillPaint.shader = LinearGradient(
                pillRect.left, pillRect.top, pillRect.left, pillRect.bottom,
                intArrayOf(0xCC171A28.toInt(), 0xD811131E.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(pillRect, radius, radius, fillPaint)

            rimPaint.color = 0x5CE6ECF8
            canvas.drawRoundRect(pillRect, radius, radius, rimPaint)

            val centerTint = ZapThemeManager.blendColors(accentColor, Color.WHITE, 0.65f)
            val midTint = ZapThemeManager.blendColors(accentColor, Color.WHITE, 0.25f)
            warmRimPaint.shader = LinearGradient(
                pillRect.left, pillRect.top, pillRect.right, pillRect.top,
                intArrayOf(
                    withAlpha(accentColor, 0x00),
                    withAlpha(accentColor, 0x10),
                    withAlpha(midTint, 0x62),
                    withAlpha(centerTint, 0x94),
                    withAlpha(midTint, 0x62),
                    withAlpha(accentColor, 0x10),
                    withAlpha(accentColor, 0x00)
                ),
                floatArrayOf(0f, 0.22f, 0.42f, 0.50f, 0.58f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(pillRect, radius, radius, warmRimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            auraPaint.alpha = alpha
            rimPaint.alpha = alpha
            warmRimPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * Ambient Mesh Spotlight backdrop supporting BOTH Dark Mode and Daylight Light Mode
     * with live Dynamic Album Color Sync.
     */
    class AmbientMeshBackdropDrawable(
        private val isLightMode: Boolean = false
    ) : Drawable() {

        var focusYPx: Float = -1f
            set(value) {
                if (field != value) {
                    field = value
                    invalidateSelf()
                }
            }

        private var accentColor: Int = if (isLightMode) 0xFFEA580C.toInt() else 0xFFFF7A18.toInt()
        private var secondaryColor: Int = if (isLightMode) 0xFFE11D60.toInt() else 0xFFFF3D77.toInt()

        fun setAccentColors(primary: Int, secondary: Int) {
            if (accentColor != primary || secondaryColor != secondary) {
                accentColor = primary
                secondaryColor = secondary
                invalidateSelf()
            }
        }

        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val matrix = Matrix()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return

            val focusY = if (focusYPx > 0f) focusYPx else h * 0.44f

            fun drawAura(cx: Float, cy: Float, rx: Float, ry: Float, colors: IntArray, stops: FloatArray) {
                val grad = RadialGradient(0f, 0f, 1f, colors, stops, Shader.TileMode.CLAMP)
                matrix.reset()
                matrix.setScale(rx, ry)
                matrix.postTranslate(cx, cy)
                grad.setLocalMatrix(matrix)
                orbPaint.shader = grad
                canvas.drawRect(cx - rx, cy - ry, cx + rx, cy + ry, orbPaint)
            }

            if (isLightMode) {
                basePaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0xFFF6F7FB.toInt(), 0xFFF4F5F9.toInt(), 0xFFF1F3F8.toInt()),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(b, basePaint)

                // Whisper-soft daylight pastel aurora behind search pill
                drawAura(
                    cx = w * 0.50f,
                    cy = focusY,
                    rx = w * 0.80f,
                    ry = h * 0.26f,
                    colors = intArrayOf(withAlpha(accentColor, 0x1E), withAlpha(accentColor, 0x0A), withAlpha(accentColor, 0x00)),
                    stops = floatArrayOf(0f, 0.48f, 1f)
                )
                drawAura(
                    cx = w * 0.86f,
                    cy = focusY - h * 0.14f,
                    rx = w * 0.60f,
                    ry = h * 0.22f,
                    colors = intArrayOf(withAlpha(secondaryColor, 0x14), withAlpha(secondaryColor, 0x00)),
                    stops = floatArrayOf(0f, 1f)
                )
                return
            }

            // Dark mode deep canvas with subtle accent-synced ambient tint
            val darkTop = ZapThemeManager.blendColors(0xFF12121E.toInt(), accentColor, 0.04f)
            val darkMid = ZapThemeManager.blendColors(0xFF10101A.toInt(), accentColor, 0.03f)
            val darkBot = ZapThemeManager.blendColors(0xFF0D0D15.toInt(), secondaryColor, 0.02f)
            basePaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(darkTop, darkMid, darkBot),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(b, basePaint)

            // Cool upper-left atmospheric wash
            drawAura(
                cx = w * 0.16f,
                cy = h * 0.22f,
                rx = w * 0.72f,
                ry = h * 0.30f,
                colors = intArrayOf(0x1C5E48FF, 0x093C2E99, 0x0012121C),
                stops = floatArrayOf(0f, 0.52f, 1f)
            )

            // Primary dynamic-synced ambient spotlight behind search bar
            drawAura(
                cx = w * 0.50f,
                cy = focusY,
                rx = w * 0.78f,
                ry = h * 0.26f,
                colors = intArrayOf(
                    withAlpha(accentColor, 0x28),
                    withAlpha(accentColor, 0x12),
                    withAlpha(accentColor, 0x04),
                    withAlpha(accentColor, 0x00)
                ),
                stops = floatArrayOf(0f, 0.42f, 0.74f, 1f)
            )

            // Secondary dynamic aurora drifting near upper-right
            drawAura(
                cx = w * 0.88f,
                cy = focusY - h * 0.14f,
                rx = w * 0.62f,
                ry = h * 0.25f,
                colors = intArrayOf(withAlpha(secondaryColor, 0x1D), withAlpha(secondaryColor, 0x0A), withAlpha(secondaryColor, 0x00)),
                stops = floatArrayOf(0f, 0.50f, 1f)
            )

            // Whisper-soft bottom corner mist behind Quick Sites
            drawAura(
                cx = w * 0.22f,
                cy = h * 0.88f,
                rx = w * 0.68f,
                ry = h * 0.26f,
                colors = intArrayOf(withAlpha(secondaryColor, 0x16), withAlpha(accentColor, 0x08), 0x0012121C),
                stops = floatArrayOf(0f, 0.55f, 1f)
            )
        }

        override fun setAlpha(alpha: Int) {
            basePaint.alpha = alpha
            orbPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            basePaint.colorFilter = colorFilter
            orbPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    /**
     * Multi-color dynamic ambient backdrop for Full-Screen Now Playing & Live Lyrics:
     * blends primary cover color + secondary vibrant cover glow into a deep, readable canvas.
     */
    class DynamicPlayerBackdropDrawable(
        initialPrimary: Int = 0xFF1A172B.toInt(),
        initialSecondary: Int = 0xFF2B1628.toInt()
    ) : Drawable() {

        private var primaryColor: Int = initialPrimary
        private var secondaryColor: Int = initialSecondary

        fun setColors(primary: Int, secondary: Int) {
            if (primaryColor != primary || secondaryColor != secondary) {
                primaryColor = primary
                secondaryColor = secondary
                invalidateSelf()
            }
        }

        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val matrix = Matrix()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return

            val deepBottom = ZapThemeManager.blendColors(primaryColor, 0xFF090A10.toInt(), 0.58f)
            basePaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(primaryColor, ZapThemeManager.blendColors(primaryColor, deepBottom, 0.35f), deepBottom),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(b, basePaint)

            // Secondary cover hue orb on lower-right for lush multi-color depth
            val secOrb = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(withAlpha(secondaryColor, 0x88), withAlpha(secondaryColor, 0x26), withAlpha(secondaryColor, 0x00)),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            matrix.reset()
            matrix.setScale(w * 0.78f, h * 0.30f)
            matrix.postTranslate(w * 0.82f, h * 0.72f)
            secOrb.setLocalMatrix(matrix)
            orbPaint.shader = secOrb
            canvas.drawRect(b, orbPaint)

            // Soft primary lift behind waveform/title
            val primLift = ZapThemeManager.blendColors(primaryColor, Color.WHITE, 0.14f)
            val liftOrb = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(withAlpha(primLift, 0x48), withAlpha(primLift, 0x00)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            matrix.reset()
            matrix.setScale(w * 0.72f, h * 0.24f)
            matrix.postTranslate(w * 0.22f, h * 0.56f)
            liftOrb.setLocalMatrix(matrix)
            orbPaint.shader = liftOrb
            canvas.drawRect(b, orbPaint)
        }

        override fun setAlpha(alpha: Int) {
            basePaint.alpha = alpha
            orbPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            basePaint.colorFilter = colorFilter
            orbPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }
}
