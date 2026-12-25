package com.mdm.agent.sync

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.mdm.agent.storage.SecureStorage

class DeviceSyncService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        clearLegacyNotifications(applicationContext)
        if (SecureStorage(this).hasEnrollment()) {
            val syncManager = DeviceSyncManager(applicationContext)
            if (intent?.action == DeviceSyncManager.ACTION_SCHEDULED_SYNC) {
                syncManager.runScheduled()
            } else {
                syncManager.start()
            }
        } else {
            DeviceSyncManager.cancelScheduled(applicationContext)
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val LEGACY_CHANNEL_ID = "mymdm_management"
        private const val LEGACY_NOTIFICATION_ID = 1001

        fun start(context: Context, forceImmediate: Boolean = false) {
            val appContext = context.applicationContext
            clearLegacyNotifications(appContext)
            if (!SecureStorage(appContext).hasEnrollment()) {
                DeviceSyncManager.cancelScheduled(appContext)
                return
            }
            DeviceSyncManager(appContext).start(forceImmediate = forceImmediate)
        }

        internal fun clearLegacyNotifications(context: Context) {
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.cancel(LEGACY_NOTIFICATION_ID)
                if (!com.mdm.agent.vpn.Prefs(context).vpnEnabled && !com.mdm.agent.vpn.GuardState.active.get()) {
                    nm?.cancelAll()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    nm?.deleteNotificationChannel(LEGACY_CHANNEL_ID)
                    nm?.deleteNotificationChannel(LEGACY_VPN_CHANNEL_ID)
                    if (!com.mdm.agent.vpn.Prefs(context).vpnEnabled && !com.mdm.agent.vpn.GuardState.active.get()) {
                        nm?.deleteNotificationChannel(VPN_SILENT_CHANNEL_ID)
                    }
                }
            }
        }

        private const val LEGACY_VPN_CHANNEL_ID = "mdmeu_local_vpn"
        private const val VPN_SILENT_CHANNEL_ID = "mdmeu_vpn_silent"
    }
}
