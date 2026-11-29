package dev.tvsopen.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionContinuationTest {
    @Test
    fun `runs the requested action after the required permissions are granted`() {
        var calls = 0
        val handled = PermissionContinuation.consume(true) { calls++ }
        assertTrue(handled)
        assertEquals(1, calls)
    }

    @Test
    fun `does not run denied action but consumes its pending continuation`() {
        var calls = 0
        val handled = PermissionContinuation.consume(false) { calls++ }
        assertTrue(handled)
        assertEquals(0, calls)
    }

    @Test
    fun `leaves requests without a continuation to their first-run flow`() {
        assertFalse(PermissionContinuation.consume(true, null))
    }
}
