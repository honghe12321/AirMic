package com.yexinghe.pocketktv

import org.junit.Assert.*
import org.junit.Test

class RoleTest {
    @Test fun outputDependsOnRoleForBothTransports() {
        for (bluetooth in listOf(false, true)) {
            assertFalse(Config(AudioRole.SENDER, bluetooth = bluetooth).isReceiver)
            assertTrue(Config(AudioRole.RECEIVER, bluetooth = bluetooth).isReceiver)
        }
    }

    @Test fun sessionKeepsItsRoleUntilResourcesAreReleased() {
        for (role in AudioRole.entries) {
            for (phase in Phase.entries) {
                val session = SessionState(phase=phase, role=role)
                val expected = if (phase == Phase.IDLE || phase == Phase.ERROR) null else role
                assertEquals(expected, session.activeRole)
            }
        }
    }

    @Test fun switchingDoesNotExposeOldSessionErrorsOrPairingInfo() {
        val failed = SessionState(Phase.ERROR, note="配对失败", role=AudioRole.SENDER)
        assertSame(failed, failed.forRole(AudioRole.SENDER))
        assertEquals(SessionState(), failed.forRole(AudioRole.RECEIVER))
        val receiver = SessionState(Phase.LISTENING, pin="123456", role=AudioRole.RECEIVER)
        assertEquals(SessionState(), receiver.forRole(AudioRole.SENDER))
    }
}
