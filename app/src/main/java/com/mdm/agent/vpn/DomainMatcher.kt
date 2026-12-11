package com.mdm.agent.vpn

import java.util.concurrent.atomic.AtomicReference

class DomainMatcher {

    class Rules(val exact: Set<String>, val whitelist: Set<String>)

    private val rules = AtomicReference(Rules(emptySet(), emptySet()))

    val size: Int get() = rules.get().exact.size

    fun load(blocked: Collection<String>, allowed: Collection<String> = emptyList()) {
        rules.set(
            Rules(
                blocked.mapNotNull { normalize(it) }.toHashSet(),
                allowed.mapNotNull { normalize(it) }.toHashSet()
            )
        )
    }

    fun isBlocked(host: String): Boolean {
        val name = normalize(host) ?: return false
        val r = rules.get()
        if (r.exact.isEmpty()) return false
        if (r.whitelist.isNotEmpty() && matches(name, r.whitelist)) return false
        return matches(name, r.exact)
    }

    private fun matches(name: String, set: Set<String>): Boolean {
        var candidate = name
        while (true) {
            if (set.contains(candidate)) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
            if (candidate.indexOf('.') < 0) return false
        }
    }

    companion object {
        fun normalize(raw: String): String? {
            var s = raw.trim().lowercase()
            if (s.startsWith("||")) s = s.removePrefix("||")
            if (s.startsWith("|")) s = s.removePrefix("|")
            s = s.trimEnd('^', '/')
            if (s.contains('/')) s = s.substringBefore('/')
            s = s.trimEnd('.')
            if (s.isEmpty() || s.length > 253) return null
            if (!s.contains('.')) return null
            for (c in s) {
                if (!(c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '-' || c == '_')) return null
            }
            return s
        }
    }
}
