package com.prippi.stream

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/** Repackages the saved video and audio tracks without decoding or lowering their quality. */
internal object DownloadMp4Muxer {
    private data class Track(val reader: MediaExtractor, val output: Int, val firstUs: Long,
                             val aacFromTs: Boolean, var samples: Long = 0)

    internal fun adtsHeaderSize(bytes: ByteBuffer, size: Int): Int {
        if (size < 7 || bytes.get(0).toInt() and 0xff != 0xff || bytes.get(1).toInt() and 0xf6 != 0xf0) return 0
        val header = if (bytes.get(1).toInt() and 1 == 1) 7 else 9
        val length = ((bytes.get(3).toInt() and 3) shl 11) or
            ((bytes.get(4).toInt() and 255) shl 3) or ((bytes.get(5).toInt() and 255) shr 5)
        if (length !in header + 1..size) return 0
        check(length == size) { "Campione AAC composto da più frame" }
        return header
    }

    fun mux(inputs: List<Pair<File, String>>, output: File, preserveEmbeddedText: Boolean = false,
            progress: (Int) -> Unit = {}) {
        val readers = mutableListOf<MediaExtractor>()
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val tracks = inputs.map { (file, type) ->
                val metadata = MediaExtractor().also(readers::add)
                metadata.setDataSource(file.absolutePath)
                val indices = (0 until metadata.trackCount).filter { index ->
                    val mime = metadata.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty()
                    mime.startsWith(type)
                }
                check(type.isEmpty() || indices.isNotEmpty()) { "Traccia del download non leggibile" }
                indices.mapNotNull { index ->
                    val format = metadata.getTrackFormat(index)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) {
                        if (preserveEmbeddedText) check(!mime.startsWith("text/") &&
                            !mime.contains("subtitle") && !mime.contains("subrip") &&
                            !mime.contains("vobsub") && !mime.contains("pgs")) {
                            "Traccia sottotitoli incorporata incompatibile con MP4"
                        }
                        return@mapNotNull null
                    }
                    val reader = MediaExtractor().also(readers::add)
                    reader.setDataSource(file.absolutePath)
                    reader.selectTrack(index)
                    check(reader.sampleTime >= 0)
                    Track(reader, muxer.addTrack(format), reader.sampleTime,
                        file.extension.equals("ts", true) && mime == MediaFormat.MIMETYPE_AUDIO_AAC) to mime
                }
            }.flatten()
            check(tracks.any { it.second.startsWith("video/") } && tracks.any { it.second.startsWith("audio/") })
            muxer.start()
            val buffer = ByteBuffer.allocateDirect(32 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            val streams = tracks.map { it.first }
            val inputBytes = inputs.sumOf { it.first.length() }.coerceAtLeast(1L)
            var bytesWritten = 0L
            var lastPercent = -1
            while (true) {
                val track = streams.filter { it.reader.sampleTime >= 0 }
                    .minByOrNull { it.reader.sampleTime - it.firstUs } ?: break
                val reader = track.reader
                check(reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0)
                buffer.clear()
                val size = reader.readSampleData(buffer, 0)
                check(size in 1..buffer.capacity())
                val offset = if (track.aacFromTs) adtsHeaderSize(buffer, size) else 0
                info.set(offset, size - offset, (reader.sampleTime - track.firstUs).coerceAtLeast(0),
                    if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track.output, buffer, info)
                bytesWritten += size
                val percent = (100.0 * bytesWritten / inputBytes).toInt().coerceIn(0, 99)
                if (percent != lastPercent) {
                    lastPercent = percent
                    progress(percent)
                }
                track.samples++
                reader.advance()
            }
            check(streams.all { it.samples > 0 })
            muxer.stop()
            progress(100)
        } finally {
            try { muxer.release() } finally { readers.forEach { it.release() } }
        }
    }

    fun validate(output: File, expectedSubtitles: Int) {
        val reader = MediaExtractor()
        try {
            reader.setDataSource(output.absolutePath)
            val formats = (0 until reader.trackCount).map { reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }
            check(formats.count { it.startsWith("text/") || it.contains("ttml") || it.contains("timed-text") } >= expectedSubtitles)
            check(formats.any { it.startsWith("video/") })
            formats.forEachIndexed { index, mime ->
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) return@forEachIndexed
                reader.selectTrack(index)
                reader.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val first = reader.sampleTime
                check(first >= 0)
                if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                    val buffer = ByteBuffer.allocate(64 * 1024)
                    repeat(12) {
                        buffer.clear()
                        val size = reader.readSampleData(buffer, 0)
                        if (size > 0) check(adtsHeaderSize(buffer, size) == 0) { "AAC non valido per MP4" }
                        reader.advance()
                    }
                } else {
                    repeat(3) { reader.advance() }
                    check(reader.sampleTime > first)
                }
                reader.unselectTrack(index)
            }
        } finally { reader.release() }
    }
}
