package com.mdm.agent.vpn

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Arrays

/**
 * Pure-JVM DNS helper utilities: FNV-1a 64-bit domain hashing, NXDOMAIN builder,
 * response TTL inspection, query builder, TXT parsing, and SHA-256 hashing.
 */
object DnsCore {

    /** 64-bit FNV-1a hash of a lowercase domain name for compact blocklist lookup. */
    fun hashDomain(name: String): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325UL
        for (i in name.indices) {
            h = h xor name[i].code.toLong()
            h *= 0x100000001b3L
        }
        return h
    }

    /** Extract the query name from a DNS message, or null if malformed. */
    fun queryName(dns: ByteArray, len: Int): String? {
        if (len < 12) return null
        val sb = StringBuilder()
        var i = 12
        while (i < len) {
            val n = dns[i].toInt() and 0xFF
            if (n == 0) break
            if (n > 63 || i + 1 + n > len) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (j in 0 until n) {
                sb.append((dns[i + 1 + j].toInt() and 0xFF).toChar())
            }
            i += 1 + n
        }
        return if (sb.isEmpty()) null else sb.toString().lowercase()
    }

    /** End offset (exclusive) of the first question section, or -1 if malformed. */
    fun questionEnd(dns: ByteArray, len: Int): Int {
        if (len < 12) return -1
        var i = 12
        while (i < len) {
            val n = dns[i].toInt() and 0xFF
            if (n == 0) {
                i += 1
                break
            }
            if (n > 63 || i + 1 + n > len) return -1
            i += 1 + n
        }
        return if (i + 4 <= len) i + 4 else -1
    }

    /** Build an NXDOMAIN (rcode=3) response payload matching the query ID and question. */
    fun buildNxdomain(query: ByteArray, qlen: Int): ByteArray? {
        val qe = questionEnd(query, qlen)
        if (qe < 0) return null
        val out = ByteArrayOutputStream(qe)
        out.write(query[0].toInt() and 0xFF)
        out.write(query[1].toInt() and 0xFF)
        out.write(0x81) // QR=1, RD=1
        out.write(0x83) // RA=1, RCODE=3 (NXDOMAIN)
        out.write(0); out.write(1) // QDCOUNT=1
        out.write(0); out.write(0) // ANCOUNT=0
        out.write(0); out.write(0) // NSCOUNT=0
        out.write(0); out.write(0) // ARCOUNT=0
        out.write(query, 12, qe - 12)
        return out.toByteArray()
    }

    /** Minimum TTL (in seconds) across answer RRs of a DNS response, or -1 if unavailable. */
    fun minTtl(dns: ByteArray, len: Int): Int {
        if (len < 12) return -1
        val qd = u16(dns, 4)
        val an = u16(dns, 6)
        var i = 12
        repeat(qd) {
            i = skipName(dns, i, len)
            if (i < 0 || i + 4 > len) return -1
            i += 4
        }
        var min = Int.MAX_VALUE
        repeat(an) {
            i = skipName(dns, i, len)
            if (i < 0 || i + 10 > len) return -1
            val ttl = ((dns[i + 4].toLong() and 0xFFL) shl 24) or
                ((dns[i + 5].toLong() and 0xFFL) shl 16) or
                ((dns[i + 6].toLong() and 0xFFL) shl 8) or
                (dns[i + 7].toLong() and 0xFFL)
            val rdlen = u16(dns, i + 8)
            val clamped = ttl.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (clamped < min) min = clamped
            i += 10 + rdlen
            if (i > len) return -1
        }
        return if (min == Int.MAX_VALUE) -1 else min
    }

    /** Build a minimal DNS query message (RD set, single question). */
    fun buildQuery(name: String, qtype: Int = 1, id: Int = 1): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((id ushr 8) and 0xFF)
        out.write(id and 0xFF)
        out.write(0x01); out.write(0x00)
        out.write(0); out.write(1)
        out.write(0); out.write(0)
        out.write(0); out.write(0)
        out.write(0); out.write(0)
        name.trim().trimEnd('.').split('.').forEach { part ->
            if (part.isNotEmpty()) {
                out.write(part.length)
                for (c in part) out.write(c.code)
            }
        }
        out.write(0)
        out.write((qtype ushr 8) and 0xFF)
        out.write(qtype and 0xFF)
        out.write(0); out.write(1)
        return out.toByteArray()
    }

    /** Concatenated character-strings of the first TXT answer record, or null. */
    fun firstTxtRecord(dns: ByteArray, len: Int): String? {
        if (len < 12) return null
        val qd = u16(dns, 4)
        val an = u16(dns, 6)
        var i = 12
        repeat(qd) {
            i = skipName(dns, i, len)
            if (i < 0 || i + 4 > len) return null
            i += 4
        }
        repeat(an) {
            i = skipName(dns, i, len)
            if (i < 0 || i + 10 > len) return null
            val type = u16(dns, i)
            val rdlen = u16(dns, i + 8)
            val rdata = i + 10
            if (type == 16 && rdata + rdlen <= len) {
                val sb = StringBuilder()
                var j = rdata
                while (j < rdata + rdlen) {
                    val n = dns[j].toInt() and 0xFF
                    j++
                    for (k in 0 until n) {
                        if (j >= rdata + rdlen) break
                        sb.append((dns[j++].toInt() and 0xFF).toChar())
                    }
                }
                return sb.toString()
            }
            i = rdata + rdlen
        }
        return null
    }

    /** Lowercase SHA-256 hex digest of a byte array. */
    fun sha256Hex(data: ByteArray): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        md.digest(data).toHexStringLower()
    }.getOrDefault("")

    /** Lowercase SHA-256 hex digest of a file. */
    fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(65_536)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHexStringLower()
    }

    fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun skipName(dns: ByteArray, start: Int, len: Int): Int {
        var i = start
        while (i < len) {
            val n = dns[i].toInt() and 0xFF
            if (n == 0) return i + 1
            if ((n and 0xC0) == 0xC0) return if (i + 2 <= len) i + 2 else -1
            if (n > 63) return -1
            i += 1 + n
        }
        return -1
    }

    private fun ByteArray.toHexStringLower(): String {
        val hex = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }
}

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

