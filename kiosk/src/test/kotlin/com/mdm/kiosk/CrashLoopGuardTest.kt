package com.mdm.kiosk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLoopGuardTest {

    @Test
    fun `detects crash loop within rolling window and resets cleanly`() {
        val guard = CrashLoopGuard(maxCrashes = 3, windowMs = 10_000L)
        assertFalse(guard.recordCrashAndCheckLoop(1_000L))
        assertFalse(guard.recordCrashAndCheckLoop(3_000L))
        assertTrue(guard.recordCrashAndCheckLoop(5_000L))

        guard.reset()
        assertFalse(guard.recordCrashAndCheckLoop(20_000L))
        assertFalse(guard.recordCrashAndCheckLoop(25_000L))
        assertFalse(guard.recordCrashAndCheckLoop(32_000L))
    }
}
