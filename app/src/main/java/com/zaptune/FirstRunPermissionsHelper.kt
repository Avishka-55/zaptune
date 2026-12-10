package com.zaptune

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Clean, user-friendly 1-time First-Launch Permission Setup sheet covering
 * ALL Android versions (Android 5 through Android 16):
 * - Android 13+ (API 33+): Notifications + Media (Audio/Video/Images) + Background Play
 * - Android 10-12 (API 29-32): Storage (READ_EXTERNAL_STORAGE) + Background Play
 * - Android 6-9 (API 23-28): Storage (READ + WRITE_EXTERNAL_STORAGE) + Background Play
 * - Android 5.x (API 21-22): Install-time permissions already granted (skipped automatically)
 */
class FirstRunPermissionsHelper(
    private val activity: MainActivity,
    private val onRequestRuntimePermissions: (Array<String>) -> Unit
) {

    private var dialog: Dialog? = null
    private var rowNotifBadge: TextView? = null
    private var rowMediaBadge: TextView? = null
    private var rowBatteryBadge: TextView? = null
    private var primaryBtn: TextView? = null
    private var pendingBatteryPromptAfterRuntime = false

    fun maybeShowOnFirstLaunch() {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DONE, false)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            markDone()
            return
        }
        if (allApplicableGranted()) {
            markDone()
            return
        }
        showSheet()
    }

    fun onRuntimePermissionsResult() {
        refreshRowBadges()
        if (pendingBatteryPromptAfterRuntime) {
            pendingBatteryPromptAfterRuntime = false
            if (!isBatteryUnrestricted()) {
                launchBatteryOptimizationPrompt()
                return
            }
        }
        maybeAutoComplete()
    }

    fun onHostResumed() {
        if (dialog?.isShowing != true) return
        refreshRowBadges()
        maybeAutoComplete()
    }

    fun dismissIfShowing() {
        dialog?.dismiss()
        dialog = null
    }

    private fun markDone() {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DONE, true)
            .apply()
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    private fun isNotificationGranted(): Boolean {
        if (!needsNotificationPermission()) return true
        return ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredMediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_IMAGES
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        else -> emptyArray()
    }

    private fun isMediaGranted(): Boolean {
        val perms = requiredMediaPermissions()
        if (perms.isEmpty()) return true
        return perms.all {
            ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun isBatteryUnrestricted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(activity.packageName)
    }

    private fun allApplicableGranted(): Boolean =
        isNotificationGranted() && isMediaGranted() && isBatteryUnrestricted()

    private fun missingRuntimePermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (needsNotificationPermission() && !isNotificationGranted()) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requiredMediaPermissions().forEach { perm ->
            if (ContextCompat.checkSelfPermission(activity, perm) != PackageManager.PERMISSION_GRANTED) {
                list.add(perm)
            }
        }
        return list.toTypedArray()
    }

    private fun showSheet() {
        if (dialog?.isShowing == true) return
        val ctx = activity
        val dp = ctx.resources.displayMetrics.density
        fun d(v: Int) = (v * dp).toInt()
        val accent = ZapThemeManager.activeAccent(ctx)

        val dlg = DarkBottomSheet.createDialog(ctx)
        val root = DarkBottomSheet.createContainer(ctx, horizontalPadDp = 18)

        root.addView(
            DarkBottomSheet.createHeader(
                ctx = ctx,
                title = "Quick Setup",
                subtitle = "Enable permissions for smooth playback & downloads",
                badge = null,
                onClose = {
                    markDone()
                    dlg.dismiss()
                }
            )
        )

        fun buildPermissionRow(
            iconEmoji: String,
            title: String,
            subtitle: String,
            onTap: () -> Unit
        ): Pair<LinearLayout, TextView> {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(12), d(10), d(12), d(10))
                background = GradientDrawable().apply {
                    cornerRadius = 14 * dp
                    setColor(ContextCompat.getColor(ctx, R.color.zaptune_sheet_row))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = d(8) }
                setOnClickListener { onTap() }
            }
            val iconCircle = TextView(ctx).apply {
                text = iconEmoji
                textSize = 15f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ZapThemeManager.withAlpha(accent, 0.14f))
                }
                layoutParams = LinearLayout.LayoutParams(d(34), d(34)).apply {
                    marginEnd = d(11)
                }
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = d(8)
                }
            }
            textCol.addView(TextView(ctx).apply {
                text = title
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.zaptune_text))
            })
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(ctx, R.color.zaptune_subtext))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = d(1) }
            })
            val statusBadge = TextView(ctx).apply {
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                minWidth = d(58)
                setPadding(d(10), d(5), d(10), d(5))
            }
            row.addView(iconCircle)
            row.addView(textCol)
            row.addView(statusBadge)
            return row to statusBadge
        }

        if (needsNotificationPermission()) {
            val (row, badge) = buildPermissionRow(
                iconEmoji = "🔔",
                title = "Notifications",
                subtitle = "Download progress & lockscreen controls"
            ) {
                if (!isNotificationGranted()) {
                    pendingBatteryPromptAfterRuntime = false
                    onRequestRuntimePermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            }
            rowNotifBadge = badge
            root.addView(row)
        } else {
            rowNotifBadge = null
        }

        if (requiredMediaPermissions().isNotEmpty()) {
            val (row, badge) = buildPermissionRow(
                iconEmoji = "🎵",
                title = "Music & Storage",
                subtitle = "Play local songs & save downloads"
            ) {
                val missing = requiredMediaPermissions().filter {
                    ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
                }.toTypedArray()
                if (missing.isNotEmpty()) {
                    pendingBatteryPromptAfterRuntime = false
                    onRequestRuntimePermissions(missing)
                }
            }
            rowMediaBadge = badge
            root.addView(row)
        } else {
            rowMediaBadge = null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val (row, badge) = buildPermissionRow(
                iconEmoji = "⚡",
                title = "Background Play",
                subtitle = "Keep locked-screen audio & downloads active"
            ) {
                if (!isBatteryUnrestricted()) {
                    launchBatteryOptimizationPrompt()
                }
            }
            rowBatteryBadge = badge
            root.addView(row)
        } else {
            rowBatteryBadge = null
        }

        // Balanced 50/50 pill footer buttons (compact & friendly — no stretched single bar)
        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = d(8) }
        }

        btnRow.addView(TextView(ctx).apply {
            text = "Later"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.zaptune_subtext))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, R.color.zaptune_sheet_row))
                cornerRadius = 21 * dp
            }
            layoutParams = LinearLayout.LayoutParams(0, d(42), 1f).apply {
                marginEnd = d(10)
            }
            setOnClickListener {
                markDone()
                dlg.dismiss()
            }
        })

        val cta = TextView(ctx).apply {
            text = "Allow"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = ZapThemeManager.makeAccentPillDrawable(
                density = dp,
                accent = accent,
                secondary = ZapThemeManager.activeSecondaryAccent(ctx),
                cornerRadiusDp = 21f
            )
            layoutParams = LinearLayout.LayoutParams(0, d(42), 1f)
            setOnClickListener {
                val missingRuntime = missingRuntimePermissions()
                when {
                    missingRuntime.isNotEmpty() -> {
                        pendingBatteryPromptAfterRuntime = !isBatteryUnrestricted()
                        onRequestRuntimePermissions(missingRuntime)
                    }
                    !isBatteryUnrestricted() -> {
                        launchBatteryOptimizationPrompt()
                    }
                    else -> {
                        markDone()
                        dlg.dismiss()
                    }
                }
            }
        }
        primaryBtn = cta
        btnRow.addView(cta)
        root.addView(btnRow)

        refreshRowBadges()
        dialog = dlg
        DarkBottomSheet.show(dlg, root) {
            markDone()
            dialog = null
        }
    }

    private fun refreshRowBadges() {
        val ctx = activity
        val dp = ctx.resources.displayMetrics.density
        val accent = ZapThemeManager.activeAccent(ctx)
        val grantedColor = ContextCompat.getColor(ctx, R.color.zaptune_active)

        fun styleBadge(badge: TextView?, granted: Boolean) {
            if (badge == null) return
            if (granted) {
                badge.text = "✓ Done"
                badge.setTextColor(grantedColor)
                badge.background = GradientDrawable().apply {
                    cornerRadius = 12 * dp
                    setColor(ZapThemeManager.withAlpha(grantedColor, 0.14f))
                }
            } else {
                badge.text = "Allow"
                badge.setTextColor(accent)
                badge.background = GradientDrawable().apply {
                    cornerRadius = 12 * dp
                    setColor(ZapThemeManager.withAlpha(accent, 0.16f))
                }
            }
        }

        styleBadge(rowNotifBadge, isNotificationGranted())
        styleBadge(rowMediaBadge, isMediaGranted())
        styleBadge(rowBatteryBadge, isBatteryUnrestricted())

        primaryBtn?.text = if (allApplicableGranted()) "Done ✓" else "Allow"
    }

    private fun maybeAutoComplete() {
        if (allApplicableGranted() && dialog?.isShowing == true) {
            markDone()
            dialog?.dismiss()
            dialog = null
            Toast.makeText(activity, "All permissions ready ✓", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("BatteryLife")
    private fun launchBatteryOptimizationPrompt() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val pkgUri = Uri.parse("package:${activity.packageName}")
        val intents = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        )
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(
            activity,
            "Open Settings → Apps → ZapTune → Battery → Unrestricted",
            Toast.LENGTH_LONG
        ).show()
    }

    companion object {
        private const val PREFS = "zaptune_onboarding"
        private const val KEY_DONE = "first_run_permissions_done"
    }
}
