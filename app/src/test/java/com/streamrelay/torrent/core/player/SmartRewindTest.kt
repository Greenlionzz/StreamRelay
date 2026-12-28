package com.streamrelay.torrent.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartRewindTest {

    @Test
    fun `calculates escalating auto rewind durations from pause length`() {
        assertEquals(0L, SmartRewind.calculateRewindMs(0L))
        assertEquals(0L, SmartRewind.calculateRewindMs(60_000L))
        assertEquals(5_000L, SmartRewind.calculateRewindMs(3L * 60_000L))
        assertEquals(10_000L, SmartRewind.calculateRewindMs(15L * 60_000L))
        assertEquals(15_000L, SmartRewind.calculateRewindMs(45L * 60_000L))
        assertEquals(30_000L, SmartRewind.calculateRewindMs(65L * 60_000L))
    }

    @Test
    fun `applyRewind clamps cleanly at zero`() {
        assertEquals(0L, SmartRewind.applyRewind(0L, 90L * 60_000L))
        assertEquals(0L, SmartRewind.applyRewind(10_000L, 90L * 60_000L))
        assertEquals(90_000L, SmartRewind.applyRewind(120_000L, 90L * 60_000L))
    }
}
