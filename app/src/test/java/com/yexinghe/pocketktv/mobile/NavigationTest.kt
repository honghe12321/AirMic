package com.yexinghe.pocketktv.mobile

import com.yexinghe.pocketktv.AudioRole.RECEIVER
import com.yexinghe.pocketktv.AudioRole.SENDER
import com.yexinghe.pocketktv.mobile.ui.displayedRole
import org.junit.Assert.*
import org.junit.Test

class NavigationTest {
    @Test fun firstLaunchAndExplicitSwitchShowPicker() {
        assertNull(displayedRole(null, null, choosing = false))
        assertNull(displayedRole(null, SENDER, choosing = true))
        assertEquals(SENDER, displayedRole(null, SENDER, choosing = false))
    }

    @Test fun notificationAndShutdownKeepTheActiveControls() {
        assertEquals(RECEIVER, displayedRole(RECEIVER, SENDER, choosing = false))
        assertEquals(SENDER, displayedRole(SENDER, RECEIVER, choosing = true))
        assertNull(displayedRole(null, RECEIVER, choosing = true))
    }

    @Test fun hostsAreUniqueAndLimitedToFourInMostRecentOrder() {
        val hosts = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b", "d"), hosts.withLatest("c"))
        assertEquals(listOf("e", "a", "b", "c"), hosts.withLatest("e"))
        assertEquals(hosts, hosts.withLatest(""))
    }
}
