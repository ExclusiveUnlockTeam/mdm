package com.mdm.agent.vpn

import android.content.Context
import android.net.Uri
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class RemoteDnsSyncResult(
    val ok: Boolean,
    val blockedCount: Int,
    val allowedCount: Int,
    val packagesCount: Int = 0,
    val error: String? = null
)

class BlocklistRepository(private val context: Context) {

    private val prefs = Prefs(context)
    val matcher = DomainMatcher()

    private val customTrackersFile = File(context.filesDir, "trackers_custom.txt")
    private val customFile = File(context.filesDir, "custom_blocked.txt")
    private val allowFile = File(context.filesDir, "allowlist.txt")
    private val remoteBlockedFile = File(context.filesDir, "remote_dns_blocked.txt")
    private val remoteAllowFile = File(context.filesDir, "remote_dns_allowlist.txt")
    private val remoteRawJsonFile = File(context.filesDir, "remote_dns_cache.json")
    private val autoMdmBlockedFile = File(context.filesDir, "auto_mdm_blocked.txt")
    private val mdmAllowFile = File(context.filesDir, "mdm_allowlist.txt")
    private val adsDebloatBlockedFile = File(context.filesDir, "ads_debloat_blocked.txt")

    @Volatile var adsCount = 0; private set
    @Volatile var trackersCount = 0; private set
    @Volatile var adultCount = 0; private set
    @Volatile var customCount = 0; private set
    @Volatile var remoteCount = 0; private set
    @Volatile var allowCount = 0; private set
    @Volatile var totalCount = 0; private set

    fun hasCustomTrackersFile(): Boolean = customTrackersFile.exists() && customTrackersFile.length() > 0L

    fun trackersDomains(): List<String> {
        val set = if (hasCustomTrackersFile()) {
            readDomains(customTrackersFile)
        } else {
            readAsset("blocklists/trackers.txt")
        }
        return set.sorted()
    }

