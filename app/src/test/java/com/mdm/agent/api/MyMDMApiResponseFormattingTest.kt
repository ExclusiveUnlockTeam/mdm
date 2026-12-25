package com.mdm.agent.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class MyMDMApiResponseFormattingTest {

    @Test
    fun formatServerResponseMessage_extractsJsonMessageCleanly() {
        val raw = """{"message":"Token de enrolamiento inválido o expirado."}"""
        val clean = MyMDMApi.formatServerResponseMessage(422, raw)
        assertEquals("Token de enrolamiento inválido o expirado.", clean)
        assertFalse(clean.contains("{"))
        assertFalse(clean.contains("}"))
    }

    @Test
    fun formatServerResponseMessage_extractsValidationErrorsOverGenericMessage() {
        val raw = """
            {
              "message": "The given data was invalid.",
              "errors": {
                "enrollment_token": ["El código de 6 dígitos ya expiró."]
              }
            }
        """.trimIndent()
        val clean = MyMDMApi.formatServerResponseMessage(422, raw)
        assertEquals("El código de 6 dígitos ya expiró.", clean)
    }

    @Test
    fun formatServerResponseMessage_handlesNestedErrorObjectAndHtml() {
        val nested = """{"error":{"message":"Dispositivo bloqueado por consola"}}"""
        assertEquals("Dispositivo bloqueado por consola", MyMDMApi.formatServerResponseMessage(403, nested))

        val html = "<!DOCTYPE html><html><body><h1>404 Not Found</h1></body></html>"
        assertEquals(
            "Recurso o token no encontrado en el servidor (HTTP 404).",
            MyMDMApi.formatServerResponseMessage(404, html)
        )
    }

    @Test
    fun cleanExceptionMessage_cleansLegacyHttpPrefixAndNetworkExceptions() {
        val legacy = IllegalStateException("""MDM-EU HTTP 422: {"error":"Token no encontrado"}""")
        assertEquals("Token no encontrado", MyMDMApi.cleanExceptionMessage(legacy))

        val offline = UnknownHostException("exclusiveunlock.xyz")
        assertEquals(
            "No se pudo encontrar el servidor. Verifica tu conexión a internet.",
            MyMDMApi.cleanExceptionMessage(offline)
        )
    }

    @Test
    fun formatServerResponseMessage_stripsUtf8BomFromJsonErrors() {
        val withBom = "\uFEFF{\"message\":\"Something went wrong\"}"
        assertEquals(
            "Something went wrong (HTTP 500)",
            MyMDMApi.formatServerResponseMessage(500, withBom)
        )
    }

    @Test
    fun isRetryableServerStatus_coversCloudflare52xRateLimitsAndOrigin5xx() {
        assertTrue(MyMDMApi.isRetryableServerStatus(408))
        assertTrue(MyMDMApi.isRetryableServerStatus(429))
        assertTrue(MyMDMApi.isRetryableServerStatus(500))
        assertTrue(MyMDMApi.isRetryableServerStatus(520))
        assertTrue(MyMDMApi.isRetryableServerStatus(522))
        assertTrue(MyMDMApi.isRetryableServerStatus(524))
        assertFalse(MyMDMApi.isRetryableServerStatus(400))
        assertFalse(MyMDMApi.isRetryableServerStatus(401))
    }

    @Test
    fun parseRetryAfterMs_and_retryDelayMs_stayWithinSafeBounds() {
        assertEquals(null, MyMDMApi.parseRetryAfterMs(null))
        assertEquals(null, MyMDMApi.parseRetryAfterMs("invalid"))
        assertEquals(500L, MyMDMApi.parseRetryAfterMs("0"))
        assertEquals(3000L, MyMDMApi.parseRetryAfterMs("3"))
        assertEquals(10_000L, MyMDMApi.parseRetryAfterMs("120"))

        val delay = MyMDMApi.retryDelayMs(attempt = 1)
        assertTrue(delay in 450L..650L)
        assertEquals(2500L, MyMDMApi.retryDelayMs(attempt = 2, retryAfterMs = 2500L))
    }

    @Test
    fun cleanExceptionMessage_formatsSocketExceptionCleanly() {
        val msg = MyMDMApi.cleanExceptionMessage(java.net.SocketException("Connection reset"))
        assertEquals("Se interrumpió la conexión con el servidor.", msg)
    }

    @Test
    fun cleanExceptionMessage_redactsServerDetails() {
        val raw = IllegalStateException("Fallo en https://exclusiveunlock.xyz/api/v1/device/enroll al procesar")
        val cleaned = MyMDMApi.cleanExceptionMessage(raw)
        assertFalse(cleaned.contains("exclusiveunlock.xyz", ignoreCase = true))
        assertFalse(cleaned.contains("/api/v1/", ignoreCase = true))
        assertFalse(cleaned.contains("https://", ignoreCase = true))

        val rawNoV1 = IllegalStateException("Error en /api/device/enroll al procesar")
        val cleanedNoV1 = MyMDMApi.cleanExceptionMessage(rawNoV1)
        assertFalse(cleanedNoV1.contains("/api/device/", ignoreCase = true))

        val plain = MyMDMApi.formatServerResponseMessage(502, "Upstream error from https://exclusiveunlock.xyz")
        assertFalse(plain.contains("exclusiveunlock.xyz", ignoreCase = true))
        assertFalse(plain.contains("https://", ignoreCase = true))
    }
}
