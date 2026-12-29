package com.mdm.agent.admin

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.mdm.agent.api.models.Policy

object DeviceAdminHelper {
    private const val PREFS = "mdmeu_device_admin"
    private const val KEY_LAST_PROMPT_MS = "last_prompt_ms"
    private const val PROMPT_COOLDOWN_MS = 60_000L

    fun isDeviceOwner(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.isDeviceOwnerApp(context.packageName)
    }

    fun isAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        val admin = ComponentName(context, AdminReceiver::class.java)
        return dpm.isAdminActive(admin)
    }

    fun buildActivateIntent(context: Context, policy: Policy? = null): Intent {
        val admin = ComponentName(context, AdminReceiver::class.java)
        val orgName = policy?.organizationName?.takeIf { it.isNotBlank() } ?: "MDM-EU"
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "$orgName solicita permisos de administrador de dispositivo para aplicar políticas y proteger el equipo."
            )
        }
    }

    fun recordPromptNow(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_PROMPT_MS, System.currentTimeMillis())
            .apply()
    }

    /**
     * Requests standard Device Admin activation when the app is neither Device Owner
     * nor already an active Device Admin (throttled when invoked from background contexts).
     */
    fun ensure(context: Context, policy: Policy? = null): Boolean {
        val appContext = context.applicationContext
        if (isDeviceOwner(appContext) || isAdminActive(appContext)) return true

        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastPrompt = prefs.getLong(KEY_LAST_PROMPT_MS, 0L)
        if (context !is Activity && (now - lastPrompt) < PROMPT_COOLDOWN_MS) {
            return false
        }
        recordPromptNow(appContext)

        val launchIntent = buildActivateIntent(appContext, policy).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val launch = {
            runCatching {
                context.startActivity(launchIntent)
            }.onFailure {
                Log.w("MDM-EU", "Unable to launch Device Admin activation screen: ${it.message}")
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            launch()
        } else {
            Handler(Looper.getMainLooper()).post { launch() }
        }
        return false
    }
}
