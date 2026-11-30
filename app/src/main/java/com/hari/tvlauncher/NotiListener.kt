package com.hari.tvlauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Lets the launcher's bell show the TV's notifications.
 * Only works after you allow "TV Launcher" under notification access in the TV's settings.
 */
class NotiListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        notifyChange()
    }

    override fun onListenerDisconnected() {
        instance = null
        notifyChange()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = notifyChange()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = notifyChange()

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: NotiListener? = null
        var onChange: (() -> Unit)? = null
        private val main = Handler(Looper.getMainLooper())

        private fun notifyChange() {
            main.post { onChange?.invoke() }
        }

        fun isGranted(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            return flat.contains(ctx.packageName)
        }

        /** Notifications worth showing (skips ongoing/system ones). */
        fun current(): List<StatusBarNotification> {
            val l = instance ?: return emptyList()
            return try {
                l.activeNotifications?.filter { !it.isOngoing && it.packageName != "android" }
                    ?.sortedByDescending { it.postTime } ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}
