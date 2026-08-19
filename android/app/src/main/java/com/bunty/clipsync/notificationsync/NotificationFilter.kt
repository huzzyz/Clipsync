package com.bunty.clipsync.notificationsync

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification
import com.bunty.clipsync.DeviceManager

object NotificationFilter {

    // ponytail: hardcoded blocklist — add a settings UI when per-app control ships
    private val SYSTEM_BLOCKLIST = setOf(
        "android",
        "com.android.systemui",
        "com.android.providers.downloads",
        "com.android.vending",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.packageinstaller"
    )

    fun shouldSync(context: Context, sbn: StatusBarNotification): Boolean {
        if (!DeviceManager.isNotificationSyncEnabled(context)) return false
        if (sbn.isOngoing) return false
        if (SYSTEM_BLOCKLIST.contains(sbn.packageName)) return false
        if (sbn.notification?.flags?.and(Notification.FLAG_FOREGROUND_SERVICE) != 0) return false
        if (sbn.notification?.flags?.and(Notification.FLAG_GROUP_SUMMARY) != 0) return false
        return true
    }

    fun getAppName(context: Context, packageName: String): String? {
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }
}
