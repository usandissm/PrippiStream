package com.prippi.stream

import android.media.MediaMetadataRetriever
import java.io.File
import kotlin.math.roundToLong

/** Called on IO only for visible, completed downloads. No network or player session. */
internal data class DownloadMediaInfo(val bytes: Long, val durationMs: Long) {
    companion object {
        private val recent = android.util.LruCache<String, DownloadMediaInfo>(256)

        fun read(entry: DownloadEntry): DownloadMediaInfo {
            val file = File(entry.mediaPath)
            val key = "${entry.key}:${entry.mediaPath}:${file.lastModified()}:${entry.totalBytes}"
            recent.get(key)?.let { return it }
            val bundle = file.name == "master.m3u8" && file.isFile
            val bytes = if (bundle) file.parentFile?.listFiles()?.filter { it.isFile }?.sumOf { it.length() }
                ?: entry.totalBytes else file.length().takeIf { it > 0 } ?: entry.totalBytes
            val duration = runCatching {
                when {
                    bundle -> File(file.parentFile, "v.m3u8").useLines { playlistDuration(it) }
                    !file.isFile -> 0L
                    else -> {
                        val reader = MediaMetadataRetriever()
                        try {
                            reader.setDataSource(file.absolutePath)
                            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        } finally { reader.release() }
                    }
                }
            }.getOrDefault(0L)
            val result = DownloadMediaInfo(bytes, duration.takeIf { it > 0 }
                ?: OfflinePlaybackPolicy.content(entry)?.runtimeMinutes?.times(60000L) ?: 0L)
            recent.put(key, result)
            return result
        }
    }
}

internal fun playlistDuration(lines: Sequence<String>): Long =
    (lines.filter { it.startsWith("#EXTINF:") }.sumOf {
        it.substringAfter(':').substringBefore(',').toDoubleOrNull()?.takeIf { n -> n.isFinite() && n > 0 } ?: 0.0
    } * 1000).roundToLong()
