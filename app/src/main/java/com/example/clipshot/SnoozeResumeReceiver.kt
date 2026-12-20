package com.example.clipshot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/** Handles the "Resume Cropboard" action on the snooze notification. */
class SnoozeResumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BankSnoozeManager.ACTION_RESUME) return

        if (BankSnoozeManager.resume(context)) {
            Toast.makeText(context, "Cropboard resumed ✅", Toast.LENGTH_SHORT).show()
        } else {
            // No WRITE_SECURE_SETTINGS grant: only the user can turn the
            // service back on, so take them straight to the toggle.
            Toast.makeText(
                context,
                "Turn Cropboard back on here, or grant WRITE_SECURE_SETTINGS via ADB",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
        }
    }
}
