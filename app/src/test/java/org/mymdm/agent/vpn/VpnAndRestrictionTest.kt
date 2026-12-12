package com.mdm.agent.vpn

import android.os.UserManager
import com.mdm.agent.admin.Restriction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnAndRestrictionTest {

    @Test
    fun domainMatcher_blocksParentSubdomainsAndRespectsAllowlist() {
        val matcher = DomainMatcher()
        matcher.load(
            blocked = listOf("doubleclick.net", "||ads.example.com^"),
            allowed = listOf("safe.ads.example.com")
        )

        assertTrue(matcher.isBlocked("doubleclick.net"))
        assertTrue(matcher.isBlocked("ad.doubleclick.net"))
        assertTrue(matcher.isBlocked("TRACK.ADS.EXAMPLE.COM"))
        assertFalse(matcher.isBlocked("safe.ads.example.com"))
        assertFalse(matcher.isBlocked("sub.safe.ads.example.com"))
        assertFalse(matcher.isBlocked("wikipedia.org"))
    }

    @Test
    fun dnsAndIpPacket_roundTripProducesZeroIpAnswerForBlockedQuery() {
        val dnsQuery = byteArrayOf(
            0x12, 0x34, // ID
            0x01, 0x00, // standard query RD=1
            0x00, 0x01, // QDCOUNT=1
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            // question: ads.test
            3, 'a'.code.toByte(), 'd'.code.toByte(), 's'.code.toByte(),
            4, 't'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 't'.code.toByte(),
            0,
            0x00, 0x01, // QTYPE = A
            0x00, 0x01  // QCLASS = IN
        )

        val packet = IpPacket.buildUdp(
            sourceIp = byteArrayOf(10, 111, 222.toByte(), 1),
            destIp = byteArrayOf(10, 111, 222.toByte(), 2),
            sourcePort = 54321,
            destPort = 53,
            payload = dnsQuery
        )

        val parsedIp = IpPacket.parse(packet, packet.size)
        assertNotNull(parsedIp)
        assertEquals(53, parsedIp!!.destPort)

        val payload = packet.copyOfRange(parsedIp.payloadOffset, parsedIp.payloadOffset + parsedIp.payloadLength)
        val parsedDns = DnsPacket.parseQuery(payload, payload.size)
        assertNotNull(parsedDns)
        assertEquals("ads.test", parsedDns!!.name)
        assertEquals(DnsPacket.TYPE_A, parsedDns.qtype)

        val blockedResp = DnsPacket.buildBlockResponse(parsedDns)
        assertEquals(1, DnsPacket.u16(blockedResp, 6))
        // Last 4 bytes of A record response are 0.0.0.0
        assertTrue(blockedResp.takeLast(4).all { it.toInt() == 0 })
    }

    @Test
    fun restrictionEnum_includesRequestedSystemKeys() {
        val keys = Restriction.entries.map { it.key }.toSet()
        assertTrue(UserManager.DISALLOW_FACTORY_RESET in keys)
        assertTrue(UserManager.DISALLOW_INSTALL_APPS in keys)
        assertTrue(UserManager.DISALLOW_UNINSTALL_APPS in keys)
        assertTrue(UserManager.DISALLOW_SAFE_BOOT in keys)
        assertTrue(UserManager.DISALLOW_DEBUGGING_FEATURES in keys)
        assertTrue(UserManager.DISALLOW_MODIFY_ACCOUNTS in keys)
        assertTrue(UserManager.DISALLOW_CONFIG_VPN in keys)
        assertTrue(UserManager.DISALLOW_CONFIG_WIFI in keys)
    }

    @Test
    fun remoteDnsJson_parsesCategorizedAndArrayFormatsAndIgnoresMetadata() {
        val raw = """
            {
              "version": 1,
              "url": "https://exclusiveunlock.xyz/storage/dns.json",
              "categories": {
                "mdm": ["mdm.example.com", "https://enroll.vendor.net/checkin"],
                "knox": ["*.knox.example.org"],
                "it_admin": ["0.0.0.0 telemetry.itadmin.io"]
              },
              "trackers": ["metrics.tracker.com"],
              "allow": ["safe.knox.example.org"]
            }
        """.trimIndent()

        val rules = RemoteDnsJson.parse(raw)
        assertTrue("mdm.example.com" in rules.blocked)
        assertTrue("enroll.vendor.net" in rules.blocked)
        assertTrue("knox.example.org" in rules.blocked)
        assertTrue("telemetry.itadmin.io" in rules.blocked)
        assertTrue("metrics.tracker.com" in rules.blocked)
        assertFalse("exclusiveunlock.xyz" in rules.blocked)
        assertEquals(setOf("safe.knox.example.org"), rules.allowed)
    }

    @Test
    fun remoteDnsJson_buildJsonRoundTripsCleanly() {
        val json = RemoteDnsJson.buildJson(
            blocked = listOf("tracker.example.com", "telemetry.example.org"),
            allowed = listOf("ok.example.com"),
            categories = mapOf("trackers" to listOf("tracker.example.com"))
        )
        val reparsed = RemoteDnsJson.parse(json)
        assertTrue("tracker.example.com" in reparsed.blocked)
        assertTrue("telemetry.example.org" in reparsed.blocked)
        assertTrue("ok.example.com" in reparsed.allowed)
        assertFalse("exclusiveunlock.xyz" in reparsed.blocked)
    }

    @Test
    fun remoteDnsJson_parsesOptionalPackageAndNetworkBlockLists() {
        val raw = """
            {
              "blacklist": ["tracker.example.net"],
              "packages": ["com.example.trackerapp"],
              "wifi_blocked": ["com.example.nowifi"],
              "mobile_blocked": ["com.example.nodata"]
            }
        """.trimIndent()

        val rules = RemoteDnsJson.parse(raw)
        assertEquals(setOf("tracker.example.net"), rules.blocked)
        assertEquals(setOf("com.example.trackerapp"), rules.blockedPackages)
        assertEquals(setOf("com.example.nowifi"), rules.wifiBlockedPackages)
        assertEquals(setOf("com.example.nodata"), rules.mobileBlockedPackages)
    }
}
