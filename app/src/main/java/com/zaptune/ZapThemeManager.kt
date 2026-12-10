package com.zaptune

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Window
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.zaptune.youtube.YouTubePlaybackService
import com.zaptune.youtube.YouTubePlaybackState
import com.zaptune.youtube.YouTubePlayerActivity
import com.zaptune.youtube.YouTubeSessionConfig
import okhttp3.Request
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Central Theme & Dynamic Album Color Sync engine for ZapTune:
 * - Persists Theme Mode: DARK (default), LIGHT (Daylight Light), or SYSTEM (Follow Android).
 * - Persists Dynamic Album Color Sync toggle (default ON).
 * - Listens to both [PlayerService] and [YouTubePlaybackService] and broadcasts a live
 *   [DynamicPalette] whenever a playing track's album cover changes—gracefully falling
 *   back to ZapTune's signature Sunset Orange (#FF7A18) & Coral Pink (#FF3D77) when idle.
 */
object ZapThemeManager {

    enum class ThemeMode(val prefValue: String, val label: String) {
        DARK("dark", "Dark"),
        LIGHT("light", "Light"),
        SYSTEM("system", "Auto");

        fun toNightMode(): Int = when (this) {
            DARK -> AppCompatDelegate.MODE_NIGHT_YES
            LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }

        companion object {
            fun fromPref(value: String?): ThemeMode =
                values().firstOrNull { it.prefValue == value } ?: DARK
        }
    }

    data class DynamicPalette(
        val colors: AlbumColorExtractor.ThemeColors,
        val isSynced: Boolean,
        val trackTitle: String? = null
    ) {
        fun accent(isLightMode: Boolean): Int =
            if (isLightMode) colors.uiAccentLight else colors.uiAccentDark

        fun secondaryAccent(isLightMode: Boolean): Int =
            if (isLightMode) colors.secondaryAccentLight else colors.secondaryAccentDark

        fun ambientTint(isLightMode: Boolean): Int =
            if (isLightMode) colors.ambientTintLight else colors.ambientTintDark
    }

    private const val PREFS = "zaptune_appearance"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_DYNAMIC_SYNC = "dynamic_sync_enabled"

