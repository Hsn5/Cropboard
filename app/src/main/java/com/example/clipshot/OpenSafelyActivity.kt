package com.example.clipshot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast

/**
 * "Open Safely": turns Cropboard's accessibility service OFF, waits until
 * the system confirms it is gone from ENABLED_ACCESSIBILITY_SERVICES, and
 * only then launches the bank app. Launching first and disabling after is
 * a race the bank usually wins, which is why this order matters.
 *
 * Exported so pinned home-screen shortcuts can target it, but it only
 * ever launches packages the user picked in Bank Auto-Snooze settings.
 */
class OpenSafelyActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var targetPackage: String? = null
    private var waitedMs = 0L

    private val pollRunnable = object : Runnable {
        override fun run() {
            val target = targetPackage ?: return finish()
            if (!BankSnoozeManager.isServiceEnabled(this@OpenSafelyActivity)) {
                launchBank(target)
                return
            }
            waitedMs += POLL_INTERVAL_MS
            if (waitedMs >= TIMEOUT_MS) {
                Toast.makeText(
                    applicationContext,
                    "Cropboard is still enabled, so the bank was not opened. " +
                        "Turn it off in Accessibility settings and try again.",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                finish()
                return
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val target = intent?.getStringExtra(BankSnoozeManager.EXTRA_TARGET_PACKAGE)
        if (target.isNullOrBlank() ||
            target !in BankSnoozeManager.snoozePackages(this)
        ) {
            Toast.makeText(
                applicationContext,
                "Pick this app in Cropboard > Bank Auto-Snooze first",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }
        targetPackage = target

        if (!BankSnoozeManager.snooze(this, target)) {
            Toast.makeText(
                applicationContext,
                "Couldn't turn Cropboard off. Grant WRITE_SECURE_SETTINGS " +
                    "via ADB or turn it off manually.",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            finish()
            return
        }

        // Usually already off (synchronous path); poll covers disableSelf().
        handler.post(pollRunnable)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun launchBank(target: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(target)
        if (launchIntent == null) {
            Toast.makeText(
                applicationContext,
                "Couldn't find a launcher entry for $target",
                Toast.LENGTH_LONG
            ).show()
        } else {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        }
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val POLL_INTERVAL_MS = 120L
        private const val TIMEOUT_MS = 3_000L
    }
}