/**
 * Stores downloaded DNS blocklist files as sorted, deduplicated 64-bit FNV-1a
 * domain hashes for low memory footprint (~8 bytes per domain) and fast binary search.
 */
class BlocklistStore {
    private val lists = LinkedHashMap<String, LongArray>()
    private val counts = LinkedHashMap<String, Int>()

    @Synchronized
    fun loadFile(listName: String, file: File): Int {
        if (!file.isFile) return 0
        val temp = ArrayList<Long>()
        runCatching {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    parseDomainFromLine(raw)?.let { domain ->
                        temp.add(DnsCore.hashDomain(domain))
                    }
                }
            }
        }
        val arr = compactSortedHashes(temp)
        lists[listName] = arr
        counts[listName] = arr.size
        return arr.size
    }

    @Synchronized
    fun loadDomains(listName: String, domains: Collection<String>): Int {
        val temp = ArrayList<Long>(domains.size)
        domains.forEach { raw ->
            parseDomainFromLine(raw)?.let { domain ->
                temp.add(DnsCore.hashDomain(domain))
            }
        }
        val arr = compactSortedHashes(temp)
        lists[listName] = arr
        counts[listName] = arr.size
        return arr.size
    }

    @Synchronized
    fun removeList(listName: String) {
        lists.remove(listName)
        counts.remove(listName)
    }

    @Synchronized
    fun copySnapshot(): BlocklistStore {
        val copy = BlocklistStore()
        copy.lists.putAll(lists)
        copy.counts.putAll(counts)
        return copy
    }

    /** Returns the name of the list blocking this domain (or parent domain), or null. */
    @Synchronized
    fun blockingList(domain: String): String? {
        if (lists.isEmpty()) return null
        var n = domain.trim().lowercase().trimEnd('.')
        if (n.isEmpty()) return null
        while (true) {
            val h = DnsCore.hashDomain(n)
            for ((name, hashes) in lists) {
                if (Arrays.binarySearch(hashes, h) >= 0) return name
            }
            val dot = n.indexOf('.')
            if (dot < 0) return null
            n = n.substring(dot + 1)
            if (n.isEmpty() || n.indexOf('.') < 0) return null
        }
    }

    @Synchronized
    fun totalDomains(): Int = counts.values.sum()

    @Synchronized
    fun listCounts(): Map<String, Int> = counts.toMap()

    companion object {
        internal fun parseDomainFromLine(raw: String): String? {
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) return null
            if (line.startsWith("0.0.0.0 ")) line = line.substring(8).trim()
            else if (line.startsWith("127.0.0.1 ")) line = line.substring(10).trim()
            if (line.startsWith("||") && line.endsWith("^")) {
                line = line.substring(2, line.length - 1)
            }
            val clean = line.lowercase().trimEnd('.')
            return if (clean.indexOf('.') > 0 && clean.none { it.isWhitespace() }) clean else null
        }

        private fun compactSortedHashes(values: List<Long>): LongArray {
            if (values.isEmpty()) return LongArray(0)
            val arr = LongArray(values.size) { values[it] }
            Arrays.sort(arr)
            var write = 0
            for (i in arr.indices) {
                if (i == 0 || arr[i] != arr[i - 1]) {
                    arr[write++] = arr[i]
                }
            }
            return if (write == arr.size) arr else arr.copyOf(write)
        }
    }
}

enum class DnsTransportMode(val key: String, val label: String) {
    DOH("doh", "DoH"),
    DOT("dot", "DoT"),
    UDP("udp", "UDP");

    companion object {
        fun fromKey(raw: String?): DnsTransportMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: DOH
    }
}

enum class DnsUpstreamProvider(
    val key: String,
    val label: String,
    val dohUrl: String,
    val dotHost: String,
    val dotIp: String,
    val udpFallbackIps: List<String>
) {
    CLOUDFLARE(
        key = "cloudflare",
        label = "Cloudflare",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        dotHost = "one.one.one.one",
        dotIp = "1.1.1.1",
        udpFallbackIps = listOf("1.1.1.1", "1.0.0.1")
    ),
    QUAD9(
        key = "quad9",
        label = "Quad9",
        dohUrl = "https://dns.quad9.net/dns-query",
        dotHost = "dns.quad9.net",
        dotIp = "9.9.9.9",
        udpFallbackIps = listOf("9.9.9.9", "149.112.112.112")
    ),
    ADGUARD(
        key = "adguard",
        label = "AdGuard",
        dohUrl = "https://dns.adguard-dns.com/dns-query",
        dotHost = "dns.adguard-dns.com",
        dotIp = "94.140.14.14",
        udpFallbackIps = listOf("94.140.14.14", "94.140.15.15")
    );

    companion object {
        fun fromKey(raw: String?): DnsUpstreamProvider =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: CLOUDFLARE
    }
}

