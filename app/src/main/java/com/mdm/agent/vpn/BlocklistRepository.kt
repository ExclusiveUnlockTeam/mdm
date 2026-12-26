package com.mdm.agent.vpn

import android.content.Context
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

data class DomainDecision(
    val blocked: Boolean,
    val allowedExplicitly: Boolean,
    val source: String? = null
)

class BlocklistRepository(private val context: Context) {

    private val prefs = Prefs(context)
    val matcher = DomainMatcher()

    private val remoteBlockedFile = File(context.filesDir, "remote_dns_blocked.txt")
    private val remoteAllowFile = File(context.filesDir, "remote_dns_allowlist.txt")
    private val remoteRawJsonFile = File(context.filesDir, "remote_dns_cache.json")
    private val autoMdmBlockedFile = File(context.filesDir, "auto_mdm_blocked.txt")
    private val mdmAllowFile = File(context.filesDir, "mdm_allowlist.txt")
    private val adsDebloatBlockedFile = File(context.filesDir, "ads_debloat_blocked.txt")
    private val customRulesFile = File(context.filesDir, "custom-rules.txt")

    private val customRulesRef = java.util.concurrent.atomic.AtomicReference(CustomRules())
    private val blocklistStoreRef = java.util.concurrent.atomic.AtomicReference(BlocklistStore())
    @Volatile private var protectedHostsSnapshot: Set<String> = emptySet()

    @Volatile var remoteCount = 0; private set
    @Volatile var deviceBlockedDomainsCount = 0; private set
    val hashedDomainsCount: Int get() = blocklistStoreRef.get().totalDomains()
    val customRulesCount: Int get() = customRulesRef.get().size()

    @Synchronized
    fun reload() {
        val blocked = HashSet<String>(4096)
        val allow = HashSet<String>()

        if (prefs.dnsConfigMode == DnsConfigMode.AUTO) {
            blocked.addAll(readAsset("blocklists/trackers.txt"))
        }

        val mdmAllowed = readDomains(mdmAllowFile)
        val autoMdmBlocked = readDomains(autoMdmBlockedFile)
        val adsDebloatBlocked = readDomains(adsDebloatBlockedFile)
        autoMdmBlocked.removeAll(mdmAllowed)
        adsDebloatBlocked.removeAll(mdmAllowed)
        blocked.addAll(autoMdmBlocked)
        blocked.addAll(adsDebloatBlocked)

        val protectedHosts = protectedServerHosts()
        protectedHostsSnapshot = protectedHosts
        blocked.removeAll(protectedHosts)
        blocked.removeAll(mdmAllowed)
        allow.addAll(protectedHosts)
        allow.addAll(mdmAllowed)

        val loadedCustom = CustomRules.load(customRulesFile)
        customRulesRef.set(loadedCustom)

        val nextStore = BlocklistStore()
        DnsListUpdater.CATALOG.forEach { spec ->
            if (prefs.isDnsListEnabled(spec.key, spec.defaultEnabled)) {
                val file = DnsListUpdater.listFile(context, spec.key)
                if (file.isFile) {
                    nextStore.loadFile(spec.key, file)
                }
            }
        }
        blocklistStoreRef.set(nextStore)

        val deviceFoundBlocked = HashSet<String>()
        deviceFoundBlocked.addAll(autoMdmBlocked)
        deviceFoundBlocked.addAll(adsDebloatBlocked)
        deviceFoundBlocked.addAll(MdmDnsLogStore.blockedDomains(context))
        deviceFoundBlocked.removeAll(protectedHosts)
        deviceFoundBlocked.removeAll(mdmAllowed)

        remoteCount = autoMdmBlocked.size
        deviceBlockedDomainsCount = deviceFoundBlocked.size
        matcher.load(blocked, allow)
        GuardState.hashedDomainsCount = nextStore.totalDomains()
        GuardState.deviceBlockedDomainsCount = deviceFoundBlocked.size
        GuardState.customRulesCount = loadedCustom.size()
        GuardState.publish()
    }

    fun evaluateDomain(host: String): DomainDecision {
        val norm = DomainMatcher.normalize(host) ?: return DomainDecision(blocked = false, allowedExplicitly = false)
        if (MdmDnsThreatPolicy.isProtectedHost(norm, protectedHostsSnapshot)) {
            return DomainDecision(blocked = false, allowedExplicitly = true, source = "protected")
        }
        when (customRulesRef.get().verdict(norm)) {
            CustomRules.Verdict.ALLOW -> return DomainDecision(blocked = false, allowedExplicitly = true, source = "custom")
            CustomRules.Verdict.BLOCK -> return DomainDecision(blocked = true, allowedExplicitly = false, source = "custom")
            CustomRules.Verdict.NONE -> Unit
        }
        if (matcher.isBlocked(norm)) {
            return DomainDecision(blocked = true, allowedExplicitly = false, source = "mdm")
        }
        val hashedList = blocklistStoreRef.get().blockingList(norm)
        if (hashedList != null) {
            return DomainDecision(blocked = true, allowedExplicitly = false, source = hashedList)
        }
        return DomainDecision(blocked = false, allowedExplicitly = false)
    }

    fun readCustomRulesText(): String = runCatching {
        if (customRulesFile.isFile) customRulesFile.readText(Charsets.UTF_8) else ""
    }.getOrDefault("")

    @Synchronized
    fun saveCustomRulesText(text: String): Int {
        CustomRules.saveText(customRulesFile, text)
        reload()
        return customRulesRef.get().size()
    }

    fun hashedListCounts(): Map<String, Int> = blocklistStoreRef.get().listCounts()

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

    fun isBlocked(host: String): Boolean = evaluateDomain(host).blocked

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
    fun allowMdmDomains(domains: Collection<String>): Int {
        if (domains.isEmpty()) return 0
        val current = readDomains(mdmAllowFile)
        var added = 0
        domains.forEach { raw ->
            val norm = DomainMatcher.normalize(raw) ?: return@forEach
            if (current.add(norm)) added++
        }
        if (added > 0) {
            writeDomains(mdmAllowFile, current)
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
}
