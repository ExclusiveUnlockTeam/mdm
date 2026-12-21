package com.mdm.agent.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppListCacheAndRestoreTest {

    private fun rule(
        pkg: String,
        blockWifi: Boolean = false,
        blockMobile: Boolean = false,
        action: BlacklistAction = BlacklistAction.NONE
    ) = ManagedAppRule(
        packageName = pkg,
        label = pkg,
        isSystemApp = false,
        blockWifi = blockWifi,
        blockMobile = blockMobile,
        blacklistAction = action,
    )

    @Test
    fun applyRemove_removesTargetOrReturnsSameReference() {
        val original = listOf(rule("com.a"), rule("com.b"))

        val unchanged = AppListCache.applyRemove(original, "com.missing")
        assertSame(original, unchanged)

        val removed = AppListCache.applyRemove(original, "com.a")
        assertEquals(listOf("com.b"), removed.map { it.packageName })
    }

    @Test
    fun applyUpdate_updatesMatchingRuleOrReturnsSameReference() {
        val original = listOf(
            rule("com.a", blockWifi = false, action = BlacklistAction.NONE),
            rule("com.b", blockWifi = false, action = BlacklistAction.NONE),
        )

        val missing = AppListCache.applyUpdate(original, "com.missing") { it.copy(blockWifi = true) }
        assertSame(original, missing)

        val noop = AppListCache.applyUpdate(original, "com.a") { it }
        assertSame(original, noop)

        val updated = AppListCache.applyUpdate(original, "com.b") {
            it.copy(blockWifi = true, blockMobile = true, blacklistAction = BlacklistAction.HIDE)
        }
        assertFalse(updated.first().blockWifi)
        assertTrue(updated.last().blockWifi)
        assertTrue(updated.last().blockMobile)
        assertEquals(BlacklistAction.HIDE, updated.last().blacklistAction)
    }

    @Test
    fun evaluateRestoreOutcome_reportsRealOsFailures() {
        val ok = LocalPolicyController.evaluateRestoreOutcome("com.a", unhideOk = true, unsuspendOk = true)
        assertTrue(ok.first)

        val failUnhide = LocalPolicyController.evaluateRestoreOutcome("com.a", unhideOk = false, unsuspendOk = true)
        assertFalse(failUnhide.first)
        assertTrue(failUnhide.second.contains("mostrar"))

        val failUnsuspend = LocalPolicyController.evaluateRestoreOutcome("com.a", unhideOk = true, unsuspendOk = false)
        assertFalse(failUnsuspend.first)
        assertTrue(failUnsuspend.second.contains("suspensión"))

        val failBoth = LocalPolicyController.evaluateRestoreOutcome("com.a", unhideOk = false, unsuspendOk = false)
        assertFalse(failBoth.first)
        assertTrue(failBoth.second.contains("mostrar ni reactivar"))
    }
}
