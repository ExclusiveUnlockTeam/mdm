package com.mdm.agent.vpn

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Cancels notifications and heads-up messages posted by detected MDM / IT-Admin /
 * Finance-lock packages without suspending, disabling, or removing any Device Admin app.
 */
class MdmNotificationBlockerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching {
            activeNotifications?.forEach { sbn ->
                suppressIfMdm(sbn)
            }
        }.onFailure { err ->
            Log.w("MDM-EU", "Initial MDM notification sweep failed: ${err.message}")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        suppressIfMdm(sbn)
    }

    private fun suppressIfMdm(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (MdmOverlayNotificationGuard.shouldSuppressNotification(applicationContext, pkg)) {
            runCatching {
                cancelNotification(sbn.key)
                Prefs(applicationContext).incrementSuppressedMdmNotifications()
                Log.i("MDM-EU", "Cancelled MDM notification from $pkg")
            }.onFailure { err ->
                Log.w("MDM-EU", "Failed to cancel notification from $pkg: ${err.message}")
            }
        }
    }
}
