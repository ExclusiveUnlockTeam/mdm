package com.mdm.agent.vpn

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class RemoteDnsRules(
    val blocked: Set<String>,
    val allowed: Set<String>,
    val blockedPackages: Set<String> = emptySet(),
    val wifiBlockedPackages: Set<String> = emptySet(),
    val mobileBlockedPackages: Set<String> = emptySet()
)

object RemoteDnsJson {
    private val allowKeys = setOf("allow", "allowed", "allowlist", "whitelist", "exempt")
    private val packageKeys = setOf("packages", "apps", "blacklist_apps", "blacklist_packages", "app_blacklist")
    private val wifiPackageKeys = setOf("wifi_blocked", "wifi_blocked_packages", "block_wifi")
    private val mobilePackageKeys = setOf("mobile_blocked", "mobile_blocked_packages", "block_mobile", "data_blocked")
    private val metadataKeys = setOf(
        "version",
        "updated_at",
        "updatedat",
        "created_at",
        "source",
        "name",
        "description",
        "url",
        "endpoint",
        "server",
        "message",
        "status",
        "count",
        "total",
        "total_domains"
    )

    private enum class NodeKind {
        BLOCK_DOMAIN,
        ALLOW_DOMAIN,
        BLOCK_PACKAGE,
        WIFI_BLOCK_PACKAGE,
        MOBILE_BLOCK_PACKAGE
    }

    internal fun parseRawValue(rawJson: String): Any? = JsonParser(rawJson.trimStart('\uFEFF')).parseValue()

    fun parse(rawJson: String): RemoteDnsRules {
        val trimmed = rawJson.trimStart('\uFEFF').trim()
        require(trimmed.isNotEmpty()) { "El archivo JSON está vacío." }
        val parsed = parseRawValue(trimmed)
        val blocked = LinkedHashSet<String>()
        val allowed = LinkedHashSet<String>()
        val blockedPackages = LinkedHashSet<String>()
        val wifiPackages = LinkedHashSet<String>()
        val mobilePackages = LinkedHashSet<String>()

        collectFromNode(
            node = parsed,
            kind = NodeKind.BLOCK_DOMAIN,
            inMetadata = false,
            blocked = blocked,
            allowed = allowed,
            blockedPackages = blockedPackages,
            wifiPackages = wifiPackages,
            mobilePackages = mobilePackages
        )
        return RemoteDnsRules(
            blocked = blocked,
            allowed = allowed,
            blockedPackages = blockedPackages,
            wifiBlockedPackages = wifiPackages,
            mobileBlockedPackages = mobilePackages
        )
    }

    fun buildJson(
        blocked: Collection<String>,
        allowed: Collection<String> = emptyList(),
        categories: Map<String, Collection<String>> = emptyMap(),
        packages: Collection<String> = emptyList(),
        wifiBlocked: Collection<String> = emptyList(),
        mobileBlocked: Collection<String> = emptyList(),
        endpoint: String = Prefs.DEFAULT_REMOTE_DNS_URL
    ): String {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val cleanBlocked = blocked.mapNotNull(::extractDomainCandidate).distinct().sorted()
        val cleanAllowed = allowed.mapNotNull(::extractDomainCandidate).distinct().sorted()
        val cleanPackages = packages.mapNotNull(::extractPackageCandidate).distinct().sorted()
        val cleanWifi = wifiBlocked.mapNotNull(::extractPackageCandidate).distinct().sorted()
        val cleanMobile = mobileBlocked.mapNotNull(::extractPackageCandidate).distinct().sorted()

        return buildString {
            appendLine("{")
            appendLine("  \"version\": 1,")
            appendLine("  \"source\": \"MDM-EU\",")
            appendLine("  \"updated_at\": \"${escapeJson(isoFormat.format(Date()))}\",")
            appendLine("  \"url\": \"${escapeJson(endpoint)}\",")
            if (categories.isNotEmpty()) {
                appendLine("  \"categories\": {")
                val entries = categories.entries.toList()
                entries.forEachIndexed { idx, (key, domains) ->
                    val list = domains.mapNotNull(::extractDomainCandidate).distinct().sorted()
                    val comma = if (idx < entries.lastIndex) "," else ""
                    append("    \"${escapeJson(key)}\": ")
                    appendJsonStringArray(list, indent = "    ")
                    appendLine(comma)
                }
                appendLine("  },")
            }
            append("  \"blacklist\": ")
            appendJsonStringArray(cleanBlocked, indent = "  ")
            appendLine(",")
            append("  \"allow\": ")
            appendJsonStringArray(cleanAllowed, indent = "  ")
            if (cleanPackages.isNotEmpty()) {
                appendLine(",")
                append("  \"packages\": ")
                appendJsonStringArray(cleanPackages, indent = "  ")
            }
            if (cleanWifi.isNotEmpty()) {
                appendLine(",")
                append("  \"wifi_blocked\": ")
                appendJsonStringArray(cleanWifi, indent = "  ")
            }
            if (cleanMobile.isNotEmpty()) {
                appendLine(",")
                append("  \"mobile_blocked\": ")
                appendJsonStringArray(cleanMobile, indent = "  ")
            }
            appendLine()
            append("}")
        }
    }

