package com.prippi.stream

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.locks.ReentrantLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal object DownloadExport {
    private const val TREE = "tree"
    private const val PROCESSED = "processed"
    private const val FAILURE = "failure"
    private const val QUEUE = "manual_queue"
    private const val EXPORTED = "exported"
    private val transfer = ReentrantLock()
    data class Progress(val title: String, val phase: String, val percentage: Int, val remainingSeconds: Long?)
    private val currentProgress = MutableStateFlow<Progress?>(null)
    val progress = currentProgress.asStateFlow()
    private val pendingCopies = MutableStateFlow<Set<String>>(emptySet())
    val pendingKeys = pendingCopies.asStateFlow()
    private val lastResult = MutableStateFlow<String?>(null)
    val result = lastResult.asStateFlow()
    private val savedCopies = MutableStateFlow<Set<String>>(emptySet())
    val exportedKeys = savedCopies.asStateFlow()
    private fun prefs(context: Context) = context.getSharedPreferences("download_export", Context.MODE_PRIVATE)
    fun destination(context: Context): Uri? = prefs(context).getString(TREE, null)?.let(Uri::parse)
    fun lastFailure(context: Context): String? = prefs(context).getString(FAILURE, null)

    @Synchronized fun restoreExported(context: Context) {
        savedCopies.value = prefs(context).getStringSet(EXPORTED, emptySet()).orEmpty().toSet()
    }

    @Synchronized private fun markExported(context: Context, key: String, exported: Boolean) {
        val store = prefs(context)
        val old = store.getStringSet(EXPORTED, emptySet()).orEmpty()
        val next = if (exported) old + key else old - key
        store.edit().putStringSet(EXPORTED, next).apply()
        savedCopies.value = next
    }

    fun forgetExported(context: Context, key: String) = markExported(context, key, exported = false)

    private data class CopyJob(val key: String, val title: String, val tree: String)
    private fun queue(context: Context): List<CopyJob> {
        val saved = JSONArray(prefs(context).getString(QUEUE, "[]") ?: "[]")
        return (0 until saved.length()).map { i ->
            saved.getJSONObject(i).let { CopyJob(it.getString("key"), it.getString("title"), it.getString("tree")) }
        }
    }

    private fun writeQueue(context: Context, jobs: List<CopyJob>) {
        val data = JSONArray()
        jobs.forEach { job ->
            data.put(JSONObject().put("key", job.key).put("title", job.title).put("tree", job.tree))
        }
        check(prefs(context).edit().putString(QUEUE, data.toString()).commit())
        pendingCopies.value = jobs.mapTo(hashSetOf()) { it.key }
    }

    @Synchronized fun enqueue(context: Context, tree: Uri, entry: DownloadEntry) {
        require(entry.isComplete && DocumentsContract.isTreeUri(tree))
        val jobs = queue(context)
        if (jobs.any { it.key == entry.key && it.tree == tree.toString() }) return
        lastResult.value = null
        writeQueue(context, jobs + CopyJob(entry.key, entry.displayTitle, tree.toString()))
    }

    fun processManual(context: Context, entries: List<DownloadEntry>, report: (Progress) -> Unit): Boolean {
        val job = synchronized(this) {
            val jobs = queue(context)
            pendingCopies.value = jobs.mapTo(hashSetOf()) { it.key }
            jobs.firstOrNull()
        } ?: return false
        val entry = entries.firstOrNull { it.key == job.key && it.isComplete }
        val ok = entry != null && runCatching { export(context, Uri.parse(job.tree), entry, report) }.isSuccess
        synchronized(this) { writeQueue(context, queue(context) - job) }
        lastResult.value = if (ok) null
            else "Copia non riuscita: ${job.title}. Il download originale non è stato modificato."
        return true
    }

    @Synchronized fun configure(context: Context, tree: Uri?, existing: Set<String>) {
        if (tree != null) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val flags = context.contentResolver.query(parent, arrayOf(Document.COLUMN_FLAGS), null, null, null)?.use {
                if (it.moveToFirst()) it.getInt(0) else 0
            } ?: 0
            check(flags and Document.FLAG_DIR_SUPPORTS_CREATE != 0)
        }
        check(prefs(context).edit().putString(TREE, tree?.toString())
            .putStringSet(PROCESSED, existing).remove(FAILURE).commit())
    }

    fun automatic(context: Context, entries: List<DownloadEntry>, report: (Progress) -> Unit): Boolean {
        val tree = destination(context) ?: return false
        val processed = prefs(context).getStringSet(PROCESSED, emptySet()).orEmpty()
        val entry = entries.firstOrNull { it.isComplete && it.key !in processed } ?: return false
        if (!transfer.tryLock()) return false
        try {
            val ok = runCatching { exportLocked(context, tree, entry, report) }.isSuccess
            if (ok) markExported(context, entry.key, exported = true)
            synchronized(this) {
                if (destination(context) == tree) {
                    val store = prefs(context)
                    // Keep the set bounded by the current library. Failures are retried from Download.
                    val keys = entries.mapTo(hashSetOf()) { it.key }
                    val next = store.getStringSet(PROCESSED, emptySet()).orEmpty().filterTo(hashSetOf()) { it in keys }
                    next.add(entry.key)
                    val edit = store.edit().putStringSet(PROCESSED, next)
                    if (!ok) edit.putString(FAILURE, entry.displayTitle)
                    edit.commit()
                }
            }
            return true
        } finally { currentProgress.value = null; transfer.unlock() }
    }

    private fun export(context: Context, tree: Uri, entry: DownloadEntry, report: (Progress) -> Unit) {
        check(transfer.tryLock()) { "È già in corso una copia" }
        try {
            exportLocked(context, tree, entry, report)
            markExported(context, entry.key, exported = true)
            synchronized(this) {
                if (destination(context) == tree) {
                    val store = prefs(context)
                    val edit = store.edit().putStringSet(PROCESSED, store.getStringSet(PROCESSED, emptySet()).orEmpty() + entry.key)
                    if (lastFailure(context) == entry.displayTitle) edit.remove(FAILURE)
                    edit.commit()
                }
            }
        } finally { currentProgress.value = null; transfer.unlock() }
    }

    private fun exportLocked(context: Context, tree: Uri, entry: DownloadEntry, report: (Progress) -> Unit = {}) {
        require(entry.isComplete && DocumentsContract.isTreeUri(tree))
        val meter = DownloadExportProgress(android.os.SystemClock.elapsedRealtime())
        var lastUpdate = 0L
        fun update(phase: String, start: Int = 0, end: Int = start, pct: Int = 0) {
            val now = android.os.SystemClock.elapsedRealtime()
            val sample = meter.update(start, end, pct, now)
            val state = Progress(entry.displayTitle, phase, sample.percentage, sample.remainingSeconds)
            if (state != currentProgress.value && (now - lastUpdate >= 350 ||
                    currentProgress.value?.phase != phase || sample.percentage == 100)) {
                lastUpdate = now
                currentProgress.value = state
                report(state)
            }
        }
        update("Preparazione della copia")
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val request = ContentRepository().downloadPlayback(entry.key)
        val source = Uri.parse(request.url)
        val title = safeName(entry.displayTitle)
        val created = mutableListOf<Uri>()
        fun create(target: Uri, mime: String, name: String): Uri =
            checkNotNull(DocumentsContract.createDocument(resolver, target, mime, name)).also(created::add)
        fun write(uri: Uri, block: (OutputStream) -> Unit) =
            checkNotNull(resolver.openOutputStream(uri, "w")).use(block)
        fun copyFile(file: File, ext: String, start: Int = 1) {
            val length = file.length()
            check(length > 0L)
            write(create(parent, mime(ext), if (ext.isEmpty()) title else "$title.$ext")) { output ->
                file.inputStream().use { copyBytes(it, output, length) { pct -> update("Copia nella cartella scelta", start, 99, pct) } }
            }
        }
        fun temporary(block: (File) -> Unit) {
            val work = File.createTempFile("export-mux-", ".tmp", context.cacheDir)
            check(work.delete() && work.mkdir())
            try { block(work) } finally { work.deleteRecursively() }
        }
        fun localSubtitles() = request.subtitleUrls.map { value ->
            val uri = Uri.parse(value)
            require(uri.scheme == "file")
            val file = File(checkNotNull(uri.path))
            require(file.length() in 1..2_097_152)
            val name = file.name.lowercase()
            Mp4SubtitleTracks.Subtitle(file.readText(),
                if (Regex("(^|[._ -])(it|ita|italian|italiano)([._ -]|$)").containsMatchIn(name)) "ita" else "und",
                "forced" in name || "forzat" in name)
        }
        fun copyWithSubtitles(input: File, ext: String, work: File, start: Int = 1) {
            update("Preparazione del video", start)
            val mp4 = File(work, "result.mp4")
            if (ext in setOf("mp4", "m4v")) {
                input.inputStream().use { source -> mp4.outputStream().use { output ->
                    copyBytes(source, output, input.length()) { pct -> update("Preparazione del video", start, 70, pct) }
                } }
            } else DownloadMp4Muxer.mux(listOf(input to ""), mp4, preserveEmbeddedText = true) { pct ->
                update("Unione di video e audio", start, 78, pct)
            }
            update("Inserimento dei sottotitoli", 79)
            val subtitles = localSubtitles()
            Mp4SubtitleTracks.add(mp4, subtitles)
            update("Verifica del video", 85)
            DownloadMp4Muxer.validate(mp4, subtitles.size)
            copyFile(mp4, "mp4", 88)
        }
        try {
            when {
                source.scheme == "file" -> {
                    val file = File(checkNotNull(source.path))
                    val ext = file.extension.lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,6}")) }.orEmpty()
                    if (request.subtitleUrls.isEmpty()) copyFile(file, ext)
                    else temporary { copyWithSubtitles(file, ext, it) }
                }
                request.manifest == "hls" -> {
                    val master = URL(request.url)
                    val playlistText = readPlaylist(master)
                    val tracks = bundleMediaTracks(playlistText)
                    temporary { work ->
                        val inputs = tracks.mapIndexed { index, (playlist, type) ->
                            val phase = "Preparazione traccia ${index + 1} di ${tracks.size}"
                            val start = 1 + 19 * index / tracks.size
                            val end = 1 + 19 * (index + 1) / tracks.size
                            update(phase, start)
                            val resource = bundleTrackResource(readPlaylist(URL(master, playlist)), type)
                            val track = File(work, "$index.ts")
                            fromLocal(URL(master, resource)) { connection ->
                                track.outputStream().use { copyResponse(connection, it) { pct -> update(phase, start, end, pct) } }
                            }
                            track to type
                        }
                        val mp4 = File(work, "result.mp4")
                        update("Unione di video e audio", 20)
                        DownloadMp4Muxer.mux(inputs, mp4) { pct -> update("Unione di video e audio", 20, 84, pct) }
                        update("Inserimento dei sottotitoli", 84)
                        val subtitles = bundleSubtitleTracks(playlistText).map { (playlist, lang, forced) ->
                            val name = playlistLines(readPlaylist(URL(master, playlist))).filterNot { it.startsWith("#") }.distinct().single()
                            require(name.matches(Regex("sub\\.[0-9]+\\.vtt")))
                            Mp4SubtitleTracks.Subtitle(readPlaylist(URL(master, name)), lang, forced)
                        }
                        Mp4SubtitleTracks.add(mp4, subtitles)
                        update("Verifica del video", 89)
                        DownloadMp4Muxer.validate(mp4, subtitles.size)
                        copyFile(mp4, "mp4", 91)
                    }
                }
                else -> fromLocal(URL(request.url)) { connection ->
                    val ext = when (connection.contentType?.substringBefore(';')) {
                        "video/mp4" -> "mp4"
                        "video/x-matroska" -> "mkv"
                        "video/webm" -> "webm"
                        "video/x-msvideo" -> "avi"
                        "video/mp2t" -> "ts"
                        else -> error("Formato del download non riconosciuto")
                    }
                    if (request.subtitleUrls.isEmpty()) {
                        write(create(parent, mime(ext), "$title.$ext")) { output ->
                            copyResponse(connection, output) { pct -> update("Copia nella cartella scelta", 1, 99, pct) }
                        }
                    } else temporary { work ->
                        val file = File(work, "source.$ext")
                        file.outputStream().use { output ->
                            copyResponse(connection, output) { pct -> update("Lettura del download", 1, 20, pct) }
                        }
                        copyWithSubtitles(file, ext, work, start = 20)
                    }
                }
            }
            update("Copia completata", 100)
        } catch (error: Exception) {
            created.asReversed().forEach { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            throw error
        }
    }

    private fun <T> fromLocal(url: URL, use: (HttpURLConnection) -> T): T {
        require(url.protocol == "http" && url.host == "127.0.0.1" && url.port > 0 && url.userInfo == null)
        val connection = url.openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 20_000
            check(connection.responseCode == 200)
            use(connection)
        } finally { connection.disconnect() }
    }

    private fun copyResponse(connection: HttpURLConnection, output: OutputStream, progress: (Int) -> Unit) {
        val expected = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: error("Dimensione sconosciuta")
        connection.inputStream.use { copyBytes(it, output, expected, progress) }
    }

    private fun copyBytes(input: InputStream, output: OutputStream, expected: Long, progress: (Int) -> Unit) {
        require(expected > 0)
        val buffer = ByteArray(256 * 1024)
        var total = 0L
        progress(0)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            total += read
            progress((100.0 * total / expected).toInt().coerceIn(0, 99))
        }
        check(total == expected)
        output.flush()
        progress(100)
    }

    private fun mime(ext: String): String = when (ext) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"
        "vtt" -> "text/vtt"
        else -> "application/octet-stream"
    }

    internal fun safeName(title: String) = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
        .trim(' ', '.').take(100).trimEnd(' ', '.').ifBlank { "PrippiStream" }

    private fun readPlaylist(url: URL): String = fromLocal(url) { connection ->
        connection.inputStream.buffered().use { input ->
            val limit = 2 * 1024 * 1024
            val bytes = ByteArray(limit + 1)
            var count = 0
            while (count < bytes.size) {
                val read = input.read(bytes, count, bytes.size - count)
                if (read < 0) break
                count += read
            }
            check(count <= limit)
            String(bytes, 0, count, Charsets.UTF_8)
        }
    }

    private val uriAttribute = Regex("URI=\"([^\"]*)\"")
    private fun playlistLines(playlist: String): List<String> {
        require(playlist.startsWith("#EXTM3U"))
        return playlist.lineSequence().map(String::trim).filter(String::isNotEmpty).toList().also { lines ->
            require(lines.none { it.startsWith("#EXT-X-KEY") || it.startsWith("#EXT-X-SESSION-KEY") })
        }
    }

    internal fun bundleMediaTracks(master: String): List<Pair<String, String>> {
        val lines = playlistLines(master)
        require(lines.filterNot { it.startsWith("#") } == listOf("v.m3u8"))
        val audio = lines.filter { it.startsWith("#EXT-X-MEDIA:TYPE=AUDIO,") }.map { line ->
            checkNotNull(uriAttribute.find(line)?.groupValues?.get(1)).also {
                require(it.matches(Regex("a[0-9]+\\.m3u8")))
            }
        }.distinct()
        require(audio.size <= 32)
        // The muxed rendition includes its audio when the master has no separate audio group.
        return listOf("v.m3u8" to if (audio.isEmpty()) "" else "video/") + audio.map { it to "audio/" }
    }

    internal fun bundleTrackResource(playlist: String, type: String): String {
        val files = playlistLines(playlist).filterNot { it.startsWith("#") }.distinct()
        val name = files.single()
        require(if (type == "audio/") name.matches(Regex("a[0-9]+")) else name == "v")
        return name
    }

    internal fun bundleSubtitleTracks(master: String): List<Triple<String, String, Boolean>> =
        playlistLines(master).filter { it.startsWith("#EXT-X-MEDIA:TYPE=SUBTITLES,") }.map { line ->
            val name = checkNotNull(uriAttribute.find(line)?.groupValues?.get(1))
            require(name.matches(Regex("s[0-9]+\\.m3u8")))
            val language = Regex("LANGUAGE=\"([a-zA-Z]{2,3})\"").find(line)?.groupValues?.get(1) ?: "und"
            Triple(name, language, "FORCED=YES" in line)
        }.distinct().also { require(it.size <= 32) }
}
