package com.prippi.stream

import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class Mp4SubtitleTracksTest {
    @Test fun parsesVttAndSrtTiming() {
        val vtt = "WEBVTT\n\n00:01.250 --> 00:04.500 align:start\nCiao &amp; a presto.\n"
        val srt = "1\r\n00:00:01,250 --> 00:00:04,500\r\nCiao &amp; a presto.\r\n"
        val expected = listOf(Mp4SubtitleTracks.Cue(1250, 4500, "Ciao & a presto."))
        assertEquals(expected, Mp4SubtitleTracks.cues(vtt))
        assertEquals(expected, Mp4SubtitleTracks.cues(srt))
    }

    @Test fun addsTimedTextAndDoesNotMoveOriginalSamples() {
        val file = File.createTempFile("subs", ".mp4")
        try {
            val mvhd = ByteBuffer.allocate(108).putInt(108).put("mvhd".toByteArray())
                .putInt(20, 1000).putInt(24, 5000).putInt(104, 3).array()
            val source = ByteBuffer.allocate(128)
                .putInt(12).put("mdat".toByteArray()).putInt(123456)
                .putInt(116).put("moov".toByteArray()).put(mvhd).array()
            file.writeBytes(source)
            Mp4SubtitleTracks.add(file, listOf(Mp4SubtitleTracks.Subtitle(
                "WEBVTT\n\n00:01.000 --> 00:02.000\nCiao!\n", "it", true)))
            val output = file.readBytes()
            assertArrayEquals(source.copyOfRange(0, 12), output.copyOfRange(0, 12))
            assertEquals("free", String(output, 16, 4))
            assertTrue(output.toString(Charsets.ISO_8859_1).contains("tx3g"))
            assertTrue(output.toString(Charsets.ISO_8859_1).contains("Ciao!"))
            assertTrue(output.toString(Charsets.ISO_8859_1).contains("co64"))
            val tkhd = output.toString(Charsets.ISO_8859_1).indexOf("tkhd")
            val header = ByteBuffer.wrap(output)
            assertEquals(2, header.getInt(tkhd + 4))
            assertEquals(2, header.getShort(tkhd + 38).toInt())
        } finally { file.delete() }
    }
}
