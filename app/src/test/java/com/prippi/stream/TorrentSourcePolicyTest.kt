package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class TorrentSourcePolicyTest {
    @Test fun canonicalHashIgnoresTrackersAndDisplayNames() {
        val hex="magnet:?xt=urn:btih:"+"0".repeat(40)
        val b32="magnet:?dn=Other&xt=urn:btih:"+"A".repeat(32)+"&tr=https%3A%2F%2Ftracker.invalid"
        assertEquals(TorrentSourcePolicy.sourceId(hex),TorrentSourcePolicy.sourceId(b32))
        assertEquals(TorrentSourcePolicy.sourceId(hex),TorrentSourcePolicy.sourceId("$hex&prippi_s=2&prippi_e=3"))
        assertNull(TorrentSourcePolicy.sourceId("$hex&xt=urn:btih:"+"b".repeat(40)))
        assertNull(TorrentSourcePolicy.sourceId("magnet:?xt=urn:btih:invalid"))
    }
    @Test fun localFailuresBackOffWithBoundedClockSafeRetry() {
        assertEquals(900_000L,TorrentSourcePolicy.cooldownMs(1))
        assertEquals(1_800_000L,TorrentSourcePolicy.cooldownMs(2))
        assertEquals(21_600_000L,TorrentSourcePolicy.cooldownMs(99))
        assertTrue(TorrentSourcePolicy.suppressed(1000,900))
        assertFalse(TorrentSourcePolicy.suppressed(900,1000))
        assertFalse(TorrentSourcePolicy.suppressed(Long.MAX_VALUE,1000))
    }
}
