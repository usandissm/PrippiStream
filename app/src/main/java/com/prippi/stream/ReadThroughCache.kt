package com.prippi.stream

import android.content.Context
import java.io.File
import org.json.JSONObject

/** Small process-local snapshot. Concurrent readers share one refresh. */
internal class ReadThroughCache<T>(private val ttlMs: Long, private val clock: () -> Long) {
    @Volatile private var snapshot: T? = null
    private var loadedAt = Long.MIN_VALUE
    fun peek(): T? = snapshot
    @Synchronized fun invalidate() { loadedAt = Long.MIN_VALUE }
    @Synchronized fun read(force: Boolean = false, loader: () -> T): T {
        val now = clock()
        snapshot?.let { if (!force && loadedAt != Long.MIN_VALUE && now - loadedAt < ttlMs) return it }
        // Publish only successful reads; a failed refresh preserves the last snapshot.
        return loader().also { snapshot = it; loadedAt = clock() }
    }
}

internal object DownloadLibrary {
    private val cache = ReadThroughCache<List<DownloadEntry>>(1_000) { android.os.SystemClock.elapsedRealtime() }
    @Volatile private var offlineIndex: File? = null
    fun configure(context: Context) { offlineIndex = File(context.filesDir, "downloads.json") }

    /** Read only the persisted library for the first paint, before Python.
     * The engine remains authoritative for playback, mutations and restoration.
     */
    fun startupEntries(): List<DownloadEntry>? = runCatching {
        val index = offlineIndex?.takeIf { it.isFile && it.length() in 1..(24L * 1024 * 1024) }
            ?: return null
        val payload = JSONObject(index.readText(Charsets.UTF_8))
        payload.keys().asSequence().mapNotNull { payload.optJSONObject(it) }
            .sortedByDescending { it.optDouble("timestamp", 0.0) }.map { row ->
                val local = row.optString("file_path")
                val exists = local.isNotBlank() && File(local).let { it.isFile && it.length() > 0 }
                DownloadEntry.fromJson(row).copy(offlineAvailable = row.optString("status") == "done" && exists)
            }.toList()
    }.getOrNull()
    fun peek(): List<DownloadEntry>? = cache.peek()
    fun invalidate() = cache.invalidate()
    fun read(resumeInterrupted: Boolean = false): List<DownloadEntry> = cache.read(resumeInterrupted) {
        PythonBridge.downloads(resumeInterrupted).map { DownloadEntry.fromJson(it) } +
            runCatching{com.prippi.stream.torrent.OfflineVodQueue.get().entries()}.getOrDefault(emptyList())
    }
}
