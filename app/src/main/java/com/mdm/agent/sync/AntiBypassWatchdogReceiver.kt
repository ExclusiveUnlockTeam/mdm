package com.mdm.agent.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mdm.agent.admin.AntiBypassManager
import java.util.concurrent.Executors

class AntiBypassWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == AntiBypassManager.ACTION_WATCHDOG ||
            action == Intent.ACTION_USER_PRESENT ||
            action == Intent.ACTION_POWER_CONNECTED
        ) {
            val pending = goAsync()
            val appContext = context.applicationContext
            executor.execute {
                try {
                    AntiBypassManager.onWatchdogTick(appContext)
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
