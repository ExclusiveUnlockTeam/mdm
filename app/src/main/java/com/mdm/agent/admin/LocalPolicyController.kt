package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.UserManager
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import com.mdm.agent.vpn.VpnMode
import java.net.InetAddress

/**
 * User restrictions a kiosk or managed profile typically wants.
 * Persisted locally even without Device Owner, and enforced at the OS level
 * automatically whenever Device Owner is active.
 */
enum class Restriction(val key: String, val label: String, val detail: String) {
    FACTORY_RESET(
        UserManager.DISALLOW_FACTORY_RESET,
        "Block factory reset",
        "DISALLOW_FACTORY_RESET"
    ),
    INSTALL_APPS(
        UserManager.DISALLOW_INSTALL_APPS,
        "Block app installs",
        "DISALLOW_INSTALL_APPS"
    ),
    UNINSTALL_APPS(
        UserManager.DISALLOW_UNINSTALL_APPS,
        "Block app uninstalls",
        "DISALLOW_UNINSTALL_APPS"
    ),
    SAFE_BOOT(
        UserManager.DISALLOW_SAFE_BOOT,
        "Block safe boot",
        "DISALLOW_SAFE_BOOT"
    ),
    DEBUGGING(
        UserManager.DISALLOW_DEBUGGING_FEATURES,
        "Block USB debugging",
        "DISALLOW_DEBUGGING_FEATURES"
    ),
    MODIFY_ACCOUNTS(
        UserManager.DISALLOW_MODIFY_ACCOUNTS,
        "Block account changes",
        "DISALLOW_MODIFY_ACCOUNTS"
    ),
    CONFIG_WIFI(
        UserManager.DISALLOW_CONFIG_WIFI,
        "Block Wi-Fi changes",
        "DISALLOW_CONFIG_WIFI"
    ),
    CONFIG_BLUETOOTH(
        UserManager.DISALLOW_CONFIG_BLUETOOTH,
        "Block Bluetooth changes",
        "DISALLOW_CONFIG_BLUETOOTH"
    ),
    CONFIG_PRIVATE_DNS(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) UserManager.DISALLOW_CONFIG_PRIVATE_DNS else "no_config_private_dns",
        "Block Private DNS edits",
        "DISALLOW_CONFIG_PRIVATE_DNS"
    ),
    CONFIG_VPN(
        UserManager.DISALLOW_CONFIG_VPN,
        "Block VPN edits",
        "DISALLOW_CONFIG_VPN"
    )
}

enum class BlacklistAction { NONE, SUSPEND, HIDE }

enum class PrivateDnsMode { OFF, OPPORTUNISTIC, SPECIFIED_HOST }

data class RestrictionState(
    val restriction: Restriction,
    val enabled: Boolean,
    val enforcedBySystem: Boolean
)

data class ManagedAppRule(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val blockWifi: Boolean,
    val blockMobile: Boolean,
    val blacklistAction: BlacklistAction
) {
    val hasNetworkBlock: Boolean get() = blockWifi || blockMobile
    val isBlocked: Boolean get() = blacklistAction != BlacklistAction.NONE
}

class LocalPolicyController(private val context: Context) {
    private val appContext = context.applicationContext
    private val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(appContext, AdminReceiver::class.java)
    val prefs = Prefs(appContext)
    val blocklistRepository = BlocklistRepository(appContext)

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(appContext.packageName)

