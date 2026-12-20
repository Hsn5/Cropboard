package com.example.clipshot

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Bank Auto-Snooze settings: pick the banking apps, open them safely
 * (Cropboard turns itself off first), pin an "Open Safely" shortcut for
 * each one, and resume Cropboard afterwards.
 */
class BankSnoozeActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var bankListContainer: LinearLayout
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(dp(18), dp(24), dp(18), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "🏦 Bank Auto-Snooze"
            textSize = 24f
            setTextColor(Color.parseColor("#FFFFFF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4))
        })
        root.addView(TextView(this).apply {
            text = "Banking apps that refuse to run while Cropboard's " +
                "accessibility service is on. Open Safely turns Cropboard " +
                "off first, then opens the bank. Resume from the " +
                "notification when you are done."
            textSize = 13f
            setTextColor(Color.parseColor("#9E9E9E"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        })

        statusText = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            background = roundedBg("#1E1E1E", "#2D2D2D", dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        root.addView(statusText)

        root.addView(actionButton("Choose bank apps", "#238636", "#2EA043") {
            requestNotificationPermissionIfNeeded()
            showAppPicker()
        })
        root.addView(actionButton("Resume Cropboard", "#1F6FEB", "#388BFD") {
            if (BankSnoozeManager.resume(this)) {
                Toast.makeText(this, "Cropboard resumed ✅", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    this,
                    "Grant WRITE_SECURE_SETTINGS via ADB, or turn Cropboard " +
                        "on in Accessibility settings",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            refreshSoon()
        })

        bankListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(bankListContainer)

        root.addView(TextView(this).apply {
            text = "One-time ADB grant so Cropboard can turn itself back on:\n" +
                "adb shell pm grant com.example.clipshot " +
                "android.permission.WRITE_SECURE_SETTINGS"
            textSize = 12f
            setTextColor(Color.parseColor("#8B949E"))
            setTextIsSelectable(true)
            setPadding(0, dp(16), 0, 0)
        })

        scrollView.addView(root)
        setContentView(scrollView)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------- UI state ----------

    private fun refreshSoon() {
        // The service binds/unbinds asynchronously after a toggle.
        handler.postDelayed({ refresh() }, 700L)
    }

    private fun refresh() {
        val serviceOn = BankSnoozeManager.isServiceEnabled(this)
        val snoozed = BankSnoozeManager.isSnoozed(this)
        val canResume = BankSnoozeManager.canWriteSecureSettings(this)
        statusText.text = when {
            snoozed && !serviceOn ->
                "⏸️ Snoozed for banking — Cropboard is OFF"
            serviceOn ->
                "✅ Cropboard service is ON" +
                    if (canResume) "" else "\n⚠️ No WRITE_SECURE_SETTINGS grant: " +
                        "Resume will need Accessibility settings"
            else ->
                "⚠️ Cropboard service is OFF"
        }
        statusText.setTextColor(
            Color.parseColor(if (serviceOn) "#4CAF50" else "#E3B341")
        )
        renderBankList()
    }

    private fun renderBankList() {
        bankListContainer.removeAllViews()
        val packages = BankSnoozeManager.snoozePackages(this)
            .sortedBy { appLabel(it).lowercase() }

        if (packages.isEmpty()) {
            bankListContainer.addView(TextView(this).apply {
                text = "No bank apps chosen yet."
                textSize = 14f
                setTextColor(Color.parseColor("#6E7681"))
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
            })
            return
        }

        for (pkg in packages) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg("#1A1A1A", "#2D2D2D", dp(12).toFloat())
                setPadding(dp(12), dp(12), dp(12), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            card.addView(TextView(this).apply {
                text = appLabel(pkg)
                textSize = 16f
                setTextColor(Color.parseColor("#F0F6FC"))
            })
            card.addView(TextView(this).apply {
                text = pkg
                textSize = 11f
                setTextColor(Color.parseColor("#8B949E"))
                setPadding(0, dp(2), 0, dp(10))
            })

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            row.addView(smallButton("Open Safely", "#238636", "#2EA043") {
                requestNotificationPermissionIfNeeded()
                startActivity(
                    Intent(this, OpenSafelyActivity::class.java)
                        .putExtra(BankSnoozeManager.EXTRA_TARGET_PACKAGE, pkg)
                )
            })
            row.addView(smallButton("Pin shortcut", "#262B33", "#3D444D") {
                pinOpenSafelyShortcut(pkg)
            })
            row.addView(smallButton("Remove", "#25171A", "#4A252B") {
                BankSnoozeManager.setSnoozePackages(
                    this,
                    BankSnoozeManager.snoozePackages(this) - pkg
                )
                refresh()
            })
            card.addView(row)
            bankListContainer.addView(card)
        }
    }

    // ---------- app picker ----------

    private fun showAppPicker() {
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
            .map { it.activityInfo.packageName }
            .filter { it != packageName }
            .distinct()
            .sortedBy { appLabel(it).lowercase() }

        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show()
            return
        }

        val selected = BankSnoozeManager.snoozePackages(this).toMutableSet()
        val labels = apps.map { appLabel(it) }.toTypedArray<CharSequence>()
        val checked = BooleanArray(apps.size) { apps[it] in selected }

        AlertDialog.Builder(this)
            .setTitle("Bank apps")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                if (isChecked) selected.add(apps[which]) else selected.remove(apps[which])
            }
            .setPositiveButton("Save") { _, _ ->
                BankSnoozeManager.setSnoozePackages(this, selected)
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    // ---------- pinned shortcut ----------

    private fun pinOpenSafelyShortcut(pkg: String) {
        val shortcutManager = getSystemService(ShortcutManager::class.java)
        if (shortcutManager == null || !shortcutManager.isRequestPinShortcutSupported) {
            Toast.makeText(
                this,
                "This launcher does not support pinned shortcuts",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val label = appLabel(pkg)
        val shortcut = ShortcutInfo.Builder(this, "open_safely_$pkg")
            .setShortLabel(label)
            .setLongLabel("Open $label safely")
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(
                Intent(this, OpenSafelyActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .putExtra(BankSnoozeManager.EXTRA_TARGET_PACKAGE, pkg)
            )
            .build()
        shortcutManager.requestPinShortcut(shortcut, null)
    }

    // ---------- helpers ----------

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4712)
        }
    }

    private fun actionButton(
        label: String,
        fill: String,
        stroke: String,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(Color.parseColor("#FFFFFF"))
        background = roundedBg(fill, stroke, dp(10).toFloat())
        setPadding(dp(10), dp(12), dp(10), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
        setOnClickListener { onClick() }
    }

    private fun smallButton(
        label: String,
        fill: String,
        stroke: String,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setTextColor(Color.parseColor("#FFFFFF"))
        background = roundedBg(fill, stroke, dp(8).toFloat())
        setPadding(dp(10), dp(6), dp(10), dp(6))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun roundedBg(fillHex: String, strokeHex: String, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(Color.parseColor(fillHex))
            setStroke(2, Color.parseColor(strokeHex))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
