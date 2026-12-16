package com.mdm.agent.vpn

import com.mdm.agent.admin.AntiResetPackagePolicy
import java.io.File
import java.util.zip.ZipFile

object MdmDnsThreatPolicy {

    private val PACKAGE_KEYWORDS = listOf(
        "itadmin",
        "it_admin",
        "it-admin",
        "mdm",
        "emm",
        "devicelock",
        "device_lock",
        "deviceadmin",
        "device_admin",
        "devicepolicy",
        "device_policy",
        "knoxguard",
        "kgclient",
        "knox",
        "klmsagent",
        "companyportal",
        "financelock",
        "finance_lock",
        "paytrigger",
        "payjoy",
        "nuovo",
        "trustonic",
        "intune",
        "airwatch",
        "awmdm",
        "mobileiron",
        "workspaceone",
        "jamf",
        "hexnode",
        "scalefusion",
        "suremdm",
        "42gears",
        "mobicontrol",
        "soti",
        "manageengine",
        "miradore",
        "tinymdm",
        "headwind",
        "esper",
        "flyve",
        "appconfig"
    )

    private val LABEL_KEYWORDS = listOf(
        "it admin",
        "it-admin",
        "it_admin",
        "mdm",
        "device policy",
        "device admin",
        "device lock",
        "knox guard",
        "knox",
        "company portal",
        "payjoy",
        "nuovopay",
        "nuovo",
        "trustonic",
        "intune",
        "airwatch",
        "mobileiron",
        "workspace one",
        "jamf",
        "hexnode",
        "scalefusion",
        "suremdm",
        "mobicontrol",
        "manageengine",
        "miradore",
        "tinymdm",
        "headwind",
        "esper"
    )

    val KNOWN_MDM_DOMAINS = setOf(
        "samsungknox.com",
        "knox.samsung.com",
        "klms.samsungknox.com",
        "eula.samsungknox.com",
        "attestation.samsungknox.com",
        "secb2b.com",
        "kgclient.secb2b.com",
        "manage.microsoft.com",
        "intune.microsoft.com",
        "enrollment.manage.microsoft.com",
        "enterpriseregistration.windows.net",
        "awmdm.com",
        "airwatchportals.com",
        "airwatch.com",
        "workspaceone.com",
        "vmwareidentity.com",
        "mobileiron.com",
        "mobileiron.net",
        "jamfcloud.com",
        "jamf.com",
        "hexnode.com",
        "hexnodemdms.com",
        "scalefusion.com",
        "mobilock.in",
        "42gears.com",
        "suremdm.io",
        "soti.net",
        "mobicontrol.net",
        "manageengine.com",
        "mdm.manageengine.com",
        "miradore.com",
        "esper.io",
        "esper.cloud",
        "tinymdm.net",
        "h-mdm.com",
        "headwind-mdm.com",
        "flyve.org",
        "payjoy.com",
        "nuovopay.com",
        "trustonic.com",
        "androidmanagement.googleapis.com",
        "afwprovisioning-pa.googleapis.com",
        "meraki.com",
        "meraki.cisco.com"
    )

