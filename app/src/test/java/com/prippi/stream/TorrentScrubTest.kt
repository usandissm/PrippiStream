package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class TorrentScrubTest {
    @Test fun heldKeyDoesNotSeekAndUsesCursorInsteadOfPlayingPosition() {
        val s = TorrentScrub()
        repeat(30) {
            s.move(1, 1000L + it, 10000L, 600000L)
            assertNull(s.take())
        }
        assertTrue(s.release(1))
        assertEquals(301000L, s.take())
        assertNull(s.take())
    }

    @Test fun rapidDirectionChangeIgnoresEarlierRelease() {
        val s = TorrentScrub()
        s.move(1, 5000, 10000, 20000)
        s.release(1)
        s.move(2, 5500, -10000, 20000)
        assertFalse(s.release(1))
        assertNull(s.take())
        assertTrue(s.release(2))
        assertEquals(5000L, s.take())
    }

    @Test fun boundariesAndSourceChange() {
        val s = TorrentScrub()
        assertEquals(0L, s.move(1, 5000, -10000, 7000))
        assertEquals(7000L, s.move(2, 5000, 10000, 7000))
        s.release(2)
        s.cancel()
        assertNull(s.take())
        assertFalse(s.release(2))
    }
}
