package com.mdm.agent.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun isRetryableServerStatus_coversCloudflare52xAndOrigin5xx() {
        assertEquals(true, MyMDMApi.isRetryableServerStatus(500))
        assertEquals(true, MyMDMApi.isRetryableServerStatus(520))
        assertEquals(true, MyMDMApi.isRetryableServerStatus(522))
        assertEquals(true, MyMDMApi.isRetryableServerStatus(524))
        assertEquals(false, MyMDMApi.isRetryableServerStatus(400))
    }
}