    fun loadRestrictions(): List<RestrictionState> {
        val deviceOwner = isDeviceOwner()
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

    fun setRestriction(restriction: Restriction, enabled: Boolean): Pair<Boolean, String> {
        if (!isDeviceOwner()) {
            prefs.setRestrictionEnabled(restriction.key, enabled)
            prefs.setRestrictionOverride(restriction.key, enabled)
            AntiResetGuard.syncDirectBootRestrictionOverride(appContext, restriction.key, enabled)
            if (restriction == Restriction.DEBUGGING && enabled) {
                prefs.adbKeepEnabledByAdmin = false
                AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = false)
            }
            return true to "${restriction.label} guardado en perfil local (sin Admin/Device Owner)."
        }
        if (restriction == Restriction.CONFIG_PRIVATE_DNS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false to "${restriction.label} requiere Android 10 o superior."
        }
        return runCatching {
            if (enabled) dpm.addUserRestriction(admin, restriction.key)
            else dpm.clearUserRestriction(admin, restriction.key)

            val enforcedAfter = runCatching {
                dpm.getUserRestrictions(admin).getBoolean(restriction.key, enabled)
            }.getOrDefault(enabled)

            if (enforcedAfter != enabled) {
                return false to "Android no permitió ${if (enabled) "activar" else "desactivar"} ${restriction.label}."
            }

            prefs.setRestrictionEnabled(restriction.key, enabled)
            prefs.setRestrictionOverride(restriction.key, enabled)
            AntiResetGuard.syncDirectBootRestrictionOverride(appContext, restriction.key, enabled)
            if (restriction == Restriction.DEBUGGING && enabled) {
                prefs.adbKeepEnabledByAdmin = false
                AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = false)
            }
            true to "${restriction.label} ${if (enabled) "aplicado" else "desactivado"} por sistema."
        }.getOrElse { error ->
            false to (error.message ?: "No se pudo aplicar ${restriction.detail}")
        }
    }

    fun applyAllSavedRestrictions(): Pair<Boolean, String> {
        if (!isDeviceOwner()) {
            return true to "Restricciones guardadas en perfil local (modo sin Admin)."
        }
        val updateInProgress = com.mdm.agent.update.AgentUpdateManager.isUpdateInProgress(appContext)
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
            )
            runCatching {
                if (shouldAdd) dpm.addUserRestriction(admin, r.key) else dpm.clearUserRestriction(admin, r.key)
                applied++
            }
        }
        AntiResetGuard.enforceIfActive(appContext)
        return true to "$applied restricciones sincronizadas con el sistema."
    }

    fun loadInstalledApps(): List<ManagedAppRule> {
        val pm = appContext.packageManager
        val wifiBlocked = prefs.wifiBlockedPackages()
        val mobileBlocked = prefs.mobileBlockedPackages()
        val suspended = prefs.suspendedPackages()
        val hidden = prefs.hiddenPackages()

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_UNINSTALLED_PACKAGES
        }

        val apps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(flags)
            }
        }.getOrDefault(emptyList())

        return apps
            .filter { it.packageName != appContext.packageName }
            .filter { app ->
                val hasLauncher = pm.getLaunchIntentForPackage(app.packageName) != null
                val isUserApp = (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                val isAlreadyManaged = app.packageName in wifiBlocked ||
                    app.packageName in mobileBlocked ||
                    app.packageName in suspended ||
                    app.packageName in hidden
                hasLauncher || isUserApp || isAlreadyManaged
            }
            .map { app ->
                val pkg = app.packageName
                val action = when {
                    pkg in hidden -> BlacklistAction.HIDE
                    pkg in suspended -> BlacklistAction.SUSPEND
                    else -> BlacklistAction.NONE
                }
                ManagedAppRule(
                    packageName = pkg,
                    label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(pkg),
                    isSystemApp = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    blockWifi = pkg in wifiBlocked,
                    blockMobile = pkg in mobileBlocked,
                    blacklistAction = action
                )
            }
            .sortedWith(
                compareByDescending<ManagedAppRule> { it.hasNetworkBlock || it.isBlocked }
                    .thenBy { it.label.lowercase() }
            )
    }

    fun setAppNetworkRule(packageName: String, blockWifi: Boolean, blockMobile: Boolean) {
        prefs.setWifiBlocked(packageName, blockWifi)
        prefs.setMobileBlocked(packageName, blockMobile)
        if ((blockWifi || blockMobile) && prefs.vpnMode != VpnMode.APP_FIREWALL) {
            prefs.vpnMode = VpnMode.APP_FIREWALL
        }
        MdmVpnService.rebuildIfActive(appContext)
    }

    fun setAppBlacklistAction(packageName: String, action: BlacklistAction): Pair<Boolean, String> {
        prefs.setPackageBlacklistState(packageName, action.name)
        if (!isDeviceOwner()) {
            return true to "Regla guardada localmente (Suspender/Ocultar requiere Device Owner; usa Wi-Fi/Datos sin Admin)."
        }
        return runCatching {
            when (action) {
                BlacklistAction.NONE -> {
                    dpm.setApplicationHidden(admin, packageName, false)
                    dpm.setPackagesSuspended(admin, arrayOf(packageName), false)
                }
                BlacklistAction.SUSPEND -> {
                    dpm.setApplicationHidden(admin, packageName, false)
                    dpm.setPackagesSuspended(admin, arrayOf(packageName), true)
                }
                BlacklistAction.HIDE -> {
                    dpm.setPackagesSuspended(admin, arrayOf(packageName), false)
                    dpm.setApplicationHidden(admin, packageName, true)
                }
            }
            true to "Estado de $packageName actualizado."
        }.getOrElse { error ->
            false to (error.message ?: "Error al actualizar $packageName")
        }
    }

    fun syncManualBlacklist(): Pair<Boolean, String> {
        val manual = prefs.manualBlacklistPackages()
        if (!isDeviceOwner()) {
            return true to "${manual.size} paquetes en lista negra local (sin Admin)."
        }
        var okCount = 0
        manual.forEach { pkg ->
            if (pkg != appContext.packageName) {
                runCatching {
                    dpm.setPackagesSuspended(admin, arrayOf(pkg), true)
                    okCount++
                }
            }
        }
        return true to "$okCount paquetes suspendidos vía Device Owner."
    }

    fun syncAllSavedAppBlocks() {
        if (!isDeviceOwner()) return
        syncManualBlacklist()
        prefs.suspendedPackages().forEach { pkg ->
            if (pkg != appContext.packageName) {
                runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true) }
            }
        }
        prefs.hiddenPackages().forEach { pkg ->
            if (pkg != appContext.packageName) {
                runCatching { dpm.setApplicationHidden(admin, pkg, true) }
            }
        }
    }

    fun reapplySavedDnsAndVpn() {
        if (!isDeviceOwner()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (currentPrivateDnsMode()) {
                PrivateDnsMode.OPPORTUNISTIC -> runCatching {
                    dpm.setGlobalPrivateDnsModeOpportunistic(admin)
                }
                PrivateDnsMode.SPECIFIED_HOST -> {
                    val host = prefs.privateDnsHost.trim()
                    if (host.isNotBlank()) {
                        runCatching { dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, host) }
                    }
                }
                PrivateDnsMode.OFF -> Unit
            }
        }
        val vpnPkg = prefs.alwaysOnVpnPackage.trim()
        if (vpnPkg.isNotBlank()) {
            runCatching { dpm.setAlwaysOnVpnPackage(admin, vpnPkg, prefs.alwaysOnVpnLockdown) }
        }
    }

    fun applyAutoDns(): Pair<Boolean, String> {
        prefs.dnsConfigMode = DnsConfigMode.AUTO
        prefs.upstreamDnsPrimary = "1.1.1.1"
        prefs.upstreamDnsSecondary = "9.9.9.9"
        prefs.privateDnsModeName = PrivateDnsMode.OPPORTUNISTIC.name
        blocklistRepository.reload()

        if (isDeviceOwner() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { dpm.setGlobalPrivateDnsModeOpportunistic(admin) }
        }
        if (GuardState.active.get() && prefs.vpnMode == VpnMode.DNS_GUARD) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        val blockedMdm = blocklistRepository.autoMdmDomains().size
        return true to if (blockedMdm > 0) {
            "DNS Automático aplicado ($blockedMdm DNS MDM / IT Admin bloqueados)."
        } else {
            "DNS Automático aplicado con auto-bloqueo MDM / IT Admin."
        }
    }

    fun applyManualDns(rawServer: String): Pair<Boolean, String> {
        val clean = rawServer.trim()
        if (clean.isBlank() || clean.any { it.isWhitespace() }) {
            return false to "Ingresa una IP (ej. 1.1.1.1) o servidor DNS válido (ej. dns.quad9.net)."
        }

        val isIpv4 = isValidIpv4(clean)
        if (!isIpv4 && !clean.contains('.')) {
            return false to "Formato DNS inválido. Usa una IPv4 (ej. 94.140.14.14) o un hostname (ej. dns.quad9.net)."
        }

        val resolvedIp = if (isIpv4) {
            clean
        } else {
            runCatching {
                InetAddress.getAllByName(clean)
                    .firstOrNull { it is java.net.Inet4Address }
                    ?.hostAddress
            }.getOrNull()
        }

        if (!isIpv4 && resolvedIp == null && !isDeviceOwner()) {
            return false to "No se pudo resolver $clean. Verifica la red o ingresa la IP del DNS."
        }

        prefs.dnsConfigMode = DnsConfigMode.MANUAL
        prefs.manualDnsServer = clean
        prefs.manualDnsResolvedIp = resolvedIp.orEmpty()
        if (!resolvedIp.isNullOrBlank()) {
            prefs.upstreamDnsPrimary = resolvedIp
        }
        if (!isIpv4) {
            prefs.privateDnsModeName = PrivateDnsMode.SPECIFIED_HOST.name
            prefs.privateDnsHost = clean
        } else {
            prefs.privateDnsModeName = PrivateDnsMode.OPPORTUNISTIC.name
        }

        blocklistRepository.reload()
        if (GuardState.active.get() && prefs.vpnMode == VpnMode.DNS_GUARD) {
            MdmVpnService.rebuildIfActive(appContext)
        }

        if (isDeviceOwner() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val code = runCatching {
                if (isIpv4) {
                    dpm.setGlobalPrivateDnsModeOpportunistic(admin)
                } else {
                    dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, clean)
                }
            }.getOrDefault(-1)
            if (code == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) {
                return true to "DNS Manual aplicado: $clean"
            }
        }

        val targetDetail = if (!isIpv4 && !resolvedIp.isNullOrBlank()) "$clean ($resolvedIp)" else clean
        return true to "DNS Manual guardado ($targetDetail). Activa la VPN para aplicarlo sin Admin."
    }

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val n = part.toIntOrNull() ?: return false
            n in 0..255 && part == n.toString()
        }
    }

    fun currentPrivateDnsMode(): PrivateDnsMode =
        runCatching { PrivateDnsMode.valueOf(prefs.privateDnsModeName) }.getOrDefault(PrivateDnsMode.OFF)

    fun applyPrivateDns(mode: PrivateDnsMode, host: String): Pair<Boolean, String> {
        val cleanHost = host.trim()
        if (mode == PrivateDnsMode.SPECIFIED_HOST) {
            if (cleanHost.isBlank() || !cleanHost.contains('.')) {
                return false to "Ingresa un hostname DoT válido (ej. dns.quad9.net)."
            }
            val reachable = runCatching { InetAddress.getByName(cleanHost) != null }.getOrDefault(false)
            if (!reachable) {
                return false to "No se pudo resolver $cleanHost (verifica tu conexión)."
            }
        }

        prefs.privateDnsModeName = mode.name
        if (cleanHost.isNotBlank()) prefs.privateDnsHost = cleanHost

        if (!isDeviceOwner()) {
            // Without Device Owner, map the selected provider to the local VPN DNS Guard automatically.
            val mappedUpstream = when {
                cleanHost.contains("family.cloudflare") -> "1.1.1.3"
                cleanHost.contains("cloudflare") -> "1.1.1.1"
                cleanHost.contains("quad9") -> "9.9.9.9"
                cleanHost.contains("family.adguard") -> "94.140.14.15"
                cleanHost.contains("adguard") -> "94.140.14.14"
                cleanHost.contains("cleanbrowsing") -> "185.228.168.168"
                cleanHost.contains("google") -> "8.8.8.8"
                else -> prefs.upstreamDnsPrimary
            }
            prefs.upstreamDnsPrimary = mappedUpstream
            if (GuardState.active.get() && prefs.vpnMode == VpnMode.DNS_GUARD) {
                MdmVpnService.rebuildIfActive(appContext)
            }
            return true to "Configurado sin Admin usando Guardián DNS local ($mappedUpstream). Para DoT del sistema sin VPN abre Ajustes Red."
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false to "DNS Privado gestionado requiere Android 10 o superior."
        }

        return runCatching {
            val code = when (mode) {
                PrivateDnsMode.OFF,
                PrivateDnsMode.OPPORTUNISTIC -> dpm.setGlobalPrivateDnsModeOpportunistic(admin)
                PrivateDnsMode.SPECIFIED_HOST -> dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, cleanHost)
            }
            if (code == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) {
                true to if (mode == PrivateDnsMode.SPECIFIED_HOST) "DNS Privado DoT aplicado: $cleanHost" else "DNS Privado automático aplicado."
            } else {
                false to "El sistema rechazó el ajuste DNS (código $code)."
            }
        }.getOrElse { error ->
            false to (error.message ?: "Error al aplicar DNS Privado")
        }
    }

    fun applyAlwaysOnVpn(packageName: String, lockdown: Boolean): Pair<Boolean, String> {
        val pkg = packageName.trim()
        prefs.alwaysOnVpnPackage = pkg
        prefs.alwaysOnVpnLockdown = lockdown

        if (!isDeviceOwner()) {
            return true to "Preferencia VPN guardada sin Admin. Puedes usar la VPN Local integrada o abrir Ajustes VPN del sistema."
        }

        return runCatching {
            if (pkg.isBlank()) {
                dpm.setAlwaysOnVpnPackage(admin, null, false)
                true to "VPN Always-On desactivada."
            } else {
                dpm.setAlwaysOnVpnPackage(admin, pkg, lockdown)
                true to "VPN Always-On asignada a $pkg${if (lockdown) " (Lockdown)" else ""}."
            }
        }.getOrElse { error ->
            false to (error.message ?: "No se pudo configurar VPN Always-On")
        }
    }

    fun prepareVpnIntent(): Intent? = VpnService.prepare(appContext)

    companion object {
        fun resolveRestrictionEnabled(
            key: String,
            savedEnabled: Boolean,
            override: Boolean?,
            antiResetActive: Boolean,
            updateInProgress: Boolean,
            protectedKeys: Collection<String> = AntiResetGuard.PROTECTED_RESTRICTIONS,
        ): Boolean {
            if (key == UserManager.DISALLOW_INSTALL_APPS && updateInProgress) return false
            if (override != null) return override
            if (savedEnabled) return true
            return antiResetActive && key in protectedKeys
        }
    }
}
