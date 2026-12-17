package com.yexinghe.pocketktv.mobile

import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.ui.sender.networkTarget
import com.yexinghe.pocketktv.mobile.ui.sender.validAddress
import com.yexinghe.pocketktv.mobile.ui.userMessage
import org.junit.Assert.*
import org.junit.Test

class PairingTest {
    private val one = "192.168.1.10"
    private val two = "192.168.1.20"

    @Test fun onlyOneDiscoveredAddressCanBePreselected() {
        assertEquals("", networkTarget(false, one, "", emptyList()))
        assertEquals(two, networkTarget(false, one, "", listOf(two)))
        assertEquals("", networkTarget(false, "", "", listOf(one, two)))
        assertEquals(one, networkTarget(false, "", one, listOf(one, two)))
    }

    @Test fun losingASelectedDeviceDoesNotRedirectAnEnteredCode() {
        assertEquals("", networkTarget(false, "", one, listOf(two)))
        assertEquals(two, networkTarget(true, two, one, listOf(one)))
    }

    @Test fun incompleteAddressesDoNotEnableTheMicrophone() {
        listOf("1.2.3.", "1.2.3", "-1.2.3.4", "256.1.1.1", "1.2.3.4.5", "host").forEach {
            assertFalse(validAddress(it))
        }
        assertTrue(validAddress(one))
    }

    @Test fun lowLevelErrorDetailsStayOffTheHomeScreen() {
        val error = SessionState(phase = Phase.ERROR, note = "SocketTimeoutException $one", role = AudioRole.SENDER)
        assertFalse(error.userMessage(false)!!.contains(one))
        assertNull(SessionState().userMessage(false))
    }
}
