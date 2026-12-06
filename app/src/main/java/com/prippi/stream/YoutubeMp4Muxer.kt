package com.prippi.stream

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import java.nio.ByteBuffer

/** Repackages the original AVC and AAC samples without re-encoding. */
object YoutubeMp4Muxer {
    @JvmStatic
    fun validate(path: String) {
        val source = MediaExtractor()
        try {
            source.setDataSource(path)
            for (mime in listOf("video/avc", "audio/mp4a-latm")) {
                val track = findTrack(source, mime)
                source.selectTrack(track)
                source.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                check(source.sampleTime >= 0) { "Traccia MP4 vuota: $mime" }
                source.unselectTrack(track)
            }
        } finally {
            source.release()
        }
    }

    @JvmStatic
    fun mux(videoPath: String, audioPath: String, outputPath: String) {
        val video = MediaExtractor()
        val audio = MediaExtractor()
        try {
            video.setDataSource(videoPath)
            audio.setDataSource(audioPath)
            val videoTrack = findTrack(video, "video/avc")
            val audioTrack = findTrack(audio, "audio/mp4a-latm")
            val mux = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val v = mux.addTrack(video.getTrackFormat(videoTrack))
                val a = mux.addTrack(audio.getTrackFormat(audioTrack))
                video.selectTrack(videoTrack)
                audio.selectTrack(audioTrack)
                mux.start()
                val buffer = ByteBuffer.allocateDirect(16 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                while (video.sampleTime >= 0 || audio.sampleTime >= 0) {
                    val useVideo = audio.sampleTime < 0 ||
                        (video.sampleTime >= 0 && video.sampleTime <= audio.sampleTime)
                    val reader = if (useVideo) video else audio
                    buffer.clear()
                    val size = reader.readSampleData(buffer, 0)
                    check(size in 1..buffer.capacity()) { "Campione MP4 non valido" }
                    info.set(0, size, reader.sampleTime,
                        if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                            MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    mux.writeSampleData(if (useVideo) v else a, buffer, info)
                    reader.advance()
                }
                mux.stop()
            } finally {
                mux.release()
            }
        } finally {
            video.release()
            audio.release()
        }
    }

    private fun findTrack(source: MediaExtractor, mime: String): Int =
        (0 until source.trackCount).firstOrNull {
            source.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) == mime
        } ?: error("Traccia MP4 mancante: $mime")
}
