package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.UserManager
import com.mdm.agent.core.Outcome
import com.mdm.agent.update.AgentUpdateManager
import com.mdm.agent.vpn.Prefs

/**
 * Manages Android UserRestrictions with constructor-injected dependencies for testability.
 */
class RestrictionController(
    context: Context,
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
    private val prefs: Prefs,
    private val isDeviceOwnerProvider: () -> Boolean = { dpm.isDeviceOwnerApp(context.applicationContext.packageName) },
    private val onReapplySystemUpdates: () -> Unit = {},
) {
    private val appContext = context.applicationContext

    fun loadRestrictions(): List<RestrictionState> {
        val deviceOwner = isDeviceOwnerProvider()
        val systemRestrictions = if (deviceOwner) {
            runCatching { dpm.getUserRestrictions(admin) }.getOrNull()
        } else {
            null
        }
        return Restriction.entries.map { r ->
            val saved = prefs.isRestrictionEnabled(r.key)
            val actualEnforced = deviceOwner && (systemRestrictions?.getBoolean(r.key, false) == true)
            RestrictionState(
                restriction = r,
                enabled = saved || actualEnforced,
                enforcedBySystem = actualEnforced
            )
        }
    }

    fun setRestriction(restriction: Restriction, enabled: Boolean): Outcome<String> {
        if (!isDeviceOwnerProvider()) {
            persistLocalRestrictionFlags(restriction, enabled)
            return Outcome.Success(
                value = restriction.key,
                message = "${restriction.label} guardado en perfil local (sin Admin/Device Owner)."
            )
        }
        if (restriction == Restriction.CONFIG_PRIVATE_DNS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Outcome.Failure("${restriction.label} requiere Android 10 o superior.")
        }
        return try {
            if (enabled) dpm.addUserRestriction(admin, restriction.key)
            else dpm.clearUserRestriction(admin, restriction.key)

            val enforcedAfter = runCatching {
                dpm.getUserRestrictions(admin).getBoolean(restriction.key, enabled)
            }.getOrDefault(enabled)

            if (enforcedAfter != enabled) {
                return Outcome.Failure(
                    "Android no permitió ${if (enabled) "activar" else "desactivar"} ${restriction.label}."
                )
            }

            persistLocalRestrictionFlags(restriction, enabled)
            if (restriction == Restriction.CONFIG_VPN && !enabled) {
                prefs.alwaysOnVpnPackage = ""
                prefs.alwaysOnVpnLockdown = false
                runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
            }
            Outcome.Success(
                value = restriction.key,
                message = "${restriction.label} ${if (enabled) "aplicado" else "desactivado"} por sistema."
            )
        } catch (error: Exception) {
            Outcome.Failure(error.message ?: "No se pudo aplicar ${restriction.detail}", error)
        }
    }

    fun applyAllSavedRestrictions(): Outcome<Int> {
        if (!isDeviceOwnerProvider()) {
            return Outcome.Success(0, "Restricciones guardadas en perfil local (modo sin Admin).")
        }
        val updateInProgress = AgentUpdateManager.isUpdateInProgress(appContext)
        val antiResetActive = AntiResetGuard.isAntiResetLockActive(appContext)
        var applied = 0
        Restriction.entries.forEach { r ->
            if (r == Restriction.CONFIG_PRIVATE_DNS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@forEach
            }
            val shouldAdd = resolveRestrictionEnabled(
                key = r.key,
                savedEnabled = prefs.isRestrictionEnabled(r.key),
                override = prefs.restrictionOverride(r.key),
                antiResetActive = antiResetActive,
                updateInProgress = updateInProgress,
                allowExternalVpn = prefs.allowExternalVpn,
                allowAppUpdates = prefs.allowAppUpdates,
            )
            runCatching {
                if (shouldAdd) dpm.addUserRestriction(admin, r.key) else dpm.clearUserRestriction(admin, r.key)
                applied++
            }
        }
        if (prefs.allowExternalVpn) {
            runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
        }
        onReapplySystemUpdates()
        AntiResetGuard.enforceIfActive(appContext)
        return Outcome.Success(applied, "$applied restricciones sincronizadas con el sistema.")
    }

    private fun persistLocalRestrictionFlags(restriction: Restriction, enabled: Boolean) {
        prefs.setRestrictionEnabled(restriction.key, enabled)
        prefs.setRestrictionOverride(restriction.key, enabled)
        AntiResetGuard.syncDirectBootRestrictionOverride(appContext, restriction.key, enabled)
        if (restriction == Restriction.DEBUGGING && enabled) {
            prefs.adbKeepEnabledByAdmin = false
            AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = false)
        }
        if (restriction == Restriction.CONFIG_VPN) {
            prefs.allowExternalVpn = !enabled
        }
        if (restriction == Restriction.INSTALL_APPS) {
            prefs.allowAppUpdates = !enabled
        }
    }

    companion object {
        fun resolveRestrictionEnabled(
            key: String,
            savedEnabled: Boolean,
            override: Boolean?,
            antiResetActive: Boolean,
            updateInProgress: Boolean,
            protectedKeys: Collection<String> = AntiResetGuard.PROTECTED_RESTRICTIONS,
            allowExternalVpn: Boolean? = null,
            allowAppUpdates: Boolean? = null,
        ): Boolean {
            if (key == UserManager.DISALLOW_INSTALL_APPS && updateInProgress) return false
            if (key == UserManager.DISALLOW_CONFIG_VPN && allowExternalVpn == true && override != true) return false
            if (key == UserManager.DISALLOW_INSTALL_APPS && allowAppUpdates != null && override == null) return !allowAppUpdates
            if (override != null) return override
            if (savedEnabled) return true
            return antiResetActive && key in protectedKeys
        }
    }
}
