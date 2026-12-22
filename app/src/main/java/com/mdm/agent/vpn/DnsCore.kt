package com.mdm.agent.vpn

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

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
