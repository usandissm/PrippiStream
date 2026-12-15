package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class PlaybackCompatibilityTest {
    @Test fun incompleteMetadataStillPlays() {
        val types = setOf("video/avc", "video/hevc")
        assertFalse(PlaybackCompatibility.missingDecoder("hevc",false,types,false))
        assertFalse(PlaybackCompatibility.missingDecoder("hevc",true,types,null))
        assertFalse(PlaybackCompatibility.missingDecoder("unknown",false,types,false))
        assertFalse(PlaybackCompatibility.missingDecoder("av1",false,null,null))
        assertFalse(PlaybackCompatibility.missingDecoder("hevc",true,types,true))
        assertTrue(PlaybackCompatibility.missingDecoder("hevc",true,types,false))
        assertTrue(PlaybackCompatibility.missingDecoder("av1",false,types,null))
    }

    @Test fun confirmedFailureOnlyAffectsOneEpisodeOfOneRelease() {
        val uri = "magnet:?xt=urn:btih:"+"a".repeat(40)+"&prippi_s=1&prippi_e=1"
        val first = PlaybackRequest(uri,"","torrent","it","{}")
        PlaybackCompatibility.remember(uri)
        assertTrue(PlaybackCompatibility.incompatible(first))
        assertFalse(PlaybackCompatibility.incompatible(first.copy(url=uri.dropLast(1)+"2")))
        assertFalse(PlaybackCompatibility.incompatible(first.copy(url=uri.replace("aaaa","bbbb"))))
        assertFalse(PlaybackCompatibility.incompatible(first.copy(manifest="hls")))
    }
}
