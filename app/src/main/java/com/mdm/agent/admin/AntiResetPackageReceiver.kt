package com.mdm.agent.admin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.Executors

class AntiResetPackageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_PACKAGE_REMOVED && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
            val pkg = intent.data?.schemeSpecificPart
            if (!pkg.isNullOrBlank()) {
                val pending = goAsync()
                val appContext = context.applicationContext
                executor.execute {
                    try {
                        AppListCache.removePackage(appContext, pkg)
                    } finally {
                        pending.finish()
                    }
                }
            }
            return
        }
        if (action == Intent.ACTION_PACKAGE_ADDED ||
            action == Intent.ACTION_PACKAGE_REPLACED ||
            action == Intent.ACTION_PACKAGE_CHANGED
        ) {
            val pkg = intent.data?.schemeSpecificPart
            val pending = goAsync()
            val appContext = context.applicationContext
            executor.execute {
                try {
                    AntiResetGuard.onPackageChanged(appContext, pkg)
                    com.mdm.agent.vpn.MdmPackageDnsMonitor.onPackageAddedOrUpdated(appContext, pkg)
                    runCatching { com.mdm.agent.vpn.MdmOverlayNotificationGuard.enforce(appContext) }
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        private val executor = Executors.newSingleThreadExecutor()
    }
}
