package com.mdm.agent.admin

enum class AppFilterCategory(val label: String) {
    ALL("Todas"),
    THREATS("MDM / Admin"),
    BLOCKED("Bloqueadas"),
    NO_WIFI("Sin Wi-Fi"),
    NO_MOBILE("Sin Datos"),
    USER("Usuario"),
    SYSTEM("Sistema"),
    SERVICES("Servicios")
}

object PackageSearchPolicy {
    private val PACKAGE_ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
    private val PLAY_STORE_ID_REGEX = Regex("[?&]id=([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+)+)")

    fun normalizePackageInput(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val fromUrl = PLAY_STORE_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (fromUrl != null && PACKAGE_ID_REGEX.matches(fromUrl)) {
            return fromUrl
        }

        val cleaned = trimmed
            .removePrefix("package:")
            .removePrefix("pkg:")
            .substringBefore("/")
            .substringBefore("?")
            .trim()
        return cleaned.takeIf { PACKAGE_ID_REGEX.matches(it) }
    }

    fun apkFileName(sourcePath: String): String {
        val normalized = sourcePath.trim().replace('\\', '/')
        if (normalized.isEmpty()) return ""
        return normalized.substringAfterLast('/').trim()
    }

    fun filterAndRank(
        apps: List<ManagedAppRule>,
        rawQuery: String,
        category: AppFilterCategory
    ): List<ManagedAppRule> {
        val tokens = rawQuery
            .trim()
            .lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        return apps
            .filter { app -> matchesCategory(app, category) }
            .mapNotNull { app ->
                if (tokens.isEmpty()) {
                    app to basePriority(app)
                } else {
                    val score = matchScore(app, tokens)
                    if (score != null) app to score else null
                }
            }
            .sortedWith(
                compareBy<Pair<ManagedAppRule, Int>> { it.second }
                    .thenByDescending { it.first.isThreatDetected }
                    .thenByDescending { it.first.hasNetworkBlock || it.first.isBlocked || it.first.isManualBlacklist }
                    .thenBy { it.first.label.lowercase() }
                    .thenBy { it.first.packageName.lowercase() }
            )
            .map { it.first }
    }

    private fun matchesCategory(app: ManagedAppRule, category: AppFilterCategory): Boolean = when (category) {
        AppFilterCategory.ALL -> true
        AppFilterCategory.THREATS -> app.isThreatDetected || app.hasDeviceAdmin
        AppFilterCategory.BLOCKED -> app.isBlocked || app.isManualBlacklist || app.hasNetworkBlock
        AppFilterCategory.NO_WIFI -> app.blockWifi
        AppFilterCategory.NO_MOBILE -> app.blockMobile
        AppFilterCategory.USER -> !app.isSystemApp
        AppFilterCategory.SYSTEM -> app.isSystemApp
        AppFilterCategory.SERVICES -> !app.hasLauncherIcon
    }

    private fun basePriority(app: ManagedAppRule): Int = when {
        app.isThreatDetected && !(app.isBlocked && app.blockWifi && app.blockMobile) -> 0
        app.isBlocked || app.isManualBlacklist || app.hasNetworkBlock -> 1
        app.isThreatDetected || app.hasDeviceAdmin -> 2
        app.hasLauncherIcon && !app.isSystemApp -> 3
        app.hasLauncherIcon -> 4
        else -> 5
    }

    private fun matchScore(app: ManagedAppRule, tokens: List<String>): Int? {
        val label = app.label.lowercase()
        val pkg = app.packageName.lowercase()
        val apkName = apkFileName(app.sourceApkPath).lowercase()
        val path = app.sourceApkPath.lowercase()
        val tags = buildString {
            if (app.isThreatDetected) append(" mdm knox it admin amenaza riesgo")
            if (app.hasDeviceAdmin) append(" device admin dpc")
            if (app.isSystemApp) append(" sistema system") else append(" usuario user")
            if (!app.hasLauncherIcon) append(" servicio service oculta headless sin icono")
            if (app.isBlocked || app.isManualBlacklist) append(" bloqueada blacklist suspendida oculta")
            if (app.blockWifi) append(" sin wifi")
            if (app.blockMobile) append(" sin datos mobile")
            if (app.versionName.isNotBlank()) {
                append(' ')
                append(app.versionName.lowercase())
            }
        }

        val fullQuery = tokens.joinToString(" ")
        var total = 0
        for (token in tokens) {
            val tokenScore = when {
                pkg == token || label == token -> 0
                label.startsWith(token) || pkg.startsWith(token) -> 10
                pkg.contains(".$token") || apkName.startsWith(token) -> 20
                label.contains(token) -> 30
                pkg.contains(token) -> 40
                apkName.contains(token) -> 50
                path.contains(token) -> 60
                tags.contains(token) -> 70
                else -> return null
            }
            total += tokenScore
        }

        if (label == fullQuery || pkg == fullQuery) total -= 25
        else if (label.startsWith(fullQuery) || pkg.startsWith(fullQuery)) total -= 10
        return total
    }
}
