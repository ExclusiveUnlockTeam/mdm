package com.mdm.agent.vpn

import android.content.Context
import com.mdm.agent.core.MdmLogger
import com.mdm.agent.core.ProcessControlHelper

data class DefaultBlockEntry(
    val packageName: String,
    val explicitDomains: Set<String> = emptySet(),
)

/**
 * Loads and validates packages from `assets/default.txt` for automatic total blocking
 * (force-stop, suspend/hide, Wi-Fi + mobile data block, and DNS domain blocking).
 *
 * Supported line formats:
 * - `com.example.app`
 * - `com.example.app|domain1.com,domain2.com`
 */
object DefaultBlocklistPolicy {
    const val ASSET_PATH = "default.txt"

    fun load(context: Context): List<DefaultBlockEntry> {
        return runCatching {
            context.applicationContext.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { reader ->
                parseLines(reader.lineSequence())
            }
        }.onFailure { err ->
            MdmLogger.w("Could not read assets/$ASSET_PATH: ${err.message}")
        }.getOrDefault(emptyList())
    }

    fun parseText(text: String): List<DefaultBlockEntry> = parseLines(text.lineSequence())

    fun parseLines(lines: Sequence<String>): List<DefaultBlockEntry> {
        val merged = LinkedHashMap<String, LinkedHashSet<String>>()
        lines.forEach { rawLine ->
            val withoutComment = rawLine.substringBefore('#').trim()
            if (withoutComment.isEmpty()) return@forEach

            val separatorIndex = withoutComment.indexOf('|')
            val rawPackage = if (separatorIndex >= 0) {
                withoutComment.substring(0, separatorIndex).trim()
            } else {
                withoutComment
            }
            if (!ProcessControlHelper.isValidPackageName(rawPackage)) return@forEach

            val domains = merged.getOrPut(rawPackage) { LinkedHashSet() }
            if (separatorIndex >= 0) {
                val rawDomains = withoutComment.substring(separatorIndex + 1)
                rawDomains.split(',', ';', ' ', '\t').forEach { token ->
                    var candidate = token.trim().lowercase()
                    if (candidate.startsWith("https://")) candidate = candidate.removePrefix("https://")
                    if (candidate.startsWith("http://")) candidate = candidate.removePrefix("http://")
                    if (candidate.startsWith("*.")) candidate = candidate.removePrefix("*.")
                    val normalized = DomainMatcher.normalize(candidate)
                    if (normalized != null) {
                        domains.add(normalized)
                    }
                }
            }
        }
        return merged.map { (pkg, domains) ->
            DefaultBlockEntry(packageName = pkg, explicitDomains = domains.toSet())
        }
    }

    fun toMap(entries: List<DefaultBlockEntry>): Map<String, DefaultBlockEntry> =
        entries.associateBy { it.packageName }
}
