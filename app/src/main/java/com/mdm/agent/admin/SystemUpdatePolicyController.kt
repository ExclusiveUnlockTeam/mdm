package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.app.admin.SystemUpdatePolicy
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.mdm.agent.core.Outcome
import com.mdm.agent.vpn.MdmPackageDnsMonitor
import com.mdm.agent.vpn.Prefs

/**
 * Manages OS OTA update deferral and app installation/update blocking.
 */
class SystemUpdatePolicyController(
    context: Context,
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
    private val prefs: Prefs,
    private val restrictionController: RestrictionController,
    private val isDeviceOwnerProvider: () -> Boolean = { dpm.isDeviceOwnerApp(context.applicationContext.packageName) },
) {
    private val appContext = context.applicationContext

    fun setBlockSystemUpdates(block: Boolean): Outcome<Int> {
        prefs.blockSystemUpdates = block
        if (!isDeviceOwnerProvider()) {
            val msg = if (block) {
                "Bloqueo de actualizaciones del sistema guardado en perfil local."
            } else {
                "Actualizaciones del sistema permitidas en perfil local."
            }
            return Outcome.Success(0, msg)
        }
        return try {
            val affectedUpdaters = applySystemUpdatePolicyInternal(block)
            val msg = if (block) {
                val extra = if (affectedUpdaters > 0) " y $affectedUpdaters actualizador(es) OTA pausado(s)" else ""
                "Actualizaciones del sistema pospuestas (OTA)$extra."
            } else {
                val extra = if (affectedUpdaters > 0) " y $affectedUpdaters actualizador(es) OTA restaurado(s)" else ""
                "Actualizaciones del sistema permitidas$extra."
            }
            Outcome.Success(affectedUpdaters, msg)
        } catch (error: Exception) {
            Outcome.Failure(error.message ?: "No se pudo actualizar la política OTA.", error)
        }
    }

    fun reapplySystemUpdatePolicy() {
        if (!isDeviceOwnerProvider()) return
        runCatching { applySystemUpdatePolicyInternal(prefs.blockSystemUpdates) }
    }

    fun setBlockAppUpdates(block: Boolean): Outcome<String> {
        prefs.allowAppUpdates = !block
        val result = restrictionController.setRestriction(Restriction.INSTALL_APPS, block)
        val msg = if (block) {
            if (isDeviceOwnerProvider()) {
                "Actualizaciones e instalaciones de apps bloqueadas."
            } else {
                "Bloqueo de actualizaciones de apps guardado en perfil local."
            }
        } else {
            if (isDeviceOwnerProvider()) {
                "Actualizaciones e instalaciones de apps permitidas."
            } else {
                "Actualizaciones de apps permitidas en perfil local."
            }
        }
        return when (result) {
            is Outcome.Success -> Outcome.Success(result.value, msg)
            is Outcome.Failure -> Outcome.Failure(msg, result.cause)
        }
    }

    private fun applySystemUpdatePolicyInternal(block: Boolean): Int {
        dpm.setSystemUpdatePolicy(
            admin,
            if (block) SystemUpdatePolicy.createPostponeInstallPolicy() else null
        )
        var affected = 0
        OTA_UPDATER_PACKAGES.forEach { pkg ->
            val installed = runCatching {
                appContext.packageManager.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                true
            }.getOrDefault(false)
            if (!installed) return@forEach
            if (block) {
                MdmPackageDnsMonitor.stopPackageProcesses(appContext, pkg)
                val hiddenOk = runCatching { dpm.setApplicationHidden(admin, pkg, true) }.getOrDefault(false)
                val suspendedOk = if (!hiddenOk) {
                    runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true).isEmpty() }.getOrDefault(false)
                } else {
                    false
                }
                if (hiddenOk) {
                    prefs.setPackageBlacklistState(pkg, BlacklistAction.HIDE.name)
                    AppListCache.updatePackageRule(appContext, pkg) {
                        it.copy(blacklistAction = BlacklistAction.HIDE, isHiddenInOs = true, isSuspendedInOs = false)
                    }
                    affected++
                } else if (suspendedOk) {
                    prefs.setPackageBlacklistState(pkg, BlacklistAction.SUSPEND.name)
                    AppListCache.updatePackageRule(appContext, pkg) {
                        it.copy(blacklistAction = BlacklistAction.SUSPEND, isHiddenInOs = false, isSuspendedInOs = true)
                    }
                    affected++
                }
            } else {
                val wasManaged = pkg in prefs.hiddenPackages() || pkg in prefs.suspendedPackages()
                if (wasManaged) {
                    runCatching { dpm.setApplicationHidden(admin, pkg, false) }
                    runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), false) }
                    prefs.setPackageBlacklistState(pkg, BlacklistAction.NONE.name)
                    AppListCache.updatePackageRule(appContext, pkg) {
                        it.copy(blacklistAction = BlacklistAction.NONE, isHiddenInOs = false, isSuspendedInOs = false)
                    }
                    affected++
                }
            }
        }
        return affected
    }

    companion object {
        val OTA_UPDATER_PACKAGES: Set<String> = setOf(
            "com.wssyncmldm",
            "com.sec.android.soagent",
            "com.sec.android.fotaclient",
            "com.android.updater",
            "com.xiaomi.updater",
            "com.motorola.ccc.ota",
            "com.oplus.ota",
            "com.coloros.ota",
            "com.oppo.ota",
            "com.huawei.android.hwouc",
            "com.oneplus.opbackup",
            "com.lge.updatecenter"
        )
    }
}
