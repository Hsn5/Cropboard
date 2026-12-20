package com.example.clipshot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.provider.Settings

/**
 * Bank Auto-Snooze.
 *
 * Some banking apps refuse to run while any third-party accessibility
 * service is enabled. There is no supported way to hide an enabled
 * service from them, so Cropboard instead turns its own service OFF
 * before a bank app opens ("Open Safely") or as soon as a chosen bank
 * app comes to the foreground (auto-snooze), and offers a one-tap
 * Resume from an ongoing notification afterwards.
 *
 * Turning the service back ON programmatically needs
 * WRITE_SECURE_SETTINGS, granted once via ADB:
 *   adb shell pm grant com.example.clipshot android.permission.WRITE_SECURE_SETTINGS
 * Turning it OFF does not: AccessibilityService.disableSelf() is enough.
 */
object BankSnoozeManager {

    const val ACTION_RESUME = "com.example.clipshot.ACTION_RESUME_AFTER_SNOOZE"
    const val EXTRA_TARGET_PACKAGE = "target_package"

    private const val PREFS = "bank_snooze"
    private const val KEY_PACKAGES = "snooze_packages"
    private const val KEY_SNOOZED = "snoozed"
    private const val KEY_SNOOZED_FOR = "snoozed_for"

    private const val CHANNEL_ID = "bank_snooze"
    private const val NOTIFICATION_ID = 4711

    private const val FULL_COMPONENT =
        "com.example.clipshot/com.example.clipshot.ScreenshotAccessibilityService"
    private const val SHORT_COMPONENT =
        "com.example.clipshot/.ScreenshotAccessibilityService"
    private val OUR_COMPONENTS = setOf(FULL_COMPONENT, SHORT_COMPONENT)

    // ---------- chosen bank apps ----------

    fun snoozePackages(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    fun setSnoozePackages(context: Context, packages: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_PACKAGES, packages)
            .apply()
    }

    fun isSnoozed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SNOOZED, false)

    // ---------- service state ----------

    /**
     * True while Cropboard is listed in ENABLED_ACCESSIBILITY_SERVICES.
     * This is the setting banking apps effectively check, so it is also
     * what Open Safely waits on before launching the bank.
     */
    fun isServiceEnabled(context: Context): Boolean =
        enabledServices(context).any { it in OUR_COMPONENTS }

    fun canWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(
            android.Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED

    private fun enabledServices(context: Context): List<String> {
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return emptyList()
        return raw.split(':').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun writeEnabledServices(context: Context, services: List<String>): Boolean {
        return try {
            Settings.Secure.putString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                services.joinToString(":")
            )
            Settings.Secure.putInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                if (services.isNotEmpty()) 1 else 0
            )
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Asks the system to turn Cropboard's service off. With
     * WRITE_SECURE_SETTINGS this is synchronous; via disableSelf() it is
     * asynchronous, so callers that must be sure (Open Safely) should poll
     * [isServiceEnabled] until it returns false.
     */
    fun disableService(context: Context): Boolean {
        if (!isServiceEnabled(context)) return true
        if (canWriteSecureSettings(context)) {
            // Remove only our component; never touch other services.
            val remaining = enabledServices(context).filterNot { it in OUR_COMPONENTS }
            if (writeEnabledServices(context, remaining)) {
                return !isServiceEnabled(context)
            }
        }
        val instance = ScreenshotAccessibilityService.instance ?: return false
        instance.disableSelf()
        return true
    }

    /** Turns the service back on. Needs WRITE_SECURE_SETTINGS. */
    fun enableService(context: Context): Boolean {
        if (isServiceEnabled(context)) return true
        if (!canWriteSecureSettings(context)) return false
        // Append our component; never replace the whole list.
        val updated = enabledServices(context) + FULL_COMPONENT
        return writeEnabledServices(context, updated) && isServiceEnabled(context)
    }

    // ---------- snooze / resume ----------

    /**
     * Turns the service off for a bank app and leaves a Resume
     * notification. If the service was already off this is a no-op and
     * nothing is marked for resume.
     */
    fun snooze(context: Context, forPackage: String?): Boolean {
        if (!isServiceEnabled(context)) return true
        if (!disableService(context)) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SNOOZED, true)
            .putString(KEY_SNOOZED_FOR, forPackage)
            .apply()
        showResumeNotification(context)
        return true
    }

    /** Called by the accessibility service when a window comes forward. */
    fun onForegroundPackage(context: Context, packageName: String) {
        if (packageName in snoozePackages(context)) {
            snooze(context, packageName)
        }
    }

    fun resume(context: Context): Boolean {
        if (!enableService(context)) return false
        clearSnooze(context)
        return true
    }

    /** The service connected again, so any snooze is over. */
    fun onServiceConnected(context: Context) {
        if (isSnoozed(context)) clearSnooze(context)
    }

    private fun clearSnooze(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SNOOZED, false)
            .remove(KEY_SNOOZED_FOR)
            .apply()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIFICATION_ID)
    }

    // ---------- resume notification ----------

    private fun showResumeNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Bank Auto-Snooze",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shown while Cropboard is paused for a banking app"
            }
        )

        val resumeIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SnoozeResumeReceiver::class.java).setAction(ACTION_RESUME),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            context,
            1,
            Intent(context, BankSnoozeActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_clipshot)
            .setContentTitle("Cropboard paused for banking")
            .setContentText(
                "Accessibility is off so your bank app can open. " +
                    "Tap Resume when you are done."
            )
            .setStyle(
                Notification.BigTextStyle().bigText(
                    "Accessibility is off so your bank app can open. " +
                        "Tap Resume when you are done. If the bank still " +
                        "complains, close it fully and open it again."
                )
            )
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_tile_clipshot),
                    "Resume Cropboard",
                    resumeIntent
                ).build()
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()

        nm.notify(NOTIFICATION_ID, notification)
    }
}
