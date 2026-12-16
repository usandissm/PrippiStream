package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class DownloadExportTest {
    @Test fun stripsTransportHeaderFromAacWithoutChangingPayload() {
        val sample = byteArrayOf(0xff.toByte(), 0xf1.toByte(), 0x4c, 0x80.toByte(), 0x01,
            0xbf.toByte(), 0xfc.toByte(), 0x21, 0x10, 0x04, 0x60, 0x8c.toByte(), 0)
        val buffer = java.nio.ByteBuffer.wrap(sample)
        assertEquals(7, DownloadMp4Muxer.adtsHeaderSize(buffer, sample.size))
        val raw = sample.copyOfRange(7, sample.size)
        assertEquals(0, DownloadMp4Muxer.adtsHeaderSize(java.nio.ByteBuffer.wrap(raw), raw.size))
    }
    @Test fun findsVideoAndAudioTracksForOneFile() {
        val source = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"a0.m3u8\"\n" +
            "#EXT-X-MEDIA:TYPE=SUBTITLES,URI=\"s0.m3u8\"\nv.m3u8"
        assertEquals(listOf("v.m3u8" to "video/", "a0.m3u8" to "audio/"), DownloadExport.bundleMediaTracks(source))
        assertEquals(listOf(Triple("s0.m3u8", "und", false)), DownloadExport.bundleSubtitleTracks(source))
        assertEquals(listOf("v.m3u8" to ""), DownloadExport.bundleMediaTracks("#EXTM3U\nv.m3u8"))
        assertEquals("v", DownloadExport.bundleTrackResource("#EXTM3U\n#EXT-X-BYTERANGE:123@0\nv\nv", "video/"))
        assertEquals("a0", DownloadExport.bundleTrackResource("#EXTM3U\na0", "audio/"))
    }

    @Test fun rejectsExternalAndEncryptedPlaylists() {
        for (line in listOf("../v", "https://example.invalid/a.m3u8",
            "#EXT-X-KEY:METHOD=AES-128,URI=\"v\"")) {
            assertTrue(runCatching { DownloadExport.bundleTrackResource("#EXTM3U\n$line", "video/") }.isFailure)
        }
    }

    @Test fun removesPathCharactersFromExportTitle() {
        assertEquals("Film  S01E01", DownloadExport.safeName("../Film: S01E01"))
        assertEquals("PrippiStream", DownloadExport.safeName("../"))
    }
}
