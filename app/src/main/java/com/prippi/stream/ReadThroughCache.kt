package com.prippi.stream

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
    fun peek(): List<DownloadEntry>? = cache.peek()
    fun invalidate() = cache.invalidate()
    fun read(resumeInterrupted: Boolean = false): List<DownloadEntry> = cache.read(resumeInterrupted) {
        PythonBridge.downloads(resumeInterrupted).map { DownloadEntry.fromJson(it) } +
            runCatching{com.prippi.stream.torrent.OfflineVodQueue.get().entries()}.getOrDefault(emptyList())
    }
}
