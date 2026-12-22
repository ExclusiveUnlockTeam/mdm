package com.mdm.agent.vpn

import java.io.File

/**
 * Custom DNS rule engine supporting exact domains, wildcards (`*.domain.com`),
 * allowlist overrides (`!domain.com`, `!*.domain.com`), and `#` comments.
 */
class CustomRules {
    enum class Verdict { ALLOW, BLOCK, NONE }

    private val blockExact = HashSet<String>()
    private val allowExact = HashSet<String>()
    private val blockWild = ArrayList<String>()
    private val allowWild = ArrayList<String>()

    fun addLine(raw: String) {
        var line = raw.trim().lowercase()
        if (line.isEmpty() || line.startsWith("#")) return
        val allow = line.startsWith("!")
        if (allow) line = line.substring(1).trim()
        if (line.startsWith("*.")) {
            val suffix = line.substring(2).trimEnd('.')
            if (suffix.indexOf('.') > 0) {
                val target = if (allow) allowWild else blockWild
                if (suffix !in target) target.add(suffix)
            }
        } else {
            val normalized = DomainMatcher.normalize(line) ?: line.trimEnd('.')
            if (normalized.indexOf('.') > 0) {
                (if (allow) allowExact else blockExact).add(normalized)
            }
        }
    }

    fun size(): Int = blockExact.size + allowExact.size + blockWild.size + allowWild.size

    fun verdict(domain: String): Verdict {
        val clean = domain.trim().lowercase().trimEnd('.')
        if (clean.isEmpty()) return Verdict.NONE
        if (matches(clean, allowExact, allowWild)) return Verdict.ALLOW
        if (matches(clean, blockExact, blockWild)) return Verdict.BLOCK
        return Verdict.NONE
    }

    private fun matches(domain: String, exact: Set<String>, wild: List<String>): Boolean {
        var n = domain
        while (true) {
            if (exact.contains(n)) return true
            val dot = n.indexOf('.')
            if (dot < 0) break
            n = n.substring(dot + 1)
            if (n.isEmpty()) break
        }
        for (suffix in wild) {
            if (domain.length > suffix.length + 1 && domain.endsWith(".$suffix")) {
                return true
            }
        }
        return false
    }

    companion object {
        fun load(file: File?): CustomRules {
            val rules = CustomRules()
            if (file == null || !file.isFile) return rules
            runCatching {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { rules.addLine(it) }
                }
            }
            return rules
        }

        fun parseText(text: String): CustomRules {
            val rules = CustomRules()
            text.lineSequence().forEach { rules.addLine(it) }
            return rules
        }

        fun saveText(file: File, text: String) {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File(parent, "${file.name}.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            tmp.renameTo(file)
        }
    }
}