    private val KNOWN_PACKAGE_DOMAINS: Map<String, List<String>> = mapOf(
        "kgclient" to listOf("kgclient.secb2b.com", "samsungknox.com", "secb2b.com"),
        "knox" to listOf("samsungknox.com", "knox.samsung.com", "klms.samsungknox.com", "secb2b.com"),
        "klms" to listOf("klms.samsungknox.com", "samsungknox.com", "eula.samsungknox.com"),
        "intune" to listOf("manage.microsoft.com", "intune.microsoft.com", "enrollment.manage.microsoft.com"),
        "companyportal" to listOf("manage.microsoft.com", "intune.microsoft.com", "enterpriseregistration.windows.net"),
        "airwatch" to listOf("awmdm.com", "airwatchportals.com", "workspaceone.com"),
        "workspaceone" to listOf("awmdm.com", "workspaceone.com", "vmwareidentity.com"),
        "mobileiron" to listOf("mobileiron.com", "mobileiron.net"),
        "hexnode" to listOf("hexnode.com", "hexnodemdms.com"),
        "scalefusion" to listOf("scalefusion.com", "mobilock.in"),
        "suremdm" to listOf("suremdm.io", "42gears.com"),
        "mobicontrol" to listOf("mobicontrol.net", "soti.net"),
        "soti" to listOf("mobicontrol.net", "soti.net"),
        "manageengine" to listOf("mdm.manageengine.com", "manageengine.com"),
        "miradore" to listOf("miradore.com"),
        "esper" to listOf("esper.io", "esper.cloud"),
        "tinymdm" to listOf("tinymdm.net"),
        "headwind" to listOf("h-mdm.com", "headwind-mdm.com"),
        "flyve" to listOf("flyve.org"),
        "payjoy" to listOf("payjoy.com"),
        "nuovo" to listOf("nuovopay.com"),
        "trustonic" to listOf("trustonic.com"),
        "jamf" to listOf("jamfcloud.com", "jamf.com"),
        "meraki" to listOf("meraki.com", "meraki.cisco.com")
    )

    private val DOMAIN_TOKENS = setOf(
        "mdm",
        "emm",
        "itadmin",
        "dpc",
        "devicelock",
        "deviceadmin",
        "devicepolicy",
        "knoxguard",
        "kgclient",
        "samsungknox",
        "payjoy",
        "nuovopay",
        "trustonic",
        "intune",
        "airwatch",
        "awmdm",
        "mobileiron",
        "workspaceone",
        "jamf",
        "hexnode",
        "scalefusion",
        "suremdm",
        "mobicontrol",
        "miradore",
        "tinymdm",
        "headwind",
        "flyve"
    )

    private val BENIGN_ROOT_DOMAINS = setOf(
        "schemas.android.com",
        "www.w3.org",
        "w3.org",
        "xml.org",
        "xmlpull.org",
        "apache.org",
        "eclipse.org",
        "gnu.org",
        "ietf.org",
        "iana.org",
        "unicode.org",
        "openssl.org",
        "androidx.dev",
        "kotlinlang.org",
        "jetbrains.com",
        "github.com",
        "githubusercontent.com",
        "gradle.org",
        "maven.org",
        "mvnrepository.com",
        "oracle.com",
        "java.com",
        "example.com",
        "example.org",
        "example.net",
        "localhost",
        "google.com",
        "googleapis.com",
        "gstatic.com",
        "googleusercontent.com",
        "googlesource.com",
        "gvt1.com",
        "gvt2.com",
        "android.com",
        "digicert.com",
        "letsencrypt.org",
        "verisign.com",
        "sectigo.com",
        "pki.goog",
        "apple.com",
        "wikipedia.org",
        "mozilla.org",
        "chromium.org",
        "firebaseio.com",
        "crashlytics.com"
    )

    private val REVERSE_DNS_PREFIXES = setOf(
        "com", "org", "net", "io", "co", "app", "dev", "android", "java", "javax", "kotlin", "androidx"
    )

    private val VALID_TLDS = setOf(
        "com", "net", "org", "io", "co", "xyz", "cloud", "app", "dev", "info", "biz",
        "edu", "gov", "me", "tv", "ai", "tech", "online", "site", "store", "pro",
        "us", "eu", "uk", "de", "fr", "es", "mx", "br", "ar", "cl", "pe", "ca", "au",
        "in", "jp", "kr", "cn", "ru", "nl", "ch", "se", "no", "it", "pt", "pl", "be",
        "cc", "ws", "to", "ly", "gg", "sh", "ms", "la"
    )

    private val URL_REGEX = Regex("""https?://([a-zA-Z0-9][a-zA-Z0-9.-]*\.[a-zA-Z]{2,})(?:[:/?#]|$)""")
    private val HOST_REGEX = Regex("""\b([a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+)\b""")

    fun isProtectedHost(host: String, protectedHosts: Set<String>): Boolean {
        val normalized = DomainMatcher.normalize(host) ?: return false
        return protectedHosts.any { p ->
            val clean = DomainMatcher.normalize(p) ?: return@any false
            normalized == clean || normalized.endsWith(".$clean")
        }
    }

