package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class TorrentAutoQualityTest {
    private val standard = PlaybackRequest("https://example.invalid/video","","hls","it","{}")
    private val fhd = standard.copy(manifest="torrent",maxVideoHeight=1080)
    private val uhd = fhd.copy(maxVideoHeight=2160)

    @Test fun threeSignificantStallsWithinNinetySecondsTrigger() {
        val p=TorrentAutoQuality()
        for(start in listOf(0L,20_000L)) {
            assertFalse(p.tick(start,true,true))
            assertFalse(p.tick(start+4_000,true,true))
            assertFalse(p.tick(start+5_000,false,true))
        }
        assertFalse(p.tick(40_000,true,true))
        assertTrue(p.tick(44_000,true,true))
    }

    @Test fun quickOldAndInactiveStallsDoNotCount() {
        val p=TorrentAutoQuality()
        for(start in listOf(0L,10_000L)) {
            p.tick(start,true,true); p.tick(start+4_000,true,true); p.tick(start+5_000,false,true)
        }
        assertFalse(p.tick(110_000,true,true))
        assertFalse(p.tick(113_000,false,true))
        assertFalse(p.tick(115_000,true,true))
        assertFalse(p.tick(120_000,true,false))
        assertFalse(p.tick(200_000,true,true))
        assertTrue(p.tick(220_000,true,true))
    }

    @Test fun aRebuiltPlayerKeepsOtherSourcesAtTheCurrentQuality() {
        val fourK = uhd.copy(url="fourK")
        val first = fhd.copy(url="first")
        val second = fhd.copy(url="second")
        val original = TorrentAutoQuality.retain(listOf(fourK, first, second, standard), emptyList())
        val afterRebuild = TorrentAutoQuality.retain(listOf(first, standard), original)
        assertEquals(listOf(second, standard),
            TorrentAutoQuality.fallback(1080, afterRebuild, listOf(standard), setOf("first")))
        assertEquals(listOf(standard),
            TorrentAutoQuality.fallback(1080, afterRebuild, listOf(standard), setOf("first", "second")))
    }

    @Test fun ladderNeverGoesBackUpAndCanSkipUnavailableFhd() {
        assertEquals(listOf(fhd,standard),TorrentAutoQuality.lower(2160,listOf(uhd,fhd,fhd),listOf(standard)))
        assertEquals(listOf(standard),TorrentAutoQuality.lower(1080,listOf(uhd,fhd),listOf(standard)))
        assertEquals(listOf(standard),TorrentAutoQuality.lower(2160,listOf(uhd),listOf(standard)))
        assertTrue(TorrentAutoQuality.lower(720,listOf(fhd),listOf(standard)).isEmpty())
        val change=QualitySwitchPolicy(listOf(uhd),0,listOf(fhd,standard),QualitySwitchPolicy.Snapshot(1000,0,true),descending=true)
        assertEquals(QualitySwitchPolicy.Failure.NEXT_TARGET,change.failure(0))
        assertEquals(QualitySwitchPolicy.Failure.EXHAUSTED,change.failure(1))
        assertFalse(change.restoring)
    }
}
