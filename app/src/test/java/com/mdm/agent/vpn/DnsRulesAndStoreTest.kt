package com.mdm.agent.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsRulesAndStoreTest {

    @Test
    fun hashDomainIsDeterministicAndNonZero() {
        val h1 = DnsCore.hashDomain("example.com")
        val h2 = DnsCore.hashDomain("example.com")
        val h3 = DnsCore.hashDomain("other.com")
        assertEquals(h1, h2)
        assertNotEquals(0L, h1)
        assertNotEquals(h1, h3)
    }

    @Test
    fun buildQueryQueryNameQuestionEndAndNxdomain() {
        val query = DnsCore.buildQuery("ads.example.com", qtype = 1, id = 0x1234)
        assertEquals("ads.example.com", DnsCore.queryName(query, query.size))
        assertEquals(query.size, DnsCore.questionEnd(query, query.size))

        val nx = DnsCore.buildNxdomain(query, query.size)
        assertNotNull(nx)
        assertEquals(0x12, nx!![0].toInt() and 0xFF)
        assertEquals(0x34, nx[1].toInt() and 0xFF)
        assertEquals(0x81, nx[2].toInt() and 0xFF)
        assertEquals(0x83, nx[3].toInt() and 0xFF) // RCODE=3 (NXDOMAIN)
        assertEquals("ads.example.com", DnsCore.queryName(nx, nx.size))
    }

    @Test
    fun minTtlParsesAnswerRecordsAndHandlesMalformed() {
        val query = DnsCore.buildQuery("example.com", qtype = 1, id = 7)
        val out = ByteArrayOutputStream()
        out.write(query)
        val packet = out.toByteArray()
        packet[2] = 0x81.toByte()
        packet[3] = 0x80.toByte()
        packet[6] = 0x00 // ANCOUNT = 2
        packet[7] = 0x02

        val full = ByteArrayOutputStream()
        full.write(packet)
        // Answer 1: pointer to offset 12, A record, TTL=300, RDLEN=4
        full.write(byteArrayOf(0xC0.toByte(), 0x0C, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x01, 0x2C, 0x00, 0x04, 1, 2, 3, 4))
        // Answer 2: pointer to offset 12, A record, TTL=120, RDLEN=4
        full.write(byteArrayOf(0xC0.toByte(), 0x0C, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x78, 0x00, 0x04, 5, 6, 7, 8))

        val resp = full.toByteArray()
        assertEquals(120, DnsCore.minTtl(resp, resp.size))
        assertEquals(-1, DnsCore.minTtl(ByteArray(4), 4))
    }

    @Test
    fun sha256HexMatchesKnownVector() {
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            DnsCore.sha256Hex("hello".toByteArray(Charsets.UTF_8))
        )
    }

    @Test
    fun customRulesHandlesExactWildcardAllowOverrideAndComments() {
        val rules = CustomRules.parseText(
            """
            # comment line
            ads.example.com
            *.tracker.net
            !safe.ads.example.com
            !*.ok.tracker.net
            """.trimIndent()
        )
        assertEquals(4, rules.size())
        assertEquals(CustomRules.Verdict.BLOCK, rules.verdict("ads.example.com"))
        assertEquals(CustomRules.Verdict.BLOCK, rules.verdict("sub.ads.example.com"))
        assertEquals(CustomRules.Verdict.ALLOW, rules.verdict("safe.ads.example.com"))

        // Wildcard matches strict subdomains only, not bare suffix
        assertEquals(CustomRules.Verdict.BLOCK, rules.verdict("a.tracker.net"))
        assertEquals(CustomRules.Verdict.NONE, rules.verdict("tracker.net"))
        assertEquals(CustomRules.Verdict.ALLOW, rules.verdict("ping.ok.tracker.net"))
    }

    @Test
    fun blocklistStoreParsesFormatsDedupesAndMatchesParents() {
        assertEquals("ads.com", BlocklistStore.parseDomainFromLine("0.0.0.0 ads.com"))
        assertEquals("track.org", BlocklistStore.parseDomainFromLine("127.0.0.1 track.org"))
        assertEquals("banner.io", BlocklistStore.parseDomainFromLine("||banner.io^"))
        assertNull(BlocklistStore.parseDomainFromLine("# comment.com"))
        assertNull(BlocklistStore.parseDomainFromLine("!allow.com"))

        val store = BlocklistStore()
        val count = store.loadDomains(
            "standard",
            listOf("0.0.0.0 ads.com", "ADS.COM", "||banner.io^", "# ignore.net", "!whitelist.com")
        )
        assertEquals(2, count)
        assertEquals(2, store.totalDomains())
        assertEquals("standard", store.blockingList("sub.ads.com"))
        assertEquals("standard", store.blockingList("banner.io"))
        assertNull(store.blockingList("clean.example"))
    }

    @Test
    fun parseExpectedHashValidatesExactFileAndHexLength() {
        val validHash = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        val manifest = """
            $validHash  blocklist.txt
            deadbeef  blocklist-full.txt
        """.trimIndent()
        assertEquals(validHash, DnsListUpdater.parseExpectedHash(manifest, "blocklist.txt"))
        assertNull(DnsListUpdater.parseExpectedHash(manifest, "blocklist-full.txt"))
        assertNull(DnsListUpdater.parseExpectedHash(manifest, "missing.txt"))
    }

    @Test
    fun dnsTransportAndProviderDefaultsResolveSafely() {
        assertEquals(DnsTransportMode.DOH, DnsTransportMode.fromKey("unknown"))
        assertEquals(DnsTransportMode.DOT, DnsTransportMode.fromKey("dot"))
        assertEquals(DnsTransportMode.UDP, DnsTransportMode.fromKey("UDP"))

        assertEquals(DnsUpstreamProvider.CLOUDFLARE, DnsUpstreamProvider.fromKey(null))
        assertEquals(DnsUpstreamProvider.QUAD9, DnsUpstreamProvider.fromKey("quad9"))
        assertEquals(DnsUpstreamProvider.ADGUARD, DnsUpstreamProvider.fromKey("ADGUARD"))
        assertTrue(DnsUpstreamProvider.ADGUARD.udpFallbackIps.isNotEmpty())
    }
}