    fun isMdmOrItAdminPackage(
        packageName: String,
        appLabel: String = "",
        hasDeviceAdminReceiver: Boolean = false,
        requestedPermissions: Set<String> = emptySet(),
        isSystemApp: Boolean = false,
        ownPackageName: String = "com.mdm.agent",
    ): Boolean {
        val pkg = packageName.trim()
        val pkgLower = pkg.lowercase()
        if (pkgLower.isEmpty() || pkgLower == ownPackageName.trim().lowercase()) return false
        if (AntiResetPackagePolicy.isProtectedCorePackage(pkgLower, ownPackageName)) return false

        val labelLower = appLabel.trim().lowercase()
        if (pkgLower in AntiResetPackagePolicy.KNOWN_RETAIL_DEMO_PACKAGES) return true
        if (PACKAGE_KEYWORDS.any { it in pkgLower }) return true
        if (labelLower.isNotEmpty() && LABEL_KEYWORDS.any { it in labelLower }) return true

        val hasResetPerm = AntiResetPackagePolicy.PERM_MASTER_CLEAR in requestedPermissions ||
            AntiResetPackagePolicy.PERM_FACTORY_RESET in requestedPermissions
        if (hasDeviceAdminReceiver && !isSystemApp) return true
        if (hasResetPerm && !isSystemApp) return true
        return false
    }

    fun isMdmOrItAdminDomain(domain: String, protectedHosts: Set<String> = emptySet()): Boolean {
        val host = DomainMatcher.normalize(domain) ?: return false
        if (isProtectedHost(host, protectedHosts)) return false
        if (KNOWN_MDM_DOMAINS.any { host == it || host.endsWith(".$it") }) return true
        if (BENIGN_ROOT_DOMAINS.any { host == it || host.endsWith(".$it") }) return false

        val labels = host.split('.', '-', '_')
        if (labels.any { it in DOMAIN_TOKENS }) return true
        if ("it-admin" in host || "it_admin" in host || "device-admin" in host || "device-lock" in host || "device-policy" in host) {
            return true
        }
        return false
    }

    fun knownDomainsForPackage(
        packageName: String,
        appLabel: String = "",
        protectedHosts: Set<String> = emptySet(),
    ): Set<String> {
        val combined = "${packageName.lowercase()} ${appLabel.lowercase()}"
        val out = LinkedHashSet<String>()
        KNOWN_PACKAGE_DOMAINS.forEach { (needle, domains) ->
            if (needle in combined) {
                domains.forEach { d ->
                    val normalized = DomainMatcher.normalize(d)
                    if (normalized != null && !isProtectedHost(normalized, protectedHosts)) {
                        out.add(normalized)
                    }
                }
            }
        }
        return out
    }

    fun extractDomainsFromBytes(
        bytes: ByteArray,
        protectedHosts: Set<String> = emptySet(),
    ): Set<String> {
        if (bytes.isEmpty()) return emptySet()
        val found = LinkedHashSet<String>()
        scanStringsInBytes(bytes) { text ->
            collectDomainsFromText(text, protectedHosts, found)
        }
        return found
    }

    fun scanApkDomains(
        apkPath: String?,
        protectedHosts: Set<String> = emptySet(),
        maxEntriesTotalBytes: Long = 14L * 1024L * 1024L,
    ): Set<String> {
        if (apkPath.isNullOrBlank()) return emptySet()
        val file = File(apkPath)
        if (!file.isFile || !file.canRead()) return emptySet()

        val found = LinkedHashSet<String>()
        var bytesScanned = 0L
        runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements() && bytesScanned < maxEntriesTotalBytes) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name.lowercase()
                    val isRelevant = name == "androidmanifest.xml" ||
                        name == "resources.arsc" ||
                        (name.startsWith("classes") && name.endsWith(".dex")) ||
                        (name.startsWith("assets/") && (name.endsWith(".json") || name.endsWith(".txt") || name.endsWith(".xml") || name.endsWith(".properties") || name.endsWith(".conf"))) ||
                        (name.startsWith("res/xml/") && name.endsWith(".xml")) ||
                        (name.startsWith("res/raw/"))
                    if (!isRelevant) continue
                    val entrySize = entry.size
                    if (entrySize > 6L * 1024L * 1024L) continue

