package com.zaptune

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager

/**
 * ZapTune Liquid-Glass Design Kit (Phase 1):
 * Pure-Canvas, zero-dependency frosted/smoked glass drawables matched to
 * ZapTune's Midnight Indigo (#12121C) + Sunset Orange (#FF7A18) / Pink (#FF3D77)
 * palette. Designed for crisp readability and smooth 60fps across API 21..34+,
 * paired with native hardware window blur on Android 12+ (API 31+).
 */
object ZapGlassDrawables {

    /**
     * Reusable smoked-glass card surface with translucent midnight-indigo fill,
     * subtle top inner light sheen, and a crisp top-lit specular glass border.
     */
    class GlassCardDrawable(
        private val density: Float,
        private val cornerRadiusDp: Float = 20f,
        private val accentGlow: Boolean = false,
        private val elevated: Boolean = false
    ) : Drawable() {

        private val rect = RectF()
        private val strokeRect = RectF()
        private val clipPath = Path()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * density
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            val radius = dp(cornerRadiusDp)
            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)

            // 1. Smoked indigo-glass vertical body
            val topColor = if (elevated) 0xDB24253B.toInt() else 0xC4202136.toInt()
            val midColor = if (elevated) 0xD81B1C2E.toInt() else 0xB818192A.toInt()
            val botColor = if (elevated) 0xE2151624.toInt() else 0xC2141523.toInt()
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(topColor, midColor, botColor),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(clipPath, fillPaint)

            val save = canvas.save()
            canvas.clipPath(clipPath)

            // 2. Subtle top liquid-glass reflection sheen
            val sheenHeight = (rect.height() * 0.42f).coerceAtMost(dp(44f))
            sheenPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + sheenHeight,
                intArrayOf(0x1CFFFFFF, 0x08FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + sheenHeight, sheenPaint)

