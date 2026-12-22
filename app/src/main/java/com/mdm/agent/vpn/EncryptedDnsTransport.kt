package com.mdm.agent.vpn

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class EncryptedDnsConfig(
    val mode: DnsTransportMode,
    val provider: DnsUpstreamProvider
)

/**
 * Protects underlying TCP/TLS sockets so DoH and DoT queries bypass the local VPN TUN.
 */
class ProtectingSocketFactory(
    private val protectSocket: (Socket) -> Boolean
) : SSLSocketFactory() {
    private val delegate: SSLSocketFactory = SSLContext.getDefault().getSocketFactory()

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(): Socket = Socket().also { protectSocket(it) }

    override fun createSocket(host: String, port: Int): Socket {
        val plain = createSocket()
        plain.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        return delegate.createSocket(plain, host, port, true)
    }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        createSocket(host, port)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket(host.hostAddress ?: "", port)

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        createSocket(address.hostAddress ?: "", port)

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
        delegate.createSocket(s, host, port, autoClose)

    companion object {
        const val CONNECT_TIMEOUT_MS = 4_000
    }
}

/**
 * Stateless DoH (RFC 8484) and DoT (RFC 7858) DNS forwarder using VPN-protected sockets.
 */
class EncryptedDnsClient(
    private val protectSocket: (Socket) -> Boolean
) {
    private val sslFactory: SSLSocketFactory by lazy { ProtectingSocketFactory(protectSocket) }

    fun queryDoh(dohUrl: String, query: ByteArray): ByteArray? {
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(dohUrl).openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = sslFactory
                connectTimeout = 4_000
                readTimeout = 4_000
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/dns-message")
                setRequestProperty("Accept", "application/dns-message")
                doOutput = true
            }
            conn.outputStream.use { it.write(query) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val bos = ByteArrayOutputStream()
                val buf = ByteArray(8_192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    bos.write(buf, 0, n)
                }
                bos.toByteArray().takeIf { it.size >= 12 }
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun queryDot(host: String, ip: String, query: ByteArray, port: Int = 853): ByteArray? {
        var plain: Socket? = null
        var tls: SSLSocket? = null
        return try {
            plain = Socket()
            if (!protectSocket(plain)) return null
            plain.soTimeout = 4_000
            plain.connect(InetSocketAddress(ip.ifBlank { host }, port), 4_000)

            val baseFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            tls = (baseFactory.createSocket(plain, host, port, true) as SSLSocket).apply {
                soTimeout = 4_000
                val params = sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                sslParameters = params
                startHandshake()
            }

            val out = DataOutputStream(tls.outputStream)
            out.writeShort(query.size)
            out.write(query)
            out.flush()

            val input = DataInputStream(tls.inputStream)
            val responseLen = input.readUnsignedShort()
            if (responseLen < 12 || responseLen > 65_535) return null
            val response = ByteArray(responseLen)
            input.readFully(response)
            response
        } catch (_: Exception) {
            null
        } finally {
            runCatching { tls?.close() }
            runCatching { plain?.close() }
        }
    }
}