                    zip.getInputStream(entry).use { input ->
                        val chunk = input.readBytesBounded(minOf(4L * 1024L * 1024L, maxEntriesTotalBytes - bytesScanned).toInt())
                        bytesScanned += chunk.size
                        scanStringsInBytes(chunk) { text ->
                            collectDomainsFromText(text, protectedHosts, found)
                        }
                    }
                }
            }
        }
        return found
    }

    private fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
        if (limit <= 0) return ByteArray(0)
        val buffer = ByteArray(minOf(limit, 8192))
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < limit) {
            val maxRead = minOf(buffer.size, limit - total)
            val n = read(buffer, 0, maxRead)
            if (n <= 0) break
            out.write(buffer, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private inline fun scanStringsInBytes(bytes: ByteArray, onString: (String) -> Unit) {
        val sb = StringBuilder(128)
        // Pass 1: UTF-8 / ASCII printable runs
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x21..0x7E) {
                sb.append(c.toChar())
            } else {
                if (sb.length >= 6) onString(sb.toString())
                sb.setLength(0)
            }
        }
        if (sb.length >= 6) onString(sb.toString())
        sb.setLength(0)

        // Pass 2: UTF-16LE printable runs (AndroidManifest.xml / resources.arsc string pools)
        var i = 0
        while (i + 1 < bytes.size) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt() and 0xFF
            if (hi == 0 && lo in 0x21..0x7E) {
                sb.append(lo.toChar())
                i += 2
            } else {
                if (sb.length >= 6) onString(sb.toString())
                sb.setLength(0)
                i += if (hi == 0) 2 else 1
            }
        }
        if (sb.length >= 6) onString(sb.toString())
    }

    private fun collectDomainsFromText(
        text: String,
        protectedHosts: Set<String>,
        out: MutableSet<String>,
    ) {
        if (out.size >= 40) return
        if (!text.contains('.')) return

        URL_REGEX.findAll(text).forEach { match ->
            val candidate = DomainMatcher.normalize(match.groupValues[1]) ?: return@forEach
            if (isValidCandidateDomain(candidate, fromUrl = true, protectedHosts = protectedHosts)) {
                out.add(candidate)
            }
        }

        if (text.length <= 260) {
            HOST_REGEX.findAll(text).forEach { match ->
                val candidate = DomainMatcher.normalize(match.groupValues[1]) ?: return@forEach
                if (isValidCandidateDomain(candidate, fromUrl = false, protectedHosts = protectedHosts)) {
                    out.add(candidate)
                }
            }
        }
    }

    private fun isValidCandidateDomain(
        host: String,
        fromUrl: Boolean,
        protectedHosts: Set<String>,
    ): Boolean {
        if (isProtectedHost(host, protectedHosts)) return false
        val parts = host.split('.')
        if (parts.size < 2) return false
        val tld = parts.last()
        if (tld !in VALID_TLDS) return false
        if (parts.all { it.all(Char::isDigit) }) return false
        if (BENIGN_ROOT_DOMAINS.any { host == it || host.endsWith(".$it") }) {
            return KNOWN_MDM_DOMAINS.any { host == it || host.endsWith(".$it") }
        }
        if (fromUrl) return true
        // For bare strings without https://, reject Java/Android reverse-DNS names unless it is a known MDM domain.
        if (parts.first() in REVERSE_DNS_PREFIXES && !isMdmOrItAdminDomain(host, protectedHosts)) {
            return false
        }
        return isMdmOrItAdminDomain(host, protectedHosts) ||
            parts.first() in setOf("api", "mdm", "dns", "enroll", "checkin", "manage", "admin", "auth", "sync", "cdn")
    }
}
