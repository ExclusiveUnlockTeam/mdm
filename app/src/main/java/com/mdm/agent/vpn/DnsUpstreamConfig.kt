package com.mdm.agent.vpn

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
