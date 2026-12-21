package com.mdm.agent.admin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object AppListCache {
    private const val PREFS_NAME = "app_list_cache_prefs"
    private const val KEY_CACHED_APPS = "cached_apps_v2"

    private val lock = Any()
    @Volatile private var memoryCache: List<ManagedAppRule>? = null

    fun load(context: Context): List<ManagedAppRule> = synchronized(lock) {
        memoryCache?.let { return it }
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CACHED_APPS, null)
            ?: return emptyList()
        val decoded = decodeJson(raw)
        memoryCache = decoded
        return decoded
    }

    fun save(context: Context, apps: List<ManagedAppRule>) = synchronized(lock) {
        val snapshot = apps.toList()
        memoryCache = snapshot
        persistLocked(context, snapshot)
    }

    fun removePackage(context: Context, packageName: String) = synchronized(lock) {
        val current = loadLocked(context)
        if (current.isEmpty()) return
        val next = applyRemove(current, packageName)
        if (next !== current) {
            memoryCache = next
            persistLocked(context, next)
        }
    }

    fun updatePackageRule(
        context: Context,
        packageName: String,
        transform: (ManagedAppRule) -> ManagedAppRule
    ) = synchronized(lock) {
        val current = loadLocked(context)
        if (current.isEmpty()) return
        val next = applyUpdate(current, packageName, transform)
        if (next !== current) {
            memoryCache = next
            persistLocked(context, next)
        }
    }

    internal fun clearMemoryForTests() = synchronized(lock) {
        memoryCache = null
    }

    internal fun applyRemove(
        current: List<ManagedAppRule>,
        packageName: String
    ): List<ManagedAppRule> {
        val next = current.filterNot { it.packageName == packageName }
        return if (next.size == current.size) current else next
    }

    internal fun applyUpdate(
        current: List<ManagedAppRule>,
        packageName: String,
        transform: (ManagedAppRule) -> ManagedAppRule
    ): List<ManagedAppRule> {
        var changed = false
        val next = current.map { rule ->
            if (rule.packageName == packageName) {
                val updated = transform(rule)
                if (updated != rule) changed = true
                updated
            } else {
                rule
            }
        }
        return if (changed) next else current
    }

    private fun loadLocked(context: Context): List<ManagedAppRule> {
        memoryCache?.let { return it }
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CACHED_APPS, null)
            ?: return emptyList()
        val decoded = decodeJson(raw)
        memoryCache = decoded
        return decoded
    }

    private fun persistLocked(context: Context, apps: List<ManagedAppRule>) {
        runCatching {
            val encoded = encodeJson(apps)
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHED_APPS, encoded)
                .apply()
        }
    }

    internal fun encodeJson(apps: List<ManagedAppRule>): String {
        val array = JSONArray()
        apps.forEach { app ->
            array.put(
                JSONObject().apply {
                    put("packageName", app.packageName)
                    put("label", app.label)
                    put("isSystemApp", app.isSystemApp)
                    put("blockWifi", app.blockWifi)
                    put("blockMobile", app.blockMobile)
                    put("blacklistAction", app.blacklistAction.name)
                    put("versionName", app.versionName)
                    put("sourceApkPath", app.sourceApkPath)
                    put("hasLauncherIcon", app.hasLauncherIcon)
                    put("isThreatDetected", app.isThreatDetected)
                    put("hasDeviceAdmin", app.hasDeviceAdmin)
                    put("isManualBlacklist", app.isManualBlacklist)
                    put("isProtectedCore", app.isProtectedCore)
                    put("isHiddenInOs", app.isHiddenInOs)
                    put("isSuspendedInOs", app.isSuspendedInOs)
                }
            )
        }
        return array.toString()
    }

    internal fun decodeJson(raw: String): List<ManagedAppRule> = runCatching {
        val array = JSONArray(raw)
        val result = ArrayList<ManagedAppRule>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val pkg = obj.optString("packageName").trim()
            if (pkg.isEmpty()) continue
            val action = runCatching {
                BlacklistAction.valueOf(obj.optString("blacklistAction", BlacklistAction.NONE.name))
            }.getOrDefault(BlacklistAction.NONE)
            result.add(
                ManagedAppRule(
                    packageName = pkg,
                    label = obj.optString("label", pkg).ifBlank { pkg },
                    isSystemApp = obj.optBoolean("isSystemApp", false),
                    blockWifi = obj.optBoolean("blockWifi", false),
                    blockMobile = obj.optBoolean("blockMobile", false),
                    blacklistAction = action,
                    versionName = obj.optString("versionName", ""),
                    sourceApkPath = obj.optString("sourceApkPath", ""),
                    hasLauncherIcon = obj.optBoolean("hasLauncherIcon", true),
                    isThreatDetected = obj.optBoolean("isThreatDetected", false),
                    hasDeviceAdmin = obj.optBoolean("hasDeviceAdmin", false),
                    isManualBlacklist = obj.optBoolean("isManualBlacklist", false),
                    isProtectedCore = obj.optBoolean("isProtectedCore", false),
                    isHiddenInOs = obj.optBoolean("isHiddenInOs", false),
                    isSuspendedInOs = obj.optBoolean("isSuspendedInOs", false),
                )
            )
        }
        result
    }.getOrDefault(emptyList())
}
