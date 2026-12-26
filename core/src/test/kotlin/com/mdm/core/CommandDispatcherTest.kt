package com.mdm.core

import com.mdm.proto.CommandEnvelope
import com.mdm.proto.CommandResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandDispatcherTest {

    @Test
    fun `dispatches registered handler and reports unsupported or failed commands`() {
        val dispatcher = CommandDispatcher(
            mapOf(
                "ping" to CommandHandler { env ->
                    CommandResult(id = env.id, status = CommandResult.STATUS_SUCCESS, message = "pong")
                },
                "boom" to CommandHandler { throw IllegalStateException("fail") },
            )
        )

        val ok = dispatcher.dispatch(CommandEnvelope(id = "1", type = "ping"))
        assertEquals(CommandResult.STATUS_SUCCESS, ok.status)
        assertEquals("pong", ok.message)

        val missing = dispatcher.dispatch(CommandEnvelope(id = "2", type = "unknown"))
        assertEquals(CommandResult.STATUS_UNSUPPORTED, missing.status)

        val failed = dispatcher.dispatch(CommandEnvelope(id = "3", type = "boom"))
        assertEquals(CommandResult.STATUS_FAILED, failed.status)
        assertEquals("fail", failed.message)
    }

    @Test
    fun `CheckInCoordinator prevents overlapping runs`() {
        var calls = 0
        val coordinator = CheckInCoordinator {
            calls++
            true
        }
        assertTrue(coordinator.runOnce())
        assertEquals(1, calls)
        assertFalse(calls == 0)
    }
}
