package com.mdm.agent.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultBlocklistPolicyTest {

    @Test
    fun parseText_ignoresCommentsBlankLinesAndInvalidPackages() {
        val text = """
            # header comment
            
            com.example.badapp
            not_a_package
            rm -rf / # injection attempt
            com.example.otherapp # inline comment
        """.trimIndent()

        val entries = DefaultBlocklistPolicy.parseText(text)
        assertEquals(listOf("com.example.badapp", "com.example.otherapp"), entries.map { it.packageName })
        assertTrue(entries.all { it.explicitDomains.isEmpty() })
    }

    @Test
    fun parseText_mergesDuplicatesAndNormalizesExplicitDomains() {
        val text = """
            com.example.browser|EXAMPLE.COM, api.example.com.
            com.example.browser|https://cdn.example.com/path, invalid
        """.trimIndent()

        val entries = DefaultBlocklistPolicy.parseText(text)
        assertEquals(1, entries.size)
        val entry = entries.first()
        assertEquals("com.example.browser", entry.packageName)
        assertEquals(
            setOf("example.com", "api.example.com", "cdn.example.com"),
            entry.explicitDomains
        )
    }

    @Test
    fun parseText_commentedTemplateYieldsEmptyList() {
        val text = """
            # default.txt
            # com.ejemplo.app
            # com.ejemplo.navegador|ejemplo.com,api.ejemplo.com
        """.trimIndent()

        assertTrue(DefaultBlocklistPolicy.parseText(text).isEmpty())
    }
}