    val DEFAULT_PALETTE = DynamicPalette(
        colors = AlbumColorExtractor.DEFAULT,
        isSynced = false,
        trackTitle = null
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val colorIo = Executors.newSingleThreadExecutor()
    private val listeners = CopyOnWriteArraySet<(DynamicPalette) -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var dynamicSyncEnabled = true

    @Volatile
    var currentPalette: DynamicPalette = DEFAULT_PALETTE
        private set

    @Volatile
    private var lastSourceKey: String? = null

    private val localListener: () -> Unit = {
        refreshFromPlaybackServices()
    }

    private val ytListener: (YouTubePlaybackState) -> Unit = {
        refreshFromPlaybackServices()
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        dynamicSyncEnabled = prefs.getBoolean(KEY_DYNAMIC_SYNC, true)
        applyNightMode(getThemeMode(context))

        if (!initialized) {
            initialized = true
            PlayerService.addStateListener(localListener)
            YouTubePlaybackService.addListener(ytListener)
            refreshFromPlaybackServices()
        }
    }

    fun getThemeMode(context: Context): ThemeMode {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_THEME_MODE, ThemeMode.DARK.prefValue)
        return ThemeMode.fromPref(raw)
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.prefValue)
            .apply()
        applyNightMode(mode)
    }

    fun isDynamicSyncEnabled(context: Context): Boolean {
        val enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DYNAMIC_SYNC, true)
        dynamicSyncEnabled = enabled
        return enabled
    }

    fun setDynamicSyncEnabled(context: Context, enabled: Boolean) {
        dynamicSyncEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DYNAMIC_SYNC, enabled)
            .apply()
        lastSourceKey = null
        if (!enabled) {
            publishPalette(DEFAULT_PALETTE)
        } else {
            refreshFromPlaybackServices()
        }
    }

    private fun applyNightMode(mode: ThemeMode) {
        val target = mode.toNightMode()
        if (AppCompatDelegate.getDefaultNightMode() != target) {
            AppCompatDelegate.setDefaultNightMode(target)
        }
    }

    fun isLightMode(context: Context): Boolean {
        val nightFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightFlags != Configuration.UI_MODE_NIGHT_YES
    }

    fun activeAccent(context: Context): Int =
        currentPalette.accent(isLightMode(context))

    fun activeSecondaryAccent(context: Context): Int =
        currentPalette.secondaryAccent(isLightMode(context))

    fun addPaletteListener(listener: (DynamicPalette) -> Unit) {
        listeners.add(listener)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener(currentPalette)
        } else {
            mainHandler.post { listener(currentPalette) }
        }
    }

    fun removePaletteListener(listener: (DynamicPalette) -> Unit) {
        listeners.remove(listener)
    }

    /**
     * Direct hook called by [MusicFragment] whenever it extracts colors for the
     * active local/YouTube track so Dynamic Sync updates instantaneously with zero
     * redundant bitmap work.
     */
    fun notifyExtractedFromPlayer(
        colors: AlbumColorExtractor.ThemeColors,
        trackTitle: String?,
        sourceKey: String
    ) {
        if (!dynamicSyncEnabled) {
            publishPalette(DEFAULT_PALETTE)
            return
        }
        lastSourceKey = sourceKey
        publishPalette(DynamicPalette(colors = colors, isSynced = true, trackTitle = trackTitle))
    }

    /** Resets dynamic palette cleanly to ZapTune Sunset Orange when playback stops. */
    fun notifyPlaybackIdle() {
        lastSourceKey = null
        publishPalette(DEFAULT_PALETTE)
    }

    fun refreshFromPlaybackServices() {
        if (!dynamicSyncEnabled) {
            publishPalette(DEFAULT_PALETTE)
            return
        }

        // 1. Prefer active YouTube playback (audio-only or video) if currently active
        val ytState = YouTubePlaybackService.currentState
        val ytItem = ytState.currentItem
        if (ytItem != null && (ytState.isPlaying || ytState.isAudioOnly || ytState.isVideoDisabled)) {
            val thumbUrl = ytItem.thumbnailUrl
            val key = "yt:${ytItem.id}:$thumbUrl"
            if (key == lastSourceKey && currentPalette.isSynced) return
            lastSourceKey = key
            if (thumbUrl.isNotBlank()) {
                val title = ytItem.title
                colorIo.execute {
                    val bmp = fetchSmallBitmap(thumbUrl)
                    if (lastSourceKey != key || !dynamicSyncEnabled) {
                        bmp?.recycle()
                        return@execute
                    }
                    val extracted = AlbumColorExtractor.extract(bmp)
                    bmp?.recycle()
                    publishPalette(DynamicPalette(extracted, isSynced = true, trackTitle = title))
                }
            }
            return
        }

        // 2. Otherwise inspect active local PlayerService track
        val svc = PlayerService.instance
        if (svc != null && svc.hasLoadedTrack()) {
            val title = svc.displayTitle()
            val art = svc.currentArtBitmap()?.takeIf { !it.isRecycled }
            val artId = art?.let { System.identityHashCode(it) } ?: 0
            val key = "local:$title:$artId"
            if (key == lastSourceKey && currentPalette.isSynced) return
            lastSourceKey = key
            if (art != null) {
                val extracted = AlbumColorExtractor.extract(art)
                publishPalette(DynamicPalette(extracted, isSynced = true, trackTitle = title))
            } else {
                publishPalette(DEFAULT_PALETTE)
            }
            return
        }

        // 3. Idle -> smoothly revert to ZapTune Sunset Orange / Coral Pink
        if (currentPalette.isSynced || lastSourceKey != null) {
            lastSourceKey = null
            publishPalette(DEFAULT_PALETTE)
        }
    }

    private fun fetchSmallBitmap(url: String): Bitmap? {
        return try {
            val req = Request.Builder().url(url).build()
            YouTubeSessionConfig.anonymousOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 96 || bounds.outHeight / sample > 96) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun publishPalette(palette: DynamicPalette) {
        if (currentPalette == palette) return
        currentPalette = palette
        mainHandler.post {
            listeners.forEach { listener ->
                try {
                    listener(palette)
                } catch (_: Throwable) {
                }
            }
        }
    }

    /**
     * Configures status bar & navigation bar background + icon brightness cleanly
     * for BOTH Daylight Light and Dark Mode on every Activity.
     */
    fun applySystemBars(activity: Activity) {
        if (activity is YouTubePlayerActivity) return
        val win: Window = activity.window ?: return
        val light = isLightMode(activity)
        val statusColor = ContextCompat.getColor(activity, R.color.zaptune_status_bar)
        val navColor = ContextCompat.getColor(activity, R.color.zaptune_nav)
        @Suppress("DEPRECATION")
        win.statusBarColor = statusColor
        @Suppress("DEPRECATION")
        win.navigationBarColor = navColor
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val controller = WindowInsetsControllerCompat(win, win.decorView)
            controller.isAppearanceLightStatusBars = light
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                controller.isAppearanceLightNavigationBars = light
            }
        }
    }

    /** Creates a clean pill drawable tinted with the active accent color. */
    fun makeAccentPillDrawable(
        density: Float,
        accent: Int,
        secondary: Int? = null,
        cornerRadiusDp: Float = 20f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusDp * density
        if (secondary != null && secondary != accent) {
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(accent, secondary)
        } else {
            setColor(accent)
        }
    }

    /** Creates a subtle translucent pill tinted with the active accent (e.g. bottom nav pill). */
    fun makeSoftAccentPillDrawable(
        density: Float,
        accent: Int,
        alphaFraction: Float = 0.18f,
        cornerRadiusDp: Float = 16f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusDp * density
        setColor(withAlpha(accent, alphaFraction))
    }

    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = (Color.alpha(c1) * inv + Color.alpha(c2) * t).toInt()
        val r = (Color.red(c1) * inv + Color.red(c2) * t).toInt()
        val g = (Color.green(c1) * inv + Color.green(c2) * t).toInt()
        val b = (Color.blue(c1) * inv + Color.blue(c2) * t).toInt()
        return Color.argb(a, r, g, b)
    }
}