            // 3. Optional warm ZapTune orange/pink accent kiss for active/playing surfaces
            if (accentGlow) {
                val r = (rect.width() * 0.55f).coerceAtLeast(dp(80f))
                glowPaint.shader = RadialGradient(
                    rect.right - dp(12f), rect.bottom,
                    r,
                    intArrayOf(0x36FF7A18, 0x18FF3D77, 0x00FF7A18),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(rect.right - dp(12f), rect.bottom, r, glowPaint)
            }
            canvas.restoreToCount(save)

            // 4. Crisp top-lit glass perimeter rim
            val half = rimPaint.strokeWidth * 0.5f
            strokeRect.set(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
            rimPaint.shader = LinearGradient(
                strokeRect.left, strokeRect.top, strokeRect.left, strokeRect.bottom,
                if (accentGlow) {
                    intArrayOf(0x52FFFFFF, 0x26FFFFFF, 0x42FF7A18)
                } else {
                    intArrayOf(0x42FFFFFF, 0x1EFFFFFF, 0x12FFFFFF)
                },
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(strokeRect, (radius - half).coerceAtLeast(1f), (radius - half).coerceAtLeast(1f), rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            sheenPaint.alpha = alpha
            glowPaint.alpha = alpha
            rimPaint.alpha = alpha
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
     * Apple Music–style floating smoked liquid-glass bottom dock capsule:
     * high-contrast smoked indigo body, luminous top reflection line, and
     * whisper-soft ZapTune orange-pink bottom edge warmth.
     */
    class FloatingGlassDockDrawable(
        private val density: Float,
        private val cornerRadiusDp: Float = 28f
    ) : Drawable() {

        private val rect = RectF()
        private val strokeRect = RectF()
        private val clipPath = Path()
        private val matrix = Matrix()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
        }
        private val topHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.15f * density
            strokeCap = Paint.Cap.ROUND
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            val radius = dp(cornerRadiusDp).coerceAtMost(rect.height() * 0.5f)
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)

            // 1. Rich smoked midnight-indigo glass body (readable over any scrolling content)
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(0xDE222338.toInt(), 0xE6171828.toInt(), 0xEE11121F.toInt()),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(clipPath, fillPaint)

            val save = canvas.save()
            canvas.clipPath(clipPath)

            // 2. Liquid top sheen band
            val sheenH = rect.height() * 0.44f
            sheenPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + sheenH,
                intArrayOf(0x24FFFFFF, 0x0AFFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + sheenH, sheenPaint)

            // 3. Subtle brand sunset-orange + pink internal bottom edge glow
            val cx = rect.centerX()
            val grad = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(0x28FF7A18, 0x16FF3D77, 0x00FF7A18),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            matrix.reset()
            matrix.setScale(rect.width() * 0.46f, rect.height() * 0.55f)
            matrix.postTranslate(cx, rect.bottom + dp(4f))
            grad.setLocalMatrix(matrix)
            auraPaint.shader = grad
            canvas.drawRect(rect, auraPaint)

            canvas.restoreToCount(save)

            // 4. Perimeter glass stroke (top silver-white -> sides cool -> bottom warm kiss)
            val half = rimPaint.strokeWidth * 0.5f
            strokeRect.set(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
            val strokeR = (radius - half).coerceAtLeast(1f)
            rimPaint.shader = LinearGradient(
                strokeRect.left, strokeRect.top, strokeRect.left, strokeRect.bottom,
                intArrayOf(0x52FFFFFF, 0x24FFFFFF, 0x28FF7A18),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(strokeRect, strokeR, strokeR, rimPaint)

            // 5. Crisp centered top specular glint line (Apple Liquid Glass signature)
            val glintHalfW = (rect.width() * 0.28f).coerceAtLeast(dp(40f))
            val y = strokeRect.top + dp(0.3f)
            topHighlightPaint.shader = LinearGradient(
                cx - glintHalfW, y, cx + glintHalfW, y,
                intArrayOf(0x00FFFFFF, 0x62FFFFFF, 0x8AFFFFFF.toInt(), 0x62FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.28f, 0.5f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(cx - glintHalfW, y, cx + glintHalfW, y, topHighlightPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            sheenPaint.alpha = alpha
            auraPaint.alpha = alpha
            rimPaint.alpha = alpha
            topHighlightPaint.alpha = alpha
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
     * Sliding liquid-glass active tab pill lens inside the floating dock:
     * translucent orange-to-pink glow with a luminous top glass rim.
     */
    class GlassActiveTabPillDrawable(
        private val density: Float,
        private val cornerRadiusDp: Float = 22f
    ) : Drawable() {

        private val rect = RectF()
        private val strokeRect = RectF()
        private val clipPath = Path()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.05f * density
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            val radius = dp(cornerRadiusDp).coerceAtMost(rect.height() * 0.5f)
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)

            // Translucent warm sunset orange-to-pink liquid lens
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(0x40FF7A18, 0x34FF5548, 0x2CFF3D77),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(clipPath, fillPaint)

            // Top specular highlight
            val save = canvas.save()
            canvas.clipPath(clipPath)
            sheenPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.48f,
                intArrayOf(0x30FFF3E6, 0x00FFFFFF),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.48f, sheenPaint)
            canvas.restoreToCount(save)

            // Luminous warm glass rim
            val half = rimPaint.strokeWidth * 0.5f
            strokeRect.set(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
            val strokeR = (radius - half).coerceAtLeast(1f)
            rimPaint.shader = LinearGradient(
                strokeRect.left, strokeRect.top, strokeRect.left, strokeRect.bottom,
                intArrayOf(0x78FFC28A, 0x38FF7A18, 0x24FF3D77),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(strokeRect, strokeR, strokeR, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            sheenPaint.alpha = alpha
            rimPaint.alpha = alpha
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
     * Frosted smoked-glass bottom sheet surface (rounded top corners, square bottom)
     * with a crisp top arc specular rim and subtle warm ambient sheen.
     */
    class GlassSheetDrawable(
        private val density: Float,
        private val topRadiusDp: Float = 26f
    ) : Drawable() {

        private val rect = RectF()
        private val arcRectLeft = RectF()
        private val arcRectRight = RectF()
        private val clipPath = Path()
        private val topArcPath = Path()
        private val matrix = Matrix()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f * density
            strokeCap = Paint.Cap.ROUND
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            val r = dp(topRadiusDp).coerceAtMost(rect.height() * 0.45f)
            val radii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            clipPath.reset()
            clipPath.addRoundRect(rect, radii, Path.Direction.CW)

            // 1. Frosted smoked-indigo sheet body
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(0xEB212238.toInt(), 0xF2171829.toInt(), 0xFA121320.toInt()),
                floatArrayOf(0f, 0.36f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(clipPath, fillPaint)

            // 2. Soft top center specular + warm brand kiss
            val save = canvas.save()
            canvas.clipPath(clipPath)
            val cx = rect.centerX()
            val sheenGrad = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(0x22FFFFFF, 0x10FF7A18, 0x00171829),
                floatArrayOf(0f, 0.46f, 1f),
                Shader.TileMode.CLAMP
            )
            matrix.reset()
            matrix.setScale(rect.width() * 0.56f, dp(42f))
            matrix.postTranslate(cx, rect.top)
            sheenGrad.setLocalMatrix(matrix)
            sheenPaint.shader = sheenGrad
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + dp(46f), sheenPaint)
            canvas.restoreToCount(save)

            // 3. Top rounded glass rim (left shoulder -> top edge -> right shoulder)
            val half = rimPaint.strokeWidth * 0.5f
            val left = rect.left + half
            val top = rect.top + half
            val right = rect.right - half
            val arcR = (r - half).coerceAtLeast(1f)
            arcRectLeft.set(left, top, left + 2f * arcR, top + 2f * arcR)
            arcRectRight.set(right - 2f * arcR, top, right, top + 2f * arcR)
            topArcPath.reset()
            topArcPath.moveTo(left, top + arcR + dp(10f))
            topArcPath.lineTo(left, top + arcR)
            topArcPath.arcTo(arcRectLeft, 180f, 90f, false)
            topArcPath.lineTo(right - arcR, top)
            topArcPath.arcTo(arcRectRight, 270f, 90f, false)
            topArcPath.lineTo(right, top + arcR + dp(10f))

            rimPaint.shader = LinearGradient(
                left, top, right, top,
                intArrayOf(0x18FFFFFF, 0x42FFFFFF, 0x6EFFFFFF, 0x42FFFFFF, 0x18FFFFFF),
                floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(topArcPath, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            sheenPaint.alpha = alpha
            rimPaint.alpha = alpha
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
     * Compact frosted glass capsule for action pills, floating mini-pills, and chips.
     */
    class GlassPillDrawable(
        private val density: Float,
        private val cornerRadiusDp: Float = 24f,
        private val selected: Boolean = false
    ) : Drawable() {

        private val rect = RectF()
        private val strokeRect = RectF()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.05f * density
        }

        private fun dp(v: Float) = v * density

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return

            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            val radius = dp(cornerRadiusDp).coerceAtMost(rect.height() * 0.5f)

            fillPaint.shader = if (selected) {
                LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    intArrayOf(0x3EFF7A18, 0x2AFF3D77),
                    null,
                    Shader.TileMode.CLAMP
                )
            } else {
                LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    intArrayOf(0xD824253B.toInt(), 0xE6171829.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, radius, radius, fillPaint)

            val half = rimPaint.strokeWidth * 0.5f
            strokeRect.set(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
            val strokeR = (radius - half).coerceAtLeast(1f)
            rimPaint.shader = LinearGradient(
                strokeRect.left, strokeRect.top, strokeRect.left, strokeRect.bottom,
                if (selected) {
                    intArrayOf(0x88FF9E4F.toInt(), 0x42FF3D77)
                } else {
                    intArrayOf(0x4CFFFFFF, 0x1AFFFFFF)
                },
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(strokeRect, strokeR, strokeR, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            rimPaint.alpha = alpha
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
     * Applies native Android 12+ (API 31+) window backdrop blur safely on dialogs
     * and bottom sheets, with graceful smoked dim fallback on Android 5–11.
     */
    fun applyWindowBackdropBlur(
        window: Window,
        blurRadiusPx: Int = 34,
        dimAmount: Float = 0.42f
    ) {
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            val lp = window.attributes
            lp.dimAmount = dimAmount
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                lp.blurBehindRadius = blurRadiusPx
            }
            window.attributes = lp
        } catch (_: Throwable) {
            // Gracefully ignore on OEM ROMs that restrict cross-window blur
        }
    }

    /** Applies a clean rounded rectangle shadow outline (and optional clipping) on API 21+. */
    fun applyRoundedOutline(view: View, radiusDp: Float, clip: Boolean = true) {
        val radiusPx = radiusDp * view.resources.displayMetrics.density
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                val r = radiusPx.coerceAtMost(minOf(v.width, v.height) * 0.5f)
                outline.setRoundRect(0, 0, v.width, v.height, r)
            }
        }
        view.clipToOutline = clip
    }

    /**
     * Subtle Apple-style tactile press spring on glass cards/buttons without
     * interfering with standard OnClickListener or ripple dispatch.
     */
    fun attachPressSpring(view: View, pressedScale: Float = 0.965f) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(90L)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150L)
                        .start()
                }
            }
            false
        }
    }

    /** Parses a translucent glass tint color safely without allocating strings on draw. */
    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    /** Returns an accent-blended border color between cool white and ZapTune orange. */
    fun blendColor(from: Int, to: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = (Color.alpha(from) * inv + Color.alpha(to) * t).toInt()
        val r = (Color.red(from) * inv + Color.red(to) * t).toInt()
        val g = (Color.green(from) * inv + Color.green(to) * t).toInt()
        val b = (Color.blue(from) * inv + Color.blue(to) * t).toInt()
        return Color.argb(a, r, g, b)
    }
}
