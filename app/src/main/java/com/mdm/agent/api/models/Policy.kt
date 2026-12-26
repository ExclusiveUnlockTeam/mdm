package com.mdm.agent.api.models

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

internal fun JSONObject.optNonNullString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = opt(key)?.toString()?.trim() ?: return null
    return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

internal fun JSONObject.optNonNullStringOf(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { optNonNullString(it) }

internal fun JSONArray.optNonNullStringAt(index: Int): String? {
    if (isNull(index)) return null
    val value = opt(index)?.toString()?.trim() ?: return null
    return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

data class PolicyDnsConfig(
    val mode: String? = null,
    val server: String? = null,
    val secondary: String? = null,
    val remoteDnsUrl: String? = null,
    val blockedDomains: List<String> = emptyList(),
    val allowedDomains: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("mode", mode ?: JSONObject.NULL)
        .put("server", server ?: JSONObject.NULL)
        .put("secondary", secondary ?: JSONObject.NULL)
        .put("remote_dns_url", remoteDnsUrl ?: JSONObject.NULL)
        .put("blocked_domains", JSONArray(blockedDomains))
        .put("allowed_domains", JSONArray(allowedDomains))

    companion object {
        fun fromJson(json: JSONObject): PolicyDnsConfig {
            val blocked = json.optJSONArray("blocked_domains")
            val allowed = json.optJSONArray("allowed_domains")
            return PolicyDnsConfig(
                mode = json.optNonNullString("mode")?.lowercase(),
                server = json.optNonNullStringOf("server", "primary", "private_dns_host", "dns_server"),
                secondary = json.optNonNullString("secondary"),
                remoteDnsUrl = json.optNonNullStringOf("remote_dns_url", "url"),
                blockedDomains = if (blocked != null) {
                    (0 until blocked.length()).mapNotNull { blocked.optNonNullStringAt(it) }.distinct()
                } else emptyList(),
                allowedDomains = if (allowed != null) {
                    (0 until allowed.length()).mapNotNull { allowed.optNonNullStringAt(it) }.distinct()
                } else emptyList(),
            )
        }
    }
}

data class LibraryItem(
    val id: String,
    val type: String,
    val name: String,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val fileName: String,
    val mimeType: String,
    val sha256: String,
    val sizeBytes: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type)
        .put("name", name)
        .put("package_name", packageName)
        .put("version_name", versionName)
        .put("version_code", versionCode)
        .put("file_name", fileName)
        .put("mime_type", mimeType)
        .put("sha256", sha256)
        .put("size_bytes", sizeBytes)

    companion object {
        fun fromJson(json: JSONObject): LibraryItem = LibraryItem(
            id = json.optNonNullString("id") ?: json.optLong("id", 0L).toString(),
            type = json.optNonNullString("type") ?: "file",
            name = json.optNonNullString("name") ?: json.optNonNullString("file_name") ?: "Elemento",
            packageName = json.optNonNullString("package_name"),
            versionName = json.optNonNullString("version_name"),
            versionCode = if (json.has("version_code") && !json.isNull("version_code")) {
                json.optLong("version_code", -1L).takeIf { it >= 0L }
            } else {
                null
            },
            fileName = json.optNonNullString("file_name") ?: "archivo",
            mimeType = json.optNonNullString("mime_type") ?: "application/octet-stream",
            sha256 = json.optNonNullString("sha256") ?: "",
            sizeBytes = json.optLong("size_bytes", 0L).coerceAtLeast(0L)
        )
    }
}

data class Policy(
    val revision: Int,
    val kioskEnabled: Boolean,
    val kioskType: String,
    val url: String,
    val allowedOrigins: List<String>,
    val orientation: String,
    val keepScreenOn: Boolean,
    val adminPinEnabled: Boolean,
    val adminPinHash: String?,
    val allowedApps: List<String> = emptyList(),
    val libraryItems: List<LibraryItem> = emptyList(),
    val syncIntervalMinutes: Int = DEFAULT_SYNC_INTERVAL_MINUTES,
    val launcherBackgroundColor: String = "#7E7F7B",
    val launcherBackground: LibraryItem? = null,
    val launcherAutoGrantPermissions: Boolean = true,
    val defaultVolume: Int? = null,
    val defaultBrightness: Int? = null,
    val organizationName: String = "",
    val blockedPackages: List<String> = emptyList(),
    val dnsConfig: PolicyDnsConfig? = null,
) {
    val isAppMode: Boolean get() = kioskType == "app" || kioskType == "launcher"
    val hasTarget: Boolean get() = when (kioskType) {
        "app" -> allowedApps.size == 1
        "launcher" -> libraryItems.isNotEmpty() || allowedApps.isNotEmpty()
        "web", "web_single", "web_open" -> url.isNotBlank()
        else -> false
    }

    fun toJson(): JSONObject = JSONObject()
        .put("organization_name", organizationName)
        .put("revision", revision)
        .put("kiosk_enabled", kioskEnabled)
        .put("kiosk_type", kioskType)
        .put("url", url)
        .put("allowed_origins", JSONArray(allowedOrigins))
        .put("allowed_apps", JSONArray(allowedApps))
        .put("library_items", JSONArray(libraryItems.map { it.toJson() }))
        .put("orientation", orientation)
        .put("keep_screen_on", keepScreenOn)
        .put("sync_interval_minutes", syncIntervalMinutes)
        .put("launcher_background_color", launcherBackgroundColor)
        .put("launcher_background", launcherBackground?.toJson())
        .put("launcher_auto_grant_permissions", launcherAutoGrantPermissions)
        .put("default_volume", defaultVolume)
        .put("default_brightness", defaultBrightness)
        .put("admin_pin_enabled", adminPinEnabled)
        .put("admin_pin_hash", adminPinHash)
        .put("blocked_packages", JSONArray(blockedPackages))
        .apply {
            if (dnsConfig != null) put("dns_config", dnsConfig.toJson())
        }

    companion object {
        fun fromJson(json: JSONObject): Policy {
            val source = if (!json.has("revision") && json.optJSONObject("policy") != null) {
                json.getJSONObject("policy")
            } else {
                json
            }
            val origins = source.optJSONArray("allowed_origins") ?: JSONArray()
            val apps = source.optJSONArray("allowed_apps") ?: JSONArray()
            val library = source.optJSONArray("library_items") ?: JSONArray()
            return Policy(
                revision = if (source.has("revision") && !source.isNull("revision")) source.optInt("revision", 1) else 1,
                kioskEnabled = source.optBoolean("kiosk_enabled", false),
                kioskType = source.optNonNullString("kiosk_type") ?: "web",
                url = source.optNonNullString("url") ?: "",
                allowedOrigins = (0 until origins.length()).mapNotNull { origins.optNonNullStringAt(it) },
                orientation = source.optNonNullString("orientation") ?: "auto",
                keepScreenOn = source.optBoolean("keep_screen_on", true),
                adminPinEnabled = source.optBoolean("admin_pin_enabled", false),
                adminPinHash = source.optNonNullString("admin_pin_hash"),
                allowedApps = (0 until apps.length()).mapNotNull { apps.optNonNullStringAt(it) }.distinct(),
                libraryItems = (0 until library.length()).mapNotNull { idx ->
                    library.optJSONObject(idx)
                        ?.let { runCatching { LibraryItem.fromJson(it) }.getOrNull() }
                        ?.takeIf { it.sha256.isNotBlank() }
                }.distinctBy { it.sha256 },
                syncIntervalMinutes = normalizeSyncInterval(
                    if (source.has("sync_interval_minutes") && !source.isNull("sync_interval_minutes")) {
                        source.optInt("sync_interval_minutes", DEFAULT_SYNC_INTERVAL_MINUTES)
                    } else {
                        DEFAULT_SYNC_INTERVAL_MINUTES
                    }
                ),
                launcherBackgroundColor = normalizedBackgroundColor(source.optNonNullString("launcher_background_color") ?: "#7E7F7B"),
                launcherBackground = source.optJSONObject("launcher_background")
                    ?.let { runCatching { LibraryItem.fromJson(it) }.getOrNull() }
                    ?.takeIf { it.sha256.isNotBlank() },
                launcherAutoGrantPermissions = source.optBoolean("launcher_auto_grant_permissions", true),
                defaultVolume = source.optNullablePercentage("default_volume"),
                defaultBrightness = source.optNullablePercentage("default_brightness"),
                organizationName = source.optNonNullString("organization_name").orEmpty(),
                blockedPackages = source.optJSONArray("blocked_packages")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optNonNullStringAt(it) }.distinct()
                }.orEmpty(),
                dnsConfig = source.optJSONObject("dns_config")?.let { PolicyDnsConfig.fromJson(it) }
                    ?: source.optNonNullStringOf("remote_dns_url", "dns_server")?.let {
                        PolicyDnsConfig(
                            server = source.optNonNullString("dns_server"),
                            remoteDnsUrl = source.optNonNullString("remote_dns_url"),
                        )
                    }
            )
        }

        private fun JSONObject.optNullablePercentage(key: String): Int? {
            if (!has(key) || isNull(key)) return null
            val raw = opt(key)
            val value = when (raw) {
                is Number -> raw.toDouble().takeIf { it.isFinite() }?.roundToInt()
                is String -> raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.roundToInt()
                else -> null
            }
            return value?.coerceIn(0, 100)
        }

        const val DEFAULT_SYNC_INTERVAL_MINUTES = 2

        fun normalizeSyncInterval(value: Int): Int = value.coerceIn(1, 1440)

        fun normalizedBackgroundColor(value: String): String = if (Regex("^#[0-9A-Fa-f]{6}$").matches(value)) {
            value.uppercase()
        } else {
            "#7E7F7B"
        }
    }
}
