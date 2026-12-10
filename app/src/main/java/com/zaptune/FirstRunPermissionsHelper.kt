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
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Friendly 1-time First-Launch Permission Setup sheet covering ALL Android versions (API 21..35+):
 * - Android 13+ (API 33+): Notifications + Media (Audio/Video/Images) + Unrestricted Battery
 * - Android 10-12 (API 29-32): Storage (READ_EXTERNAL_STORAGE) + Unrestricted Battery
 * - Android 6-9 (API 23-28): Storage (READ + WRITE_EXTERNAL_STORAGE) + Unrestricted Battery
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
        // On Android 5.x (API 21-22), runtime permissions & Doze battery exemption don't exist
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

        val dlg = DarkBottomSheet.createDialog(ctx)
        val root = DarkBottomSheet.createContainer(ctx, horizontalPadDp = 16)

        root.addView(
            DarkBottomSheet.createHeader(
                ctx = ctx,
                title = "Quick Setup",
                subtitle = "Allow permissions for smooth background audio & downloads",
                badge = "1-time",
                onClose = {
                    markDone()
                    dlg.dismiss()
                }
            )
        )

        fun buildPermissionRow(
            title: String,
            subtitle: String,
            onTap: () -> Unit
        ): Pair<LinearLayout, TextView> {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(14), d(11), d(14), d(11))
                background = GradientDrawable().apply {
                    cornerRadius = 13 * dp
                    setColor(ContextCompat.getColor(ctx, R.color.zaptune_sheet_row))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = d(8) }
                setOnClickListener { onTap() }
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = d(10)
                }
            }
            textCol.addView(TextView(ctx).apply {
                text = title
                textSize = 14f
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
                ).apply { topMargin = d(2) }
            })
            val statusBadge = TextView(ctx).apply {
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(d(10), d(5), d(10), d(5))
            }
            row.addView(textCol)
            row.addView(statusBadge)
            return row to statusBadge
        }

        if (needsNotificationPermission()) {
            val (row, badge) = buildPermissionRow(
                title = "Notifications",
                subtitle = "Show download progress & lockscreen player controls"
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
                title = "Music & Media Storage",
                subtitle = "Play local songs, view statuses & save downloads"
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
                title = "Unrestricted Battery",
                subtitle = "Keep background audio & screen-locked downloads running"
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

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = d(6) }
        }

        btnRow.addView(TextView(ctx).apply {
            text = "Later"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.zaptune_subtext))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, R.color.zaptune_sheet_row))
                cornerRadius = 12 * dp
            }
            setPadding(d(18), 0, d(18), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                d(44)
            ).apply { marginEnd = d(8) }
            setOnClickListener {
                markDone()
                dlg.dismiss()
            }
        })

        val cta = TextView(ctx).apply {
            text = "Allow All"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = ZapThemeManager.makeAccentPillDrawable(
                density = dp,
                accent = ZapThemeManager.activeAccent(ctx),
                secondary = ZapThemeManager.activeSecondaryAccent(ctx),
                cornerRadiusDp = 12f
            )
            layoutParams = LinearLayout.LayoutParams(0, d(44), 1f)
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
                badge.text = "Allowed ✓"
                badge.setTextColor(grantedColor)
                badge.background = GradientDrawable().apply {
                    cornerRadius = 10 * dp
                    setColor(ZapThemeManager.withAlpha(grantedColor, 0.14f))
                }
            } else {
                badge.text = "Allow"
                badge.setTextColor(accent)
                badge.background = GradientDrawable().apply {
                    cornerRadius = 10 * dp
                    setColor(ZapThemeManager.withAlpha(accent, 0.16f))
                }
            }
        }

        styleBadge(rowNotifBadge, isNotificationGranted())
        styleBadge(rowMediaBadge, isMediaGranted())
        styleBadge(rowBatteryBadge, isBatteryUnrestricted())

        primaryBtn?.text = if (allApplicableGranted()) "Done ✓" else "Allow All"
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
