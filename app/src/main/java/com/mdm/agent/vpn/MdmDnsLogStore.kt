package com.mdm.agent.vpn

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

enum class MdmDnsEventSource(val label: String) {
    INSTALL_ATTEMPT("Intento de instalación"),
    PACKAGE_SCAN("Paquete MDM / IT Admin"),
    LIVE_DNS("DNS interceptado en vivo")
}

data class MdmDnsLogEntry(
    val id: String,
    val timestampMs: Long,
    val packageName: String?,
    val appLabel: String,
    val source: MdmDnsEventSource,
    val domains: List<String>,
    val packageBlocked: Boolean,
    val dnsBlocked: Boolean,
)

object MdmDnsLogStore {
    private const val FILE_NAME = "mdm_dns_log.json"
    private const val MAX_ENTRIES = 120

    private val lock = Any()
    @Volatile private var loaded = false
    private val buffer = ArrayList<MdmDnsLogEntry>()

    private val _entries = MutableStateFlow<List<MdmDnsLogEntry>>(emptyList())
    val entries: StateFlow<List<MdmDnsLogEntry>> = _entries.asStateFlow()

    fun loadIfNeeded(context: Context): List<MdmDnsLogEntry> {
        synchronized(lock) {
            if (loaded) return _entries.value
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            val parsed = if (file.isFile) {
                runCatching { decodeJson(file.readText()) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            buffer.clear()
            buffer.addAll(parsed.take(MAX_ENTRIES))
            loaded = true
            val snapshot = buffer.toList()
            _entries.value = snapshot
            return snapshot
        }
    }

    fun record(
        context: Context,
        packageName: String?,
        appLabel: String,
        source: MdmDnsEventSource,
        domains: Collection<String>,
        packageBlocked: Boolean,
        dnsBlocked: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): MdmDnsLogEntry {
        val cleanPkg = packageName?.trim()?.ifBlank { null }
        val cleanDomains = domains.mapNotNull { DomainMatcher.normalize(it) }.distinct().sorted()
        val cleanLabel = appLabel.trim().ifBlank { cleanPkg ?: "Tráfico DNS MDM" }

        synchronized(lock) {
            loadIfNeeded(context)
            val existingIndex = buffer.indexOfFirst { entry ->
                if (cleanPkg != null && entry.packageName.equals(cleanPkg, ignoreCase = true) && entry.source == source) {
                    true
                } else if (cleanPkg == null && entry.packageName == null && entry.source == source && cleanDomains.size == 1 && entry.domains == cleanDomains) {
                    true
                } else {
                    false
                }
            }
            val mergedDomains = if (existingIndex >= 0) {
                (buffer[existingIndex].domains + cleanDomains).distinct().sorted()
            } else {
                cleanDomains
            }
            val existingPkgBlocked = if (existingIndex >= 0) buffer[existingIndex].packageBlocked else false
            val existingDnsBlocked = if (existingIndex >= 0) buffer[existingIndex].dnsBlocked else false
            if (existingIndex >= 0) {
                buffer.removeAt(existingIndex)
            }
            val entry = MdmDnsLogEntry(
                id = "${cleanPkg ?: mergedDomains.firstOrNull().orEmpty()}:${source.name}:$nowMs",
                timestampMs = nowMs,
                packageName = cleanPkg,
                appLabel = cleanLabel,
                source = source,
                domains = mergedDomains,
                packageBlocked = packageBlocked || existingPkgBlocked,
                dnsBlocked = dnsBlocked || existingDnsBlocked,
            )
            buffer.add(0, entry)
            while (buffer.size > MAX_ENTRIES) {
                buffer.removeAt(buffer.lastIndex)
            }
            persistLocked(context.applicationContext)
            _entries.value = buffer.toList()
            return entry
        }
    }

    fun removeDomainOrPackage(context: Context, packageName: String?, domain: String?) {
        synchronized(lock) {
            loadIfNeeded(context)
            val normDomain = domain?.let { DomainMatcher.normalize(it) }
            val cleanPkg = packageName?.trim()?.ifBlank { null }
            val iterator = buffer.listIterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                if (cleanPkg != null && item.packageName.equals(cleanPkg, ignoreCase = true)) {
                    iterator.remove()
                } else if (normDomain != null && normDomain in item.domains) {
                    val remaining = item.domains.filterNot { it == normDomain }
                    if (remaining.isEmpty() && item.packageName == null) {
                        iterator.remove()
                    } else {
                        iterator.set(item.copy(domains = remaining))
                    }
                }
            }
            persistLocked(context.applicationContext)
            _entries.value = buffer.toList()
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            buffer.clear()
            loaded = true
            persistLocked(context.applicationContext)
            _entries.value = emptyList()
        }
    }

    private fun persistLocked(appContext: Context) {
        runCatching {
            val file = File(appContext.filesDir, FILE_NAME)
            val tmp = File(appContext.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(encodeJson(buffer))
            tmp.renameTo(file)
        }
    }

    internal fun encodeJson(entries: List<MdmDnsLogEntry>): String = buildString {
        appendLine("[")
        entries.forEachIndexed { idx, e ->
            val comma = if (idx < entries.lastIndex) "," else ""
            appendLine("  {")
            appendLine("    \"id\": \"${escape(e.id)}\",")
            appendLine("    \"timestampMs\": ${e.timestampMs},")
            appendLine("    \"packageName\": ${if (e.packageName == null) "null" else "\"${escape(e.packageName)}\""},")
            appendLine("    \"appLabel\": \"${escape(e.appLabel)}\",")
            appendLine("    \"source\": \"${e.source.name}\",")
            append("    \"domains\": [")
            e.domains.forEachIndexed { dIdx, d ->
                if (dIdx > 0) append(", ")
                append("\"${escape(d)}\"")
            }
            appendLine("],")
            appendLine("    \"packageBlocked\": ${e.packageBlocked},")
            appendLine("    \"dnsBlocked\": ${e.dnsBlocked}")
            appendLine("  }$comma")
        }
        append("]")
    }

    internal fun decodeJson(raw: String): List<MdmDnsLogEntry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val parsed = RemoteDnsJson.parseRawValue(trimmed) as? List<*> ?: return emptyList()
        return parsed.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val id = map["id"] as? String ?: return@mapNotNull null
            val ts = (map["timestampMs"] as? Number)?.toLong() ?: 0L
            val pkg = (map["packageName"] as? String)?.ifBlank { null }
            val label = (map["appLabel"] as? String).orEmpty().ifBlank { pkg ?: "MDM / IT Admin" }
            val sourceName = map["source"] as? String
            val source = runCatching { MdmDnsEventSource.valueOf(sourceName ?: "") }
                .getOrDefault(MdmDnsEventSource.PACKAGE_SCAN)
            val domains = (map["domains"] as? List<*>)
                ?.mapNotNull { (it as? String)?.let(DomainMatcher::normalize) }
                ?.distinct()
                .orEmpty()
            val pkgBlocked = map["packageBlocked"] as? Boolean ?: false
            val dnsBlocked = map["dnsBlocked"] as? Boolean ?: false
            MdmDnsLogEntry(
                id = id,
                timestampMs = ts,
                packageName = pkg,
                appLabel = label,
                source = source,
                domains = domains,
                packageBlocked = pkgBlocked,
                dnsBlocked = dnsBlocked,
            )
        }
    }

    private fun escape(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }
}