    fun importTrackersTxt(uri: Uri): Int {
        val rawText = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader().readText()
        }.orEmpty()
        val imported = HashSet<String>()
        for (raw in rawText.lineSequence()) {
            if (imported.size >= MAX_IMPORT) break
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue
            val parts = line.split(Regex("\\s+"))
            if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1")) {
                line = parts[1]
            }
            val d = DomainMatcher.normalize(line) ?: continue
            if (d == "localhost" || d.endsWith(".local")) continue
            imported.add(d)
        }
        if (imported.isEmpty()) return 0
        writeDomains(customTrackersFile, imported)
        prefs.dnsConfigMode = DnsConfigMode.AUTO
        reload()
        return imported.size
    }

    fun resetTrackersTxt() {
        runCatching {
            if (customTrackersFile.exists()) customTrackersFile.delete()
        }
        prefs.dnsConfigMode = DnsConfigMode.AUTO
        reload()
    }

    @Synchronized
    fun reload() {
        val blocked = HashSet<String>(4096)
        val allow = HashSet<String>()
        var trackers = 0

        if (prefs.dnsConfigMode == DnsConfigMode.AUTO) {
            val set = if (hasCustomTrackersFile()) {
                readDomains(customTrackersFile)
            } else {
                readAsset("blocklists/trackers.txt")
            }
            trackers = set.size
            blocked.addAll(set)
        }

        val mdmAllowed = readDomains(mdmAllowFile)
        val autoMdmBlocked = readDomains(autoMdmBlockedFile)
        val adsDebloatBlocked = readDomains(adsDebloatBlockedFile)
        autoMdmBlocked.removeAll(mdmAllowed)
        adsDebloatBlocked.removeAll(mdmAllowed)
        blocked.addAll(autoMdmBlocked)
        blocked.addAll(adsDebloatBlocked)

        val protectedHosts = protectedServerHosts()
        blocked.removeAll(protectedHosts)
        blocked.removeAll(mdmAllowed)
        allow.addAll(protectedHosts)
        allow.addAll(mdmAllowed)

        adsCount = 0
        trackersCount = trackers
        adultCount = 0
        customCount = if (hasCustomTrackersFile()) trackers else 0
        remoteCount = autoMdmBlocked.size
        allowCount = mdmAllowed.size
        totalCount = blocked.size
        matcher.load(blocked, allow)
        GuardState.domainsLoaded = blocked.size
        GuardState.publish()
    }

    private fun protectedServerHosts(): Set<String> {
        val out = HashSet<String>()
        DomainMatcher.normalize("exclusiveunlock.xyz")?.let(out::add)
        runCatching {
            val saved = com.mdm.agent.storage.SecureStorage(context).serverUrl()
            if (!saved.isNullOrBlank()) {
                java.net.URI(saved).host?.let { DomainMatcher.normalize(it)?.let(out::add) }
            }
        }
        return out
    }

    fun isBlocked(host: String): Boolean = matcher.isBlocked(host)

    fun protectedServerHostsSet(): Set<String> = protectedServerHosts()

    fun autoMdmDomains(): List<String> = readDomains(autoMdmBlockedFile).sorted()

    fun isMdmDomainAllowed(host: String): Boolean {
        val norm = DomainMatcher.normalize(host) ?: return false
        if (MdmDnsThreatPolicy.isProtectedHost(norm, protectedServerHosts())) return true
        val allowed = readDomains(mdmAllowFile)
        var candidate = norm
        while (true) {
            if (candidate in allowed) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
            if (candidate.indexOf('.') < 0) return false
        }
    }

    @Synchronized
    fun blockMdmDomains(domains: Collection<String>): Int {
        if (domains.isEmpty()) return 0
        val protectedHosts = protectedServerHosts()
        val allowed = readDomains(mdmAllowFile)
        val current = readDomains(autoMdmBlockedFile)
        var added = 0
        domains.forEach { raw ->
            val norm = DomainMatcher.normalize(raw) ?: return@forEach
            if (MdmDnsThreatPolicy.isProtectedHost(norm, protectedHosts)) return@forEach
            if (norm in allowed) return@forEach
            if (current.add(norm)) added++
        }
        if (added > 0) {
            writeDomains(autoMdmBlockedFile, current)
            reload()
        }
        return added
    }

    @Synchronized
    fun blockAdDomains(domains: Collection<String>): Int {
        if (domains.isEmpty()) return 0
        val protectedHosts = protectedServerHosts()
        val allowed = readDomains(mdmAllowFile)
        val current = readDomains(adsDebloatBlockedFile)
        var added = 0
        domains.forEach { raw ->
            val norm = DomainMatcher.normalize(raw) ?: return@forEach
            if (MdmDnsThreatPolicy.isProtectedHost(norm, protectedHosts)) return@forEach
            if (norm in allowed) return@forEach
            if (current.add(norm)) added++
        }
        if (added > 0) {
            writeDomains(adsDebloatBlockedFile, current)
            reload()
        }
        return added
    }

    @Synchronized
    fun allowMdmDomain(domain: String) {
        val norm = DomainMatcher.normalize(domain) ?: return
        val current = readDomains(autoMdmBlockedFile)
        current.remove(norm)
        writeDomains(autoMdmBlockedFile, current)
        val allowed = readDomains(mdmAllowFile)
        allowed.add(norm)
        writeDomains(mdmAllowFile, allowed)
        reload()
    }

    @Synchronized
    fun clearAutoMdmDomains() {
        writeDomains(autoMdmBlockedFile, HashSet())
        reload()
    }

    fun customDomains(): List<String> = readDomains(customFile).sorted()

    fun remoteDomains(): List<String> = readDomains(remoteBlockedFile).sorted()

    fun blacklistDomains(): List<String> = trackersDomains()

    fun allowDomains(): List<String> = emptyList()

    fun syncRemoteJson(url: String = prefs.remoteDnsUrl): RemoteDnsSyncResult {
        val targetUrl = url.trim().ifBlank { Prefs.DEFAULT_REMOTE_DNS_URL }
        if (!targetUrl.startsWith("https://", ignoreCase = true) &&
            !targetUrl.startsWith("http://", ignoreCase = true)
        ) {
            val err = "URL inválida (usa https:// o http://)"
            prefs.remoteDnsLastError = err
            return RemoteDnsSyncResult(false, remoteCount, 0, 0, err)
        }
        prefs.remoteDnsUrl = targetUrl

        return runCatching {
            val body = fetchRemoteJsonWithRetry(targetUrl)
            val parsed = RemoteDnsJson.parse(body)
            writeTextFile(remoteRawJsonFile, body)
            writeDomains(remoteBlockedFile, parsed.blocked)
            writeDomains(remoteAllowFile, parsed.allowed)

            parsed.blockedPackages.forEach { prefs.addManualBlacklistPackage(it) }
            parsed.wifiBlockedPackages.forEach { prefs.setWifiBlocked(it, true) }
            parsed.mobileBlockedPackages.forEach { prefs.setMobileBlocked(it, true) }

            prefs.remoteDnsEnabled = true
            prefs.remoteDnsLastSyncAt = System.currentTimeMillis()
            prefs.remoteDnsLastError = null
            prefs.remoteDnsCount = parsed.blocked.size
            reload()
            RemoteDnsSyncResult(
                ok = true,
                blockedCount = parsed.blocked.size,
                allowedCount = parsed.allowed.size,
                packagesCount = (parsed.blockedPackages + parsed.wifiBlockedPackages + parsed.mobileBlockedPackages).size,
                error = null
            )
        }.getOrElse { error ->
            val msg = error.message ?: "Error al sincronizar JSON remoto"
            prefs.remoteDnsLastError = msg
            RemoteDnsSyncResult(false, remoteCount, 0, 0, msg)
        }
    }

    private fun fetchRemoteJsonWithRetry(targetUrl: String): String {
        val maxAttempts = 2
        var lastError: Exception? = null
        for (attempt in 1..maxAttempts) {
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json, text/plain;q=0.9")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "MDM-Agent/${com.mdm.agent.BuildConfig.VERSION_NAME}")
                if (attempt > 1) setRequestProperty("Connection", "close")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val retryable = com.mdm.agent.api.MyMDMApi.isRetryableServerStatus(code)
                    val err = com.mdm.agent.api.ServerHttpException(
                        code,
                        "HTTP $code al consultar $targetUrl"
                    )
                    if (!retryable || attempt >= maxAttempts) throw err
                    lastError = err
                } else {
                    return body
                }
            } catch (e: java.io.IOException) {
                if (e is java.net.UnknownHostException || e is javax.net.ssl.SSLException || attempt >= maxAttempts) {
                    throw e
                }
                lastError = e
            } finally {
                conn.disconnect()
            }
            Thread.sleep(500L * attempt)
        }
        throw lastError ?: IllegalStateException("Error al consultar $targetUrl")
    }

    fun exportDnsJson(): String {
        val trackers = readAsset("blocklists/trackers.txt").sorted()
        val custom = readDomains(customFile).sorted()
        val remote = readDomains(remoteBlockedFile).sorted()
        val combinedBlocked = (trackers + custom + remote).distinct().sorted()
        val combinedAllow = (readDomains(allowFile) + readDomains(remoteAllowFile)).distinct().sorted()
        val categories = linkedMapOf<String, Collection<String>>(
            "trackers" to trackers,
            "custom" to custom,
            "remote" to remote
        )
        return RemoteDnsJson.buildJson(
            blocked = combinedBlocked,
            allowed = combinedAllow,
            categories = categories,
            packages = prefs.manualBlacklistPackages().sorted(),
            wifiBlocked = prefs.wifiBlockedPackages().sorted(),
            mobileBlocked = prefs.mobileBlockedPackages().sorted(),
            endpoint = prefs.remoteDnsUrl
        )
    }

    fun addCustom(raw: String): Boolean {
        val d = DomainMatcher.normalize(raw) ?: return false
        val current = readDomains(customFile)
        val alreadyInRemote = prefs.remoteDnsEnabled && readDomains(remoteBlockedFile).contains(d)
        if (current.contains(d) || alreadyInRemote) return false
        current.add(d)
        writeDomains(customFile, current)
        reload()
        return true
    }

    fun removeFromBlacklist(raw: String) {
        val d = DomainMatcher.normalize(raw) ?: return
        var changed = false
        val custom = readDomains(customFile)
        if (custom.remove(d)) {
            writeDomains(customFile, custom)
            changed = true
        }
        val remote = readDomains(remoteBlockedFile)
        if (remote.remove(d)) {
            writeDomains(remoteBlockedFile, remote)
            prefs.remoteDnsCount = remote.size
            changed = true
        }
        if (changed) reload()
    }

    fun removeCustom(raw: String) = removeFromBlacklist(raw)

    fun addAllowed(raw: String): Boolean {
        val d = DomainMatcher.normalize(raw) ?: return false
        val current = readDomains(allowFile)
        if (current.contains(d)) return false
        current.add(d)
        writeDomains(allowFile, current)
        reload()
        return true
    }

    fun removeAllowed(raw: String) {
        val d = DomainMatcher.normalize(raw) ?: return
        var changed = false
        val current = readDomains(allowFile)
        if (current.remove(d)) {
            writeDomains(allowFile, current)
            changed = true
        }
        val remoteAllow = readDomains(remoteAllowFile)
        if (remoteAllow.remove(d)) {
            writeDomains(remoteAllowFile, remoteAllow)
            changed = true
        }
        if (changed) reload()
    }

    fun importFrom(uri: Uri): Int {
        val rawText = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader().readText()
        }.orEmpty()
        val trimmed = rawText.trim()
        val added = HashSet<String>()
        val addedAllow = HashSet<String>()

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching { RemoteDnsJson.parse(trimmed) }.getOrNull()?.let { parsed ->
                added.addAll(parsed.blocked.take(MAX_IMPORT))
                addedAllow.addAll(parsed.allowed.take(MAX_IMPORT))
                parsed.blockedPackages.forEach { prefs.addManualBlacklistPackage(it) }
                parsed.wifiBlockedPackages.forEach { prefs.setWifiBlocked(it, true) }
                parsed.mobileBlockedPackages.forEach { prefs.setMobileBlocked(it, true) }
            }
        } else {
            for (raw in rawText.lineSequence()) {
                if (added.size > MAX_IMPORT) break
                var line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue
                val parts = line.split(Regex("\\s+"))
                if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1")) {
                    line = parts[1]
                }
                val d = DomainMatcher.normalize(line) ?: continue
                if (d == "localhost" || d.endsWith(".local")) continue
                added.add(d)
            }
        }

        val current = readDomains(customFile)
        var count = 0
        for (d in added) if (current.add(d)) count++
        writeDomains(customFile, current)

        if (addedAllow.isNotEmpty()) {
            val currentAllow = readDomains(allowFile)
            currentAllow.addAll(addedAllow)
            writeDomains(allowFile, currentAllow)
        }

        reload()
        return count
    }

    fun clearCustom() {
        writeDomains(customFile, HashSet())
        writeDomains(remoteBlockedFile, HashSet())
        prefs.remoteDnsCount = 0
        reload()
    }

    private fun readAsset(path: String): Set<String> {
        val out = HashSet<String>(1024)
        runCatching {
            context.assets.open(path).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val t = line.trim()
                    if (t.isEmpty() || t.startsWith("#")) return@forEach
                    DomainMatcher.normalize(t)?.let { out.add(it) }
                }
            }
        }
        return out
    }

    private fun readDomains(file: File): HashSet<String> {
        val out = HashSet<String>()
        runCatching {
            if (file.exists()) {
                file.readLines().forEach { line ->
                    val t = line.trim()
                    if (t.isNotEmpty() && !t.startsWith("#")) DomainMatcher.normalize(t)?.let { out.add(it) }
                }
            }
        }
        return out
    }

    private fun writeDomains(file: File, domains: Set<String>) {
        writeTextFile(file, domains.sorted().joinToString("\n"))
    }

    private fun writeTextFile(file: File, content: String) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(content)
            tmp.renameTo(file)
        }
    }

    companion object {
        private const val MAX_IMPORT = 300_000
    }
}
