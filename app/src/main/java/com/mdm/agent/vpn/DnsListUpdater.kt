package com.mdm.agent.vpn

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class DnsListSpec(
    val key: String,
    val label: String,
    val repoFile: String,
    val defaultEnabled: Boolean = false
)

data class DnsListDownloadResult(
    val key: String,
    val ok: Boolean,
    val bytes: Long = 0L,
    val sha256Verified: Boolean = false,
    val message: String
)

/**
 * Downloads remote DNS blocklists from GitHub with optional SHA256SUMS.txt
 * integrity verification and atomic replacement under filesDir/lists/.
 */
object DnsListUpdater {
    const val BASE_URL = "https://raw.githubusercontent.com/jawaadalah/dnshaven/main/lists/"

    val CATALOG: List<DnsListSpec> = listOf(
        DnsListSpec("standard", "Estándar", "blocklist.txt", defaultEnabled = false),
        DnsListSpec("full", "Completa", "blocklist-full.txt", defaultEnabled = false),
        DnsListSpec("mdm", "MDM / LeakShield", "blocklist-leakshield-id.txt", defaultEnabled = false),
        DnsListSpec("it", "IT / CloakShield", "blocklist-cloakshield.txt", defaultEnabled = false),
        DnsListSpec("old", "PixelShield", "blocklist-pixelshield.txt", defaultEnabled = false),
    )

    fun specFor(key: String): DnsListSpec? = CATALOG.firstOrNull { it.key == key }

    fun listsDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, "lists")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun listFile(context: Context, key: String): File = File(listsDir(context), "$key.txt")

    fun downloadedSizeKb(context: Context, key: String): Long {
        val file = listFile(context, key)
        return if (file.isFile) (file.length() / 1024L).coerceAtLeast(1L) else 0L
    }

    fun isDownloaded(context: Context, key: String): Boolean = listFile(context, key).isFile

    fun deleteList(context: Context, key: String): Boolean = listFile(context, key).let {
        !it.exists() || it.delete()
    }

    fun download(
        context: Context,
        key: String,
        onProgress: ((bytes: Long) -> Unit)? = null
    ): DnsListDownloadResult {
        val spec = specFor(key)
            ?: return DnsListDownloadResult(key, false, message = "Lista desconocida: $key")
        val tmp = File(listsDir(context), "${spec.key}.tmp")
        var conn: HttpURLConnection? = null
        return try {
            val expectedHash = fetchExpectedHash(spec.repoFile)
            conn = (URL(BASE_URL + spec.repoFile).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 120_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "text/plain")
                setRequestProperty("User-Agent", "MDM-Agent/${com.mdm.agent.BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            var total = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        total += n
                        onProgress?.invoke(total)
                    }
                }
            }
            val verified: Boolean
            val note: String
            if (!expectedHash.isNullOrBlank()) {
                val actual = DnsCore.sha256File(tmp)
                if (!actual.equals(expectedHash, ignoreCase = true)) {
                    tmp.delete()
                    return DnsListDownloadResult(
                        key = spec.key,
                        ok = false,
                        bytes = total,
                        sha256Verified = false,
                        message = "Hash SHA-256 no coincide; archivo rechazado por seguridad."
                    )
                }
                verified = true
                note = "✓ verificado SHA-256"
            } else {
                verified = false
                note = "sin manifiesto SHA-256"
            }
            val dest = listFile(context, spec.key)
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                throw IllegalStateException("No se pudo guardar ${spec.key}.txt")
            }
            DnsListDownloadResult(
                key = spec.key,
                ok = true,
                bytes = total,
                sha256Verified = verified,
                message = "${spec.label}: ${(total / 1024L).coerceAtLeast(1L)} KB ($note)"
            )
        } catch (e: Exception) {
            tmp.delete()
            DnsListDownloadResult(
                key = spec.key,
                ok = false,
                message = e.message ?: "Error al descargar ${spec.label}"
            )
        } finally {
            conn?.disconnect()
        }
    }

    internal fun parseExpectedHash(manifest: String, repoFile: String): String? {
        for (line in manifest.lineSequence()) {
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2 && parts[1].trim() == repoFile) {
                val hash = parts[0].trim().lowercase()
                if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }) {
                    return hash
                }
            }
        }
        return null
    }

    private fun fetchExpectedHash(repoFile: String): String? {
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(BASE_URL + "SHA256SUMS.txt").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            if (conn!!.responseCode !in 200..299) return@runCatching null
            val bos = ByteArrayOutputStream()
            conn!!.inputStream.use { input ->
                val buf = ByteArray(8_192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    bos.write(buf, 0, n)
                }
            }
            parseExpectedHash(bos.toString("UTF-8"), repoFile)
        }.getOrNull().also {
            conn?.disconnect()
        }
    }
}
