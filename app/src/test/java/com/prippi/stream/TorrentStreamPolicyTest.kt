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
    @Test(expected=IllegalArgumentException::class) fun rejectsOversizedCache() {
        TorrentStreamPolicy.checkCapacity(TorrentStreamPolicy.MAX_FILE_BYTES+1,Long.MAX_VALUE)
    }
    @Test(expected=IllegalArgumentException::class) fun preservesFreeSpaceReserve() {
        TorrentStreamPolicy.checkCapacity(1000,TorrentStreamPolicy.FREE_RESERVE_BYTES+999)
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
