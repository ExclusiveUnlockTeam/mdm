package com.mdm.agent.vpn

import android.content.Context

enum class DnsConfigMode(val label: String) {
    AUTO("DNS Automático"),
    MANUAL("DNS Manual")
}

enum class VpnMode(val label: String, val description: String) {
    DNS_GUARD(
        "Guardián DNS",
        "Aplica el DNS configurado y bloquea automáticamente dominios de MDM / IT Admin."
    ),
    APP_FIREWALL(
        "Firewall Apps (Wi-Fi / Datos)",
        "Corta el acceso a Wi-Fi y/o Datos móviles de apps elegidas sin necesidad de Admin."
    )
}

class Prefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("mdmeu_local_policy", Context.MODE_PRIVATE)

    var vpnEnabled: Boolean
        get() = prefs.getBoolean("vpn_enabled", false)
        set(value) { prefs.edit().putBoolean("vpn_enabled", value).commit() }

    var vpnMode: VpnMode
        get() = runCatching { VpnMode.valueOf(prefs.getString("vpn_mode", VpnMode.DNS_GUARD.name) ?: VpnMode.DNS_GUARD.name) }
            .getOrDefault(VpnMode.DNS_GUARD)
        set(value) { prefs.edit().putString("vpn_mode", value.name).commit() }

    var dnsConfigMode: DnsConfigMode
        get() = runCatching { DnsConfigMode.valueOf(prefs.getString("dns_config_mode", DnsConfigMode.AUTO.name) ?: DnsConfigMode.AUTO.name) }
            .getOrDefault(DnsConfigMode.AUTO)
        set(value) { prefs.edit().putString("dns_config_mode", value.name).commit() }

    var manualDnsServer: String
        get() = prefs.getString("manual_dns_server", "") ?: ""
        set(value) { prefs.edit().putString("manual_dns_server", value.trim()).commit() }

    var manualDnsResolvedIp: String
        get() = prefs.getString("manual_dns_resolved_ip", "") ?: ""
        set(value) { prefs.edit().putString("manual_dns_resolved_ip", value.trim()).commit() }

    var interceptHardcodedDns: Boolean
        get() = prefs.getBoolean("intercept_hardcoded_dns", true)
        set(value) { prefs.edit().putBoolean("intercept_hardcoded_dns", value).commit() }

    var upstreamDnsPrimary: String
        get() = prefs.getString("upstream_dns_primary", "1.1.1.1") ?: "1.1.1.1"
        set(value) { prefs.edit().putString("upstream_dns_primary", value.trim().ifBlank { "1.1.1.1" }).commit() }

    var upstreamDnsSecondary: String
        get() = prefs.getString("upstream_dns_secondary", "9.9.9.9") ?: "9.9.9.9"
        set(value) { prefs.edit().putString("upstream_dns_secondary", value.trim().ifBlank { "9.9.9.9" }).commit() }

    fun upstreamServers(): List<String> {
        if (dnsConfigMode == DnsConfigMode.MANUAL) {
            val manualIp = manualDnsResolvedIp.trim()
            if (manualIp.isNotEmpty()) return listOf(manualIp)
        }
        return listOf("1.1.1.1", "9.9.9.9")
    }

    fun wifiBlockedPackages(): Set<String> =
        prefs.getStringSet("wifi_blocked_pkgs", emptySet())?.toSet().orEmpty()

    fun setWifiBlocked(packageName: String, blocked: Boolean) {
        val next = wifiBlockedPackages().toMutableSet()
        if (blocked) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("wifi_blocked_pkgs", next).commit()
    }

    fun mobileBlockedPackages(): Set<String> =
        prefs.getStringSet("mobile_blocked_pkgs", emptySet())?.toSet().orEmpty()

    fun setMobileBlocked(packageName: String, blocked: Boolean) {
        val next = mobileBlockedPackages().toMutableSet()
        if (blocked) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("mobile_blocked_pkgs", next).commit()
    }

    fun isRestrictionEnabled(key: String): Boolean =
        prefs.getBoolean("restriction_$key", false)

    fun setRestrictionEnabled(key: String, enabled: Boolean) {
        prefs.edit().putBoolean("restriction_$key", enabled).commit()
    }

    fun restrictionOverride(key: String): Boolean? {
        val raw = prefs.getString("restriction_override_$key", null) ?: return null
        return when (raw) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    fun setRestrictionOverride(key: String, enabled: Boolean?) {
        val editor = prefs.edit()
        if (enabled == null) {
            editor.remove("restriction_override_$key")
        } else {
            editor.putString("restriction_override_$key", enabled.toString())
        }
        editor.commit()
    }

    fun suspendedPackages(): Set<String> =
        prefs.getStringSet("blacklist_suspended_pkgs", emptySet())?.toSet().orEmpty()

    fun hiddenPackages(): Set<String> =
        prefs.getStringSet("blacklist_hidden_pkgs", emptySet())?.toSet().orEmpty()

    fun setPackageBlacklistState(packageName: String, state: String) {
        val suspended = suspendedPackages().toMutableSet()
        val hidden = hiddenPackages().toMutableSet()
        suspended.remove(packageName)
        hidden.remove(packageName)
        when (state) {
            "SUSPEND" -> suspended.add(packageName)
            "HIDE" -> hidden.add(packageName)
        }
        prefs.edit()
            .putStringSet("blacklist_suspended_pkgs", suspended)
            .putStringSet("blacklist_hidden_pkgs", hidden)
            .commit()
    }

    fun manualBlacklistPackages(): Set<String> =
        prefs.getStringSet("manual_blacklist_pkgs", emptySet())?.toSet().orEmpty()

    fun addManualBlacklistPackage(packageName: String) {
        val next = manualBlacklistPackages().toMutableSet()
        next.add(packageName)
        prefs.edit().putStringSet("manual_blacklist_pkgs", next).commit()
    }

    fun removeManualBlacklistPackage(packageName: String) {
        val next = manualBlacklistPackages().toMutableSet()
        next.remove(packageName)
        prefs.edit().putStringSet("manual_blacklist_pkgs", next).commit()
    }

    var privateDnsModeName: String
        get() = prefs.getString("private_dns_mode", "OFF") ?: "OFF"
        set(value) { prefs.edit().putString("private_dns_mode", value).commit() }

    var privateDnsHost: String
        get() = prefs.getString("private_dns_host", "security.cloudflare-dns.com") ?: "security.cloudflare-dns.com"
        set(value) { prefs.edit().putString("private_dns_host", value.trim()).commit() }

    var alwaysOnVpnPackage: String
        get() = prefs.getString("always_on_vpn_pkg", "") ?: ""
        set(value) { prefs.edit().putString("always_on_vpn_pkg", value.trim()).commit() }

    var alwaysOnVpnLockdown: Boolean
        get() = prefs.getBoolean("always_on_vpn_lockdown", false)
        set(value) { prefs.edit().putBoolean("always_on_vpn_lockdown", value).commit() }

    var remoteDnsEnabled: Boolean
        get() = prefs.getBoolean("remote_dns_enabled", false)
        set(value) { prefs.edit().putBoolean("remote_dns_enabled", value).commit() }

    var remoteDnsUrl: String
        get() = prefs.getString("remote_dns_url", DEFAULT_REMOTE_DNS_URL)?.trim()?.ifBlank { DEFAULT_REMOTE_DNS_URL }
            ?: DEFAULT_REMOTE_DNS_URL
        set(value) { prefs.edit().putString("remote_dns_url", value.trim().ifBlank { DEFAULT_REMOTE_DNS_URL }).commit() }

    var remoteDnsLastSyncAt: Long
        get() = prefs.getLong("remote_dns_last_sync_at", 0L)
        set(value) { prefs.edit().putLong("remote_dns_last_sync_at", value).commit() }

    var remoteDnsLastError: String?
        get() = prefs.getString("remote_dns_last_error", null)
        set(value) { prefs.edit().putString("remote_dns_last_error", value).commit() }

    var remoteDnsCount: Int
        get() = prefs.getInt("remote_dns_count", 0)
        set(value) { prefs.edit().putInt("remote_dns_count", value).commit() }

    var curatedLauncherEnabled: Boolean
        get() = prefs.getBoolean("curated_launcher_enabled", false)
        set(value) { prefs.edit().putBoolean("curated_launcher_enabled", value).commit() }

    var blockMdmOverlaysAndNotifications: Boolean
        get() = prefs.getBoolean("block_mdm_overlays_and_notifications", true)
        set(value) { prefs.edit().putBoolean("block_mdm_overlays_and_notifications", value).commit() }

    var suppressedMdmNotificationsCount: Int
        get() = prefs.getInt("suppressed_mdm_notifications_count", 0)
        set(value) { prefs.edit().putInt("suppressed_mdm_notifications_count", value.coerceAtLeast(0)).commit() }

    fun incrementSuppressedMdmNotifications() {
        val next = prefs.getInt("suppressed_mdm_notifications_count", 0) + 1
        prefs.edit().putInt("suppressed_mdm_notifications_count", next).apply()
    }

    fun resetStaleCuratedLauncherOnce() {
        if (!prefs.getBoolean("launcher_hidden_reset_v1", false)) {
            prefs.edit()
                .putBoolean("curated_launcher_enabled", false)
                .putBoolean("launcher_hidden_reset_v1", true)
                .apply()
        }
    }

    var launcherShowAllApps: Boolean
        get() = prefs.getBoolean("launcher_show_all_apps", false)
        set(value) { prefs.edit().putBoolean("launcher_show_all_apps", value).commit() }

    var launcherAllowWhatsapp: Boolean
        get() = prefs.getBoolean("launcher_allow_whatsapp", true)
        set(value) { prefs.edit().putBoolean("launcher_allow_whatsapp", value).commit() }

    var launcherAllowBanks: Boolean
        get() = prefs.getBoolean("launcher_allow_banks", true)
        set(value) { prefs.edit().putBoolean("launcher_allow_banks", value).commit() }

    var launcherAllowPlayStore: Boolean
        get() = prefs.getBoolean("launcher_allow_play_store", true)
        set(value) { prefs.edit().putBoolean("launcher_allow_play_store", value).commit() }

    var launcherAllowFacebook: Boolean
        get() = prefs.getBoolean("launcher_allow_facebook", true)
        set(value) { prefs.edit().putBoolean("launcher_allow_facebook", value).commit() }

    fun launcherExtraPackages(): Set<String> =
        prefs.getStringSet("launcher_extra_pkgs", emptySet())?.toSet().orEmpty()

    fun setLauncherExtraPackage(packageName: String, allowed: Boolean) {
        val next = launcherExtraPackages().toMutableSet()
        if (allowed) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("launcher_extra_pkgs", next).commit()
    }

    fun launcherExcludedPackages(): Set<String> =
        prefs.getStringSet("launcher_excluded_pkgs", emptySet())?.toSet().orEmpty()

    fun setLauncherExcludedPackage(packageName: String, excluded: Boolean) {
        val next = launcherExcludedPackages().toMutableSet()
        if (excluded) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("launcher_excluded_pkgs", next).commit()
    }

    var antiResetLockEnabled: Boolean
        get() = prefs.getBoolean("anti_reset_lock_enabled", false)
        set(value) { prefs.edit().putBoolean("anti_reset_lock_enabled", value).commit() }

    fun antiResetManualPackages(): Set<String> =
        prefs.getStringSet("anti_reset_manual_pkgs", emptySet())?.toSet().orEmpty()

    fun setAntiResetManualPackage(packageName: String, blocked: Boolean) {
        val next = antiResetManualPackages().toMutableSet()
        if (blocked) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("anti_reset_manual_pkgs", next).commit()
    }

    fun antiResetExcludedPackages(): Set<String> =
        prefs.getStringSet("anti_reset_excluded_pkgs", emptySet())?.toSet().orEmpty()

    fun setAntiResetExcludedPackage(packageName: String, excluded: Boolean) {
        val next = antiResetExcludedPackages().toMutableSet()
        if (excluded) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("anti_reset_excluded_pkgs", next).commit()
    }

    fun antiResetDetectedBlockedPackages(): Set<String> =
        prefs.getStringSet("anti_reset_detected_blocked_pkgs", emptySet())?.toSet().orEmpty()

    fun setAntiResetDetectedBlockedPackages(packages: Set<String>) {
        prefs.edit().putStringSet("anti_reset_detected_blocked_pkgs", packages).commit()
    }

    var antiBypassEnabled: Boolean
        get() = prefs.getBoolean("anti_bypass_enabled", true)
        set(value) { prefs.edit().putBoolean("anti_bypass_enabled", value).commit() }

    var antiBypassWatchdogEnabled: Boolean
        get() = prefs.getBoolean("anti_bypass_watchdog_enabled", true)
        set(value) { prefs.edit().putBoolean("anti_bypass_watchdog_enabled", value).commit() }

    var antiBypassBlockForceStop: Boolean
        get() = prefs.getBoolean("anti_bypass_block_force_stop", true)
        set(value) { prefs.edit().putBoolean("anti_bypass_block_force_stop", value).commit() }

    var allowAppUpdates: Boolean
        get() = prefs.getBoolean("allow_app_updates", true)
        set(value) { prefs.edit().putBoolean("allow_app_updates", value).commit() }

    var allowExternalVpn: Boolean
        get() = prefs.getBoolean("allow_external_vpn", true)
        set(value) { prefs.edit().putBoolean("allow_external_vpn", value).commit() }

    var blockSystemUpdates: Boolean
        get() = prefs.getBoolean("block_system_updates", false)
        set(value) { prefs.edit().putBoolean("block_system_updates", value).commit() }

    var adbKeepEnabledByAdmin: Boolean
        get() = prefs.getBoolean("adb_keep_enabled_by_admin", false)
        set(value) { prefs.edit().putBoolean("adb_keep_enabled_by_admin", value).commit() }

    var dnsTransportMode: DnsTransportMode
        get() = DnsTransportMode.fromKey(prefs.getString("dns_transport_mode", DnsTransportMode.DOH.key))
        set(value) { prefs.edit().putString("dns_transport_mode", value.key).commit() }

    var dnsProvider: DnsUpstreamProvider
        get() = DnsUpstreamProvider.fromKey(prefs.getString("dns_provider", DnsUpstreamProvider.CLOUDFLARE.key))
        set(value) { prefs.edit().putString("dns_provider", value.key).commit() }

    fun isDnsListEnabled(key: String, defaultEnabled: Boolean = false): Boolean =
        prefs.getBoolean("dns_list_enabled_$key", defaultEnabled)

    fun setDnsListEnabled(key: String, enabled: Boolean) {
        prefs.edit().putBoolean("dns_list_enabled_$key", enabled).commit()
    }

    companion object {
        const val DEFAULT_REMOTE_DNS_URL = "https://exclusiveunlock.xyz/storage/dns.json"
    }
}