    internal fun extractDomainCandidate(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty() || s.startsWith("#") || s.startsWith("!")) return null
        val parts = s.split(Regex("\\s+"))
        if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1")) {
            s = parts[1]
        }
        val schemeIdx = s.indexOf("://")
        if (schemeIdx >= 0) {
            s = s.substring(schemeIdx + 3)
        }
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        if (s.contains(':')) {
            s = s.substringBefore(':')
        }
        if (s.startsWith("*.")) {
            s = s.removePrefix("*.")
        }
        val normalized = DomainMatcher.normalize(s) ?: return null
        if (normalized == "localhost" || normalized.endsWith(".local")) return null
        return normalized
    }

    internal fun extractPackageCandidate(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty() || !s.contains('.') || s.contains('/') || s.contains(' ')) return null
        return if (s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' }) s else null
    }

    private fun collectFromNode(
        node: Any?,
        kind: NodeKind,
        inMetadata: Boolean,
        blocked: MutableSet<String>,
        allowed: MutableSet<String>,
        blockedPackages: MutableSet<String>,
        wifiPackages: MutableSet<String>,
        mobilePackages: MutableSet<String>
    ) {
        if (inMetadata || node == null) return
        when (node) {
            is String -> {
                when (kind) {
                    NodeKind.BLOCK_DOMAIN -> extractDomainCandidate(node)?.let(blocked::add)
                    NodeKind.ALLOW_DOMAIN -> extractDomainCandidate(node)?.let(allowed::add)
                    NodeKind.BLOCK_PACKAGE -> extractPackageCandidate(node)?.let(blockedPackages::add)
                    NodeKind.WIFI_BLOCK_PACKAGE -> extractPackageCandidate(node)?.let(wifiPackages::add)
                    NodeKind.MOBILE_BLOCK_PACKAGE -> extractPackageCandidate(node)?.let(mobilePackages::add)
                }
            }
            is List<*> -> {
                node.forEach { child ->
                    collectFromNode(child, kind, inMetadata = false, blocked, allowed, blockedPackages, wifiPackages, mobilePackages)
                }
            }
            is Map<*, *> -> {
                node.forEach { (rawKey, value) ->
                    val key = (rawKey as? String)?.trim()?.lowercase().orEmpty()
                    val childMeta = key in metadataKeys
                    val childKind = when {
                        key in allowKeys -> NodeKind.ALLOW_DOMAIN
                        key in wifiPackageKeys -> NodeKind.WIFI_BLOCK_PACKAGE
                        key in mobilePackageKeys -> NodeKind.MOBILE_BLOCK_PACKAGE
                        key in packageKeys -> NodeKind.BLOCK_PACKAGE
                        else -> kind
                    }
                    collectFromNode(value, childKind, childMeta, blocked, allowed, blockedPackages, wifiPackages, mobilePackages)
                }
            }
        }
    }

    private fun StringBuilder.appendJsonStringArray(items: List<String>, indent: String) {
        if (items.isEmpty()) {
            append("[]")
            return
        }
        appendLine("[")
        items.forEachIndexed { idx, item ->
            val comma = if (idx < items.lastIndex) "," else ""
            appendLine("$indent  \"${escapeJson(item)}\"$comma")
        }
        append("$indent]")
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (c in value) {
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

    private class JsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) error("JSON incompleto")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> error("Carácter inesperado '$ch' en posición $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') error("Se esperaba clave JSON en posición $pos")
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') error("Se esperaba ':' en posición $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) error("Objeto JSON sin cerrar")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("Se esperaba ',' o '}' en posición $pos")
                }
            }
            error("Objeto JSON sin cerrar")
        }

        private fun parseArray(): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWhitespace()
                if (pos >= src.length) error("Arreglo JSON sin cerrar")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("Se esperaba ',' o ']' en posición $pos")
                }
            }
            error("Arreglo JSON sin cerrar")
        }

        private fun parseString(): String {
            pos++ // opening quote
            val out = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (pos >= src.length) error("Escape JSON incompleto")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> out.append(esc)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) error("Escape unicode incompleto")
                                val code = src.substring(pos, pos + 4).toInt(16)
                                out.append(code.toChar())
                                pos += 4
                            }
                            else -> out.append(esc)
                        }
                    }
                    else -> out.append(ch)
                }
            }
            error("Cadena JSON sin cerrar")
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else if (src.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                error("Booleano inválido en posición $pos")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            error("Valor null inválido en posición $pos")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && (src[pos] in '0'..'9' || src[pos] == '.' || src[pos] == 'e' || src[pos] == 'E' || src[pos] == '+' || src[pos] == '-')) {
                pos++
            }
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDoubleOrNull() ?: error("Número inválido '$token'")
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
