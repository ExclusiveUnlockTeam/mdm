package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import com.mdm.agent.core.Outcome
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import com.mdm.agent.vpn.VpnMode
import java.net.Inet4Address
import java.net.InetAddress
import org.json.JSONObject

/**
 * Manages DNS (auto/manual/private), VPN rules, and per-app network firewall policies.
 */
class NetworkPolicyController(
    context: Context,
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
    private val prefs: Prefs,
    private val blocklistRepository: BlocklistRepository,
    private val restrictionController: RestrictionController,
    private val isDeviceOwnerProvider: () -> Boolean = { dpm.isDeviceOwnerApp(context.applicationContext.packageName) },
) {
    private val appContext = context.applicationContext

    fun setAppNetworkRule(packageName: String, blockWifi: Boolean, blockMobile: Boolean) {
        prefs.setWifiBlocked(packageName, blockWifi)
        prefs.setMobileBlocked(packageName, blockMobile)
        AppListCache.updatePackageRule(appContext, packageName) {
            it.copy(blockWifi = blockWifi, blockMobile = blockMobile)
        }
        if ((blockWifi || blockMobile) && prefs.vpnMode != VpnMode.APP_FIREWALL) {
            prefs.vpnMode = VpnMode.APP_FIREWALL
        }
        MdmVpnService.rebuildIfActive(appContext)
    }

    fun reapplySavedDnsAndVpn() {
        if (!isDeviceOwnerProvider()) return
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
        if (prefs.allowExternalVpn) {
            runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
        } else {
            val vpnPkg = prefs.alwaysOnVpnPackage.trim()
            if (vpnPkg.isNotBlank()) {
                runCatching { dpm.setAlwaysOnVpnPackage(admin, vpnPkg, prefs.alwaysOnVpnLockdown) }
            }
        }
    }

    fun setAllowExternalVpn(allow: Boolean): Outcome<String> {
        prefs.allowExternalVpn = allow
        if (allow) {
            prefs.alwaysOnVpnPackage = ""
            prefs.alwaysOnVpnLockdown = false
            val res = restrictionController.setRestriction(Restriction.CONFIG_VPN, false)
            if (isDeviceOwnerProvider()) {
                runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
            }
            val msg = if (isDeviceOwnerProvider()) {
                "Apps de VPN externas permitidas (sin bloqueo Always-On)."
            } else {
                "Apps de VPN externas permitidas en perfil local."
            }
            return when (res) {
                is Outcome.Success -> Outcome.Success(res.value, msg)
                is Outcome.Failure -> Outcome.Failure(msg, res.cause)
            }
        }
        return restrictionController.setRestriction(Restriction.CONFIG_VPN, true)
    }

    fun applyAutoDns(): Outcome<Int> {
        prefs.dnsConfigMode = DnsConfigMode.AUTO
        prefs.upstreamDnsPrimary = "1.1.1.1"
        prefs.upstreamDnsSecondary = "9.9.9.9"
        prefs.privateDnsModeName = PrivateDnsMode.OPPORTUNISTIC.name
        blocklistRepository.reload()

        if (isDeviceOwnerProvider() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { dpm.setGlobalPrivateDnsModeOpportunistic(admin) }
        }
        if (GuardState.active.get() && prefs.vpnMode == VpnMode.DNS_GUARD) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        val blockedMdm = blocklistRepository.autoMdmDomains().size
        val msg = if (blockedMdm > 0) {
            "DNS Automático aplicado ($blockedMdm DNS MDM / IT Admin bloqueados)."
        } else {
            "DNS Automático aplicado con auto-bloqueo MDM / IT Admin."
        }
        return Outcome.Success(blockedMdm, msg)
    }

    fun applyManualDns(rawServer: String): Outcome<String> {
        val clean = rawServer.trim()
        if (clean.isBlank() || clean.any { it.isWhitespace() }) {
            return Outcome.Failure("Ingresa una IP (ej. 1.1.1.1) o servidor DNS válido (ej. dns.quad9.net).")
        }

        val isIpv4 = isValidIpv4(clean)
        if (!isIpv4 && !clean.contains('.')) {
            return Outcome.Failure("Formato DNS inválido. Usa una IPv4 (ej. 94.140.14.14) o un hostname (ej. dns.quad9.net).")
        }

        val resolvedIp = if (isIpv4) {
            clean
        } else {
            runCatching {
                InetAddress.getAllByName(clean)
                    .firstOrNull { it is Inet4Address }
                    ?.hostAddress
            }.getOrNull()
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

        if (isDeviceOwnerProvider() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val code = runCatching {
                if (isIpv4) {
                    dpm.setGlobalPrivateDnsModeOpportunistic(admin)
                } else {
                    dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, clean)
                }
            }.getOrDefault(-1)
            if (code == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) {
                return Outcome.Success(clean, "DNS Manual aplicado: $clean")
            }
        }

        val targetDetail = if (!isIpv4 && !resolvedIp.isNullOrBlank()) "$clean ($resolvedIp)" else clean
        val unresolvedNote = if (!isIpv4 && resolvedIp == null) " (pendiente de resolver)" else ""
        return Outcome.Success(
            value = clean,
            message = "DNS Manual guardado: $targetDetail$unresolvedNote. Funciona con la VPN local sin Admin."
        )
    }

    fun applyRemoteDnsConfig(
        mode: String? = null,
        server: String? = null,
        secondary: String? = null,
        remoteDnsUrl: String? = null,
        blockedDomains: Collection<String> = emptyList(),
        allowedDomains: Collection<String> = emptyList(),
        syncRemoteUrl: Boolean = true,
    ): Outcome<String> {
        val messages = mutableListOf<String>()
        val normalizedMode = mode?.trim()?.lowercase().orEmpty()
        val cleanServer = server?.trim().orEmpty()
        val cleanSecondary = secondary?.trim().orEmpty()
        val cleanRemoteUrl = remoteDnsUrl?.trim().orEmpty()

        when {
            normalizedMode == "auto" || normalizedMode == "off" -> {
                val res = applyAutoDns()
                if (res is Outcome.Failure) return res
                messages.add(res.messageOrReason())
            }
            normalizedMode == "manual" || normalizedMode == "private" -> {
                if (cleanServer.isNotBlank()) {
                    val res = applyManualDns(cleanServer)
                    if (res is Outcome.Failure) return res
                    messages.add(res.messageOrReason())
                }
            }
            cleanServer.isNotBlank() -> {
                val res = applyManualDns(cleanServer)
                if (res is Outcome.Failure) return res
                messages.add(res.messageOrReason())
            }
        }

        if (cleanSecondary.isNotBlank() && isValidIpv4(cleanSecondary)) {
            prefs.upstreamDnsSecondary = cleanSecondary
            messages.add("DNS secundario: $cleanSecondary.")
        }

        if (allowedDomains.isNotEmpty()) {
            val allowedAdded = blocklistRepository.allowMdmDomains(allowedDomains)
            if (allowedAdded > 0) messages.add("$allowedAdded dominio(s) permitidos.")
        }

        if (blockedDomains.isNotEmpty()) {
            val blockedAdded = blocklistRepository.blockMdmDomains(blockedDomains)
            if (blockedAdded > 0) messages.add("$blockedAdded dominio(s) bloqueados.")
        }

        if (cleanRemoteUrl.isNotBlank()) {
            if (syncRemoteUrl) {
                val syncRes = blocklistRepository.syncRemoteJson(cleanRemoteUrl)
                if (!syncRes.ok) {
                    return Outcome.Failure(syncRes.error ?: "No se pudo sincronizar DNS remoto.")
                }
                messages.add("Lista DNS remota sincronizada (${syncRes.blockedCount} bloqueados, ${syncRes.allowedCount} permitidos).")
            } else if (
                cleanRemoteUrl.startsWith("https://", ignoreCase = true) ||
                cleanRemoteUrl.startsWith("http://", ignoreCase = true)
            ) {
                prefs.remoteDnsUrl = cleanRemoteUrl
                prefs.remoteDnsEnabled = true
                messages.add("URL DNS remota configurada.")
            } else {
                return Outcome.Failure("URL DNS remota inválida.")
            }
        }

        MdmVpnService.rebuildIfActive(appContext)
        val summary = if (messages.isEmpty()) "Configuración DNS aplicada." else messages.joinToString(" ")
        return Outcome.Success(summary, summary)
    }

    fun currentDnsStatusJson(): JSONObject = JSONObject()
        .put("mode", prefs.dnsConfigMode.name.lowercase())
        .put("primary", prefs.upstreamDnsPrimary)
        .put("secondary", prefs.upstreamDnsSecondary)
        .put("manual_server", prefs.manualDnsServer)
        .put("private_dns_mode", prefs.privateDnsModeName.lowercase())
        .put("private_dns_host", prefs.privateDnsHost)
        .put("remote_dns_enabled", prefs.remoteDnsEnabled)
        .put("remote_dns_url", prefs.remoteDnsUrl)
        .put("remote_dns_count", prefs.remoteDnsCount)

    fun currentPrivateDnsMode(): PrivateDnsMode =
        runCatching { PrivateDnsMode.valueOf(prefs.privateDnsModeName) }.getOrDefault(PrivateDnsMode.OFF)

    fun prepareVpnIntent(): Intent? = VpnService.prepare(appContext)

    companion object {
        internal fun isValidIpv4(value: String): Boolean {
            val parts = value.split('.')
            if (parts.size != 4) return false
            return parts.all { part ->
                val n = part.toIntOrNull() ?: return false
                n in 0..255 && part == n.toString()
            }
        }
    }
}
