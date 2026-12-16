package com.prippi.stream

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Adds selectable timed text without moving or re-encoding existing media samples. */
internal object Mp4SubtitleTracks {
    data class Subtitle(val text: String, val language: String = "und", val forced: Boolean = false)
    data class Cue(val start: Long, val end: Long, val text: String)
    private val timing = Regex("""(?m)^\s*([0-9:. ,]+?)\s+-->\s+([0-9:.,]+)[^\r\n]*\r?\n""")

    fun cues(text: String): List<Cue> {
        fun ms(raw: String): Long {
            val parts = raw.trim().replace(',', '.').split(':')
            val seconds = parts.last().toBigDecimal()
            val prefix = parts.dropLast(1).fold(0L) { total, n -> total * 60 + n.toLong() }
            return prefix * 60_000 + seconds.movePointRight(3).toLong()
        }
        val normalized = text.replace("\r\n", "\n").removePrefix("\uFEFF")
        val result = normalized.split(Regex("\\n[ \\t]*\\n")).mapNotNull { block ->
            val row = timing.find(block) ?: return@mapNotNull null
            val start = ms(row.groupValues[1]); val end = ms(row.groupValues[2])
            val caption = block.substring(row.range.last + 1).trim().replace(Regex("<[^>]+>"), "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            if (end > start && caption.isNotEmpty()) Cue(start, end, caption) else null
        }.sortedBy(Cue::start)
        check(result.isNotEmpty()) { "Formato dei sottotitoli non supportato" }
        return result
    }

    private data class Box(val start: Long, val size: Long, val type: String, val header: Int)
    private fun bytes(build: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { out -> DataOutputStream(out).use(build) }.toByteArray()
    private fun box(type: String, data: ByteArray): ByteArray = bytes {
        writeInt(data.size + 8); writeBytes(type); write(data)
    }
    private fun atom(type: String, build: DataOutputStream.() -> Unit) = box(type, bytes(build))
    private fun DataOutputStream.matrix() {
        listOf(65536,0,0,0,65536,0,0,0,1073741824).forEach(::writeInt)
    }

    fun add(file: File, subtitles: List<Subtitle>) {
        if (subtitles.isEmpty()) return
        val captions = subtitles.map { it to cues(it.text) }
        RandomAccessFile(file, "rw").use { io ->
            val boxes = mutableListOf<Box>()
            while (io.filePointer < io.length()) {
                val start = io.filePointer
                val field = io.readInt().toLong() and 0xffffffffL
                val type = ByteArray(4).also(io::readFully).toString(Charsets.US_ASCII)
                // Zero-sized and fragmented movies cannot be extended safely by this writer.
                val size = if (field == 1L) io.readLong() else field
                val header = if (field == 1L) 16 else 8
                require(size >= header && size <= io.length() - start && type != "moof")
                boxes += Box(start, size, type, header)
                io.seek(start + size)
            }
            val moov = boxes.single { it.type == "moov" }
            require(moov.size <= 64 * 1024 * 1024)
            io.seek(moov.start + moov.header)
            val movie = ByteArray((moov.size - moov.header).toInt()).also(io::readFully)
            val buffer = ByteBuffer.wrap(movie)
            var movieScale = 0
            var nextIdOffset = -1
            var movieDurationMs = 0L
            while (buffer.remaining() >= 8) {
                val start = buffer.position()
                val size = buffer.int
                val type = String(ByteArray(4).also { buffer.get(it) }, Charsets.US_ASCII)
                require(size >= 8 && size <= movie.size - start)
                if (type == "mvhd") {
                    val version = buffer.get().toInt()
                    require(version in 0..1 && size >= if (version == 0) 108 else 120)
                    movieScale = buffer.getInt(start + if (version == 0) 20 else 28)
                    require(movieScale > 0)
                    val duration = if (version == 0) buffer.getInt(start + 24).toLong() and 0xffffffffL
                        else buffer.getLong(start + 32)
                    movieDurationMs = duration * 1000 / movieScale
                    nextIdOffset = start + size - 4
                }
                buffer.position(start + size)
            }
            require(nextIdOffset >= 0 && movieDurationMs > 0)
            var id = buffer.getInt(nextIdOffset)
            require(id in 1..Int.MAX_VALUE - captions.size)
            io.seek(io.length())
            val tracks = captions.map { (subtitle, entries) ->
                val events = entries.flatMap { listOf(it.start, it.end) }.plus(0).distinct().sorted()
                    .filter { it < movieDurationMs } + movieDurationMs
                val samples = events.zipWithNext().map { (start, end) ->
                    val active = entries.filter { it.start <= start && it.end > start }
                        .joinToString("\n") { it.text }.toByteArray(Charsets.UTF_8)
                    require(active.size <= 65535)
                    (end - start).toInt() to bytes { writeShort(active.size); write(active) }
                }
                require(samples.any { it.second.size > 2 })
                val size = samples.sumOf { it.second.size.toLong() }
                require(size <= Int.MAX_VALUE - 8)
                io.writeInt((size + 8).toInt()); io.writeBytes("mdat")
                val chunk = io.filePointer
                samples.forEach { io.write(it.second) }
                track(id++, movieScale, movieDurationMs, chunk, subtitle, samples)
            }
            buffer.putInt(nextIdOffset, id)
            io.write(box("moov", bytes { write(movie); tracks.forEach { write(it) } }))
            // Preserve all offsets in the original audio/video sample tables.
            io.seek(moov.start + 4)
            io.writeBytes("free")
        }
    }

    private fun track(id: Int, scale: Int, duration: Long, chunk: Long, subtitle: Subtitle,
                      samples: List<Pair<Int, ByteArray>>): ByteArray = atom("trak") {
        write(atom("tkhd") {
            // Optional on export, even for an Italian Forced rendition.
            // Keep the source label but never mark the track enabled by default.
            writeInt(2)
            writeLong(0); writeInt(id); writeInt(0); writeInt((duration * scale / 1000).toInt())
            writeLong(0); writeShort(0); writeShort(2); writeShort(0); writeShort(0); matrix(); writeLong(0)
        })
        write(atom("mdia") {
            write(atom("mdhd") {
                writeInt(0); writeLong(0); writeInt(1000); writeInt(duration.toInt())
                val lang = when (subtitle.language.lowercase()) {
                    "it" -> "ita"; "en" -> "eng"; "es" -> "spa"; "fr" -> "fra"; "de" -> "deu"
                    else -> subtitle.language.lowercase().takeIf { it.matches(Regex("[a-z]{3}")) } ?: "und"
                }
                writeShort(lang.fold(0) { result, c -> (result shl 5) or (c.code - 96) }); writeShort(0)
            })
            write(atom("hdlr") {
                writeLong(0); writeBytes("sbtl"); writeLong(0); writeInt(0)
                writeBytes(if (subtitle.forced) "Forced subtitles" else "Subtitles"); writeByte(0)
            })
            write(atom("minf") {
                write(atom("nmhd") { writeInt(0) })
                write(atom("dinf") {
                    write(atom("dref") { writeInt(0); writeInt(1); write(atom("url ") { writeInt(1) }) })
                })
                write(atom("stbl") {
                    write(atom("stsd") {
                        writeInt(0); writeInt(1)
                        write(atom("tx3g") {
                            write(ByteArray(6)); writeShort(1); writeInt(0)
                            writeByte(0); writeByte(0); writeInt(0); writeLong(0)
                            writeShort(0); writeShort(0); writeShort(1); writeByte(0); writeByte(18); writeInt(-1)
                            write(atom("ftab") { writeShort(1); writeShort(1); writeByte(5); writeBytes("Serif") })
                        })
                    })
                    write(atom("stts") {
                        writeInt(0); writeInt(samples.size)
                        samples.forEach { writeInt(1); writeInt(it.first) }
                    })
                    write(atom("stsc") { writeInt(0); writeInt(1); writeInt(1); writeInt(samples.size); writeInt(1) })
                    write(atom("stsz") {
                        writeInt(0); writeInt(0); writeInt(samples.size); samples.forEach { writeInt(it.second.size) }
                    })
                    write(atom("co64") { writeInt(0); writeInt(1); writeLong(chunk) })
                })
            })
        })
    }
}
