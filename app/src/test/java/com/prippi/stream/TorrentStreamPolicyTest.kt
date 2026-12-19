package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class TorrentStreamPolicyTest {
    @Test fun rangesIncludeBothPartialPieces() {
        assertEquals(0..1,TorrentStreamPolicy.pieces(900,200,1024))
        assertEquals(1..1,TorrentStreamPolicy.pieces(1024,1024,1024))
        assertEquals(4..4,TorrentStreamPolicy.pieces(4096,1,1024))
    }
    @Test fun selectedFileOffsetsAreIncluded() {
        assertEquals(4..5,TorrentStreamPolicy.pieces(4500,1000,1024))
    }
    @Test fun rollingCacheForLargeFilesOnSmallDevices() {
        val mib = 1024*1024
        val w = TorrentStreamPolicy.Windows(3L*mib+1,20L*1024*mib,mib,3500L*mib)
        assertTrue(w.budget in 256L*mib..1024L*mib)
        assertTrue(2L*w.slotPieces*mib <= w.budget)
        var first = w.video.first
        while (first <= w.video.last) {
            val slot = w.window(first)
            assertEquals(first,slot.first)
            assertTrue(slot.last<=w.video.last && slot.count()<=w.slotPieces)
            assertTrue(w.ahead(slot.last,slot.last).last==slot.last)
            first = slot.last+1
        }
        assertEquals(3,w.window(3).first)
        assertEquals(20483,w.video.last)
        assertEquals(1024L*mib,TorrentStreamPolicy.Windows(0,100000000000L,mib,8000L*mib).budget)
    }
    @Test(expected=IllegalArgumentException::class) fun preservesFreeSpaceReserve() {
        TorrentStreamPolicy.Windows(0,1000,1024,TorrentStreamPolicy.MIN_STREAM_RESERVE_BYTES+999)
    }
    @Test fun smallStickCanStreamWithLessThanHalfAGigabyte() {
        val mib = 1024L * 1024
        val w = TorrentStreamPolicy.Windows(0,20L*1024*mib,(4*mib).toInt(),400*mib,5000*mib)
        assertTrue(w.reserve >= 128*mib)
        assertTrue(w.budget < 256*mib)
        assertTrue(w.slotPieces >= 2)
        assertTrue(w.reserve + TorrentStreamPolicy.STREAM_OVERHEAD_BYTES + 2L*w.slotPieces*w.pieceLength <= 400*mib)
        val smaller = w.window(10, w.reserve + TorrentStreamPolicy.STREAM_OVERHEAD_BYTES + 8*mib)
        assertEquals(10..11, smaller)
    }
    @Test fun cannotConsumeRemainingSystemReserveDuringPlayback() {
        val mib = 1024L * 1024
        val w = TorrentStreamPolicy.Windows(0,1024*mib,(8*mib).toInt(),400*mib,5000*mib)
        assertTrue(runCatching { w.window(0,w.reserve + TorrentStreamPolicy.STREAM_OVERHEAD_BYTES + mib) }.isFailure)
    }
    @Test fun excludesSamplesAndNonVideoFiles() {
        assertTrue(TorrentStreamPolicy.isVideo("Season/movie.mkv"))
        assertFalse(TorrentStreamPolicy.isVideo("Season/sample.mp4"))
        assertFalse(TorrentStreamPolicy.isVideo("movie.srt"))
    }
    @Test fun exactEpisodeSelectionNeverUsesSeasonFolderAsEpisodeIdentity() {
        assertTrue(TorrentStreamPolicy.episodeMatches("pack/Title.S02E04.1080p.mkv",2,4))
        assertTrue(TorrentStreamPolicy.episodeMatches("Title.2x04.mkv",2,4))
        assertFalse(TorrentStreamPolicy.episodeMatches("Title.S02E040.mkv",2,4))
        assertFalse(TorrentStreamPolicy.episodeMatches("Season.S02E04/Title.S02E01.mkv",2,4))
    }
    @Test fun magnetControlsDoNotRequireHierarchicalAndroidUri() {
        val uri="magnet:?xt=urn:btih:abc&tr=https%3A%2F%2Ftracker.invalid%2F%3Fprippi_e%3D99&prippi_s=2&prippi_e=4"
        assertEquals(listOf("4"),TorrentStreamPolicy.queryValues(uri,"prippi_e"))
        assertEquals(listOf("2"),TorrentStreamPolicy.queryValues(uri,"prippi_s"))
    }
    @Test fun joinedEpisodesNeverPretendToBeAnExactEpisode() {
        for(name in listOf("Title.S02E01E02.mkv","Title.S02E01-03.mkv","Title.S02E01.S03E01.mkv"))
            assertFalse(TorrentStreamPolicy.episodeMatches(name,2,1))
        assertFalse(TorrentStreamPolicy.isVideo("Title.trailer.mp4"))
    }
}
