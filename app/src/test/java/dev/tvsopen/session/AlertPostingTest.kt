package dev.tvsopen.session

import dev.tvsopen.session.ClusterAlert.Kind.CALL
import dev.tvsopen.session.ClusterAlert.Kind.MESSAGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertPostingTest {

    private val call = ClusterAlert(CALL, "Test Contact", "+910000000000", key = "dialer")
    private val otherCall = ClusterAlert(CALL, "Other Contact", "+910000000001", key = "dialer2")
    private val message = ClusterAlert(MESSAGE, "Chat", "WhatsApp", key = "wa")
    private val callerIdPopup = ClusterAlert(MESSAGE, "Test Contact", "Truecaller", key = "truecaller")

    @Test
    fun `a message posted during a call waits instead of replacing it`() {
        assertEquals(AlertTransition(call, message), postAlert(call, null, message))
        assertEquals(AlertTransition(call, callerIdPopup), postAlert(call, null, callerIdPopup))
    }

    @Test
    fun `clearing the call promotes the waiting message`() {
        assertEquals(AlertTransition(message, null), clearAlertTransition(call, message, "dialer"))
        assertEquals(AlertTransition(message, null), postAlert(call, message, null))
    }

    @Test
    fun `a newer message replaces the waiting one`() {
        assertEquals(AlertTransition(call, callerIdPopup), postAlert(call, message, callerIdPopup))
    }

    @Test
    fun `a new call supersedes a waiting message`() {
        assertEquals(AlertTransition(otherCall, null), postAlert(call, message, otherCall))
    }

    @Test
    fun `a call replaces a message and messages replace each other`() {
        assertEquals(AlertTransition(call, null), postAlert(message, null, call))
        assertEquals(AlertTransition(otherCall, null), postAlert(call, null, otherCall))
        assertEquals(AlertTransition(callerIdPopup, null), postAlert(message, null, callerIdPopup))
        assertEquals(AlertTransition(message, null), postAlert(null, null, message))
    }

    @Test
    fun `clearing the waiting message by its key drops only it`() {
        assertEquals(AlertTransition(call, null), clearAlertTransition(call, message, "wa"))
    }

    @Test
    fun `clearing an unrelated key changes nothing`() {
        assertEquals(AlertTransition(call, message), clearAlertTransition(call, message, "other"))
        assertEquals(AlertTransition(call, null), clearAlertTransition(call, null, "other"))
    }

    @Test
    fun `clearing with nothing waiting clears`() {
        assertEquals(AlertTransition(null, null), clearAlertTransition(call, null, "dialer"))
        assertEquals(AlertTransition(null, null), clearAlertTransition(message, null, "wa"))
    }

    @Test
    fun `missed call count increments and resets`() {
        Session.resetMissedCalls()
        Session.incrementMissedCalls()
        Session.incrementMissedCalls()
        assertEquals(2, Session.missedCallCount.value)
        Session.resetMissedCalls()
        assertEquals(0, Session.missedCallCount.value)
    }

    @Test
    fun `sameContent ignores only the key`() {
        // Telephony broadcast and dialer notification post the same caller
        // under different keys; the cluster frame must be sent once.
        assertTrue(call.sameContent(call.copy(key = "telephony:incoming-call")))
        assertFalse(call.sameContent(otherCall))
        assertFalse(call.sameContent(message))
        assertFalse(call.sameContent(null))
    }
}
