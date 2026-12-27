package com.mdm.agent.vpn

import android.os.UserManager
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PolicyManager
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

    @Test
    fun mdmDnsThreatPolicy_identifiesMdmAndItAdminPackagesWithoutFlaggingCoreOrSelf() {
        assertFalse(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.vendor.itadmin.dpc",
                appLabel = "IT Admin Agent",
                hasDeviceAdminReceiver = true,
            )
        )
        assertTrue(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.samsung.android.kgclient",
                appLabel = "Knox Guard",
                isSystemApp = true,
            )
        )
        assertTrue(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.samsung.klmsagent",
                appLabel = "Knox License Agent",
                isSystemApp = true,
            )
        )
        assertFalse(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.paytrigger.financelock",
                appLabel = "Finance Lock",
                hasDeviceAdminReceiver = true,
            )
        )
        assertTrue(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.custom.app",
                appLabel = "My MDM Client",
                hasDeviceAdminReceiver = false,
            )
        )
        assertFalse(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.mdm.agent",
                appLabel = "MDM-EU",
                hasDeviceAdminReceiver = true,
            )
        )
        assertFalse(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.android.settings",
                appLabel = "Settings",
                hasDeviceAdminReceiver = true,
                isSystemApp = true,
            )
        )
        assertFalse(
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = "com.whatsapp",
                appLabel = "WhatsApp",
                hasDeviceAdminReceiver = false,
            )
        )
    }

    @Test
    fun mdmDnsThreatPolicy_detectsMdmDomainsAndProtectsOwnServer() {
        val protectedHosts = setOf("exclusiveunlock.xyz", "panel.miempresa.com")

        assertTrue(MdmDnsThreatPolicy.isMdmOrItAdminDomain("kgclient.secb2b.com", protectedHosts))
        assertTrue(MdmDnsThreatPolicy.isMdmOrItAdminDomain("eu-klms.samsungknox.com", protectedHosts))
        assertTrue(MdmDnsThreatPolicy.isMdmOrItAdminDomain("api.itadmin-control.io", protectedHosts))
        assertTrue(MdmDnsThreatPolicy.isMdmOrItAdminDomain("enroll.mdm.vendor.net", protectedHosts))
        assertTrue(MdmDnsThreatPolicy.isMdmOrItAdminDomain("manage.microsoft.com", protectedHosts))

        assertFalse(MdmDnsThreatPolicy.isMdmOrItAdminDomain("exclusiveunlock.xyz", protectedHosts))
        assertFalse(MdmDnsThreatPolicy.isMdmOrItAdminDomain("api.exclusiveunlock.xyz", protectedHosts))
        assertFalse(MdmDnsThreatPolicy.isMdmOrItAdminDomain("panel.miempresa.com", protectedHosts))
        assertFalse(MdmDnsThreatPolicy.isMdmOrItAdminDomain("wikipedia.org", protectedHosts))
    }

    @Test
    fun mdmDnsThreatPolicy_extractsUtf8AndUtf16DomainsFromApkBytes() {
        val protectedHosts = setOf("exclusiveunlock.xyz")
        val utf8Payload = (
            "https://checkin.vendor-mdm.com/v1/poll " +
                "https://exclusiveunlock.xyz/api/heartbeat " +
                "http://schemas.android.com/apk/res/android " +
                "com.vendor.itadmin.MainActivity " +
                "api.itadmin.net"
            ).toByteArray(Charsets.UTF_8)

        val utf16Sample = "https://enroll.hexnode.com/device"
        val utf16Payload = ByteArray(utf16Sample.length * 2)
        utf16Sample.forEachIndexed { idx, ch ->
            utf16Payload[idx * 2] = ch.code.toByte()
            utf16Payload[idx * 2 + 1] = 0
        }

        val combined = utf8Payload + byteArrayOf(0, 0, 0, 0) + utf16Payload
        val extracted = MdmDnsThreatPolicy.extractDomainsFromBytes(combined, protectedHosts)

        assertTrue("checkin.vendor-mdm.com" in extracted)
        assertTrue("api.itadmin.net" in extracted)
        assertTrue("enroll.hexnode.com" in extracted)
        assertFalse("exclusiveunlock.xyz" in extracted)
        assertFalse("schemas.android.com" in extracted)
    }

    @Test
    fun mdmDnsLogStore_jsonRoundTripPreservesEntries() {
        val sample = listOf(
            MdmDnsLogEntry(
                id = "com.vendor.itadmin:INSTALL_ATTEMPT:1700000000000",
                timestampMs = 1700000000000L,
                packageName = "com.vendor.itadmin",
                appLabel = "Vendor IT Admin",
                source = MdmDnsEventSource.INSTALL_ATTEMPT,
                domains = listOf("api.itadmin.net", "checkin.vendor-mdm.com"),
                packageBlocked = true,
                dnsBlocked = true,
            )
        )
        val encoded = MdmDnsLogStore.encodeJson(sample)
        val decoded = MdmDnsLogStore.decodeJson(encoded)
        assertEquals(sample, decoded)
    }

    @Test
    fun resolveRestrictionEnabled_andShouldEnforceKioskRestriction_respectExplicitDisableOverrides() {
        assertFalse(
            LocalPolicyController.resolveRestrictionEnabled(
                key = UserManager.DISALLOW_FACTORY_RESET,
                savedEnabled = false,
                override = false,
                antiResetActive = true,
                updateInProgress = false,
            )
        )
        assertFalse(
            PolicyManager.shouldEnforceKioskRestriction(
                key = UserManager.DISALLOW_CONFIG_WIFI,
                override = false,
                savedEnabled = false,
                allowAppUpdates = true,
                updateInProgress = false,
            )
        )
    }

    @Test
    fun externalVpnAndUpdatePolicies_resolveRestrictionsAndAvoidCorePackages() {
        assertFalse(
            LocalPolicyController.resolveRestrictionEnabled(
                key = UserManager.DISALLOW_CONFIG_VPN,
                savedEnabled = true,
                override = null,
                antiResetActive = true,
                updateInProgress = false,
                allowExternalVpn = true,
            )
        )
        assertTrue(
            LocalPolicyController.resolveRestrictionEnabled(
                key = UserManager.DISALLOW_CONFIG_VPN,
                savedEnabled = false,
                override = true,
                antiResetActive = false,
                updateInProgress = false,
                allowExternalVpn = true,
            )
        )
        assertTrue(
            LocalPolicyController.resolveRestrictionEnabled(
                key = UserManager.DISALLOW_INSTALL_APPS,
                savedEnabled = false,
                override = null,
                antiResetActive = false,
                updateInProgress = false,
                allowAppUpdates = false,
            )
        )
        assertFalse(
            LocalPolicyController.resolveRestrictionEnabled(
                key = UserManager.DISALLOW_INSTALL_APPS,
                savedEnabled = false,
                override = null,
                antiResetActive = false,
                updateInProgress = true,
                allowAppUpdates = false,
            )
        )
        assertFalse("com.google.android.gms" in LocalPolicyController.OTA_UPDATER_PACKAGES)
        assertFalse("com.mdm.agent" in LocalPolicyController.OTA_UPDATER_PACKAGES)
        assertTrue("com.wssyncmldm" in LocalPolicyController.OTA_UPDATER_PACKAGES)
        assertTrue("com.android.updater" in LocalPolicyController.OTA_UPDATER_PACKAGES)
    }
}
