package com.prippi.stream

import android.content.Context
import androidx.media3.datasource.DataSource

/** Player-owned runtime shared by ordinary builds and the diagnostic variant. */
interface TorrentPlaybackRuntime : AutoCloseable {
    enum class Phase { DISCOVERY, PREPARING, TRANSFER }
    /** [downloadedBytes]: payload received by this source; [startupBytes]: rough amount needed for a first frame. */
    data class Status(
        val phase: Phase,
        val bytesPerSecond: Int? = null,
        val peers: Int? = null,
        val downloadedBytes: Long? = null,
        val startupBytes: Long? = null,
    )
    fun dataSource(context: Context, uri: String, status: (Status) -> Unit): DataSource.Factory
    fun setPaused(paused: Boolean)
    fun attachPlayer(player: androidx.media3.common.Player, finish: () -> Unit)

    companion object {
        fun create(): TorrentPlaybackRuntime {
            check(android.os.Build.VERSION.SDK_INT >= 28) {
                "Qualità alternative disponibili da Android 9"
            }
            return Class.forName("com.prippi.stream.torrent.TorrentLabRuntime")
                .getDeclaredConstructor().newInstance() as TorrentPlaybackRuntime
        }
    }
}

interface TorrentSourceIndex {
    fun candidates(item: ContentItem): List<PlaybackRequest>
    fun manualCandidates(item: ContentItem): List<PlaybackRequest> = candidates(item)
    fun discover(item: ContentItem, callback: (List<PlaybackRequest>) -> Unit): Boolean
    fun cancelDiscovery()
    fun prefetch(items:List<ContentItem>) {}
    fun lookupPending(item:ContentItem):Boolean = false
    fun prefetchBadge(item: ContentItem): Boolean = true
    fun badgeHeight(item: ContentItem): Int = 0
    fun sourceFailed(uri:String) {}
    fun sourceDecoded(uri:String,width:Int,height:Int) {}
}

/** Ordinary builds use the private metadata reader, never the forum browser. */
object ExperimentalTorrentAccess {
    @Volatile private var index: TorrentSourceIndex? = null
    fun install(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 28) return
        index = runCatching {
            Class.forName("com.prippi.stream.torrent.TorrentLabCatalog")
                .getDeclaredConstructor(Context::class.java).newInstance(context.applicationContext) as TorrentSourceIndex
        }.getOrNull()
    }
    fun candidates(item: ContentItem): List<PlaybackRequest> =
        runCatching { index?.candidates(item).orEmpty() }.getOrDefault(emptyList())
    fun manualCandidates(item: ContentItem): List<PlaybackRequest> =
        runCatching { index?.manualCandidates(item).orEmpty() }.getOrDefault(emptyList())
    fun discover(item:ContentItem,callback:(List<PlaybackRequest>)->Unit):Boolean =
        if(BuildConfig.TORRENT_LAB)runCatching{index?.discover(item,callback)==true}.getOrDefault(false) else false
    fun cancelDiscovery() { if(BuildConfig.TORRENT_LAB)index?.cancelDiscovery() }
    fun prefetch(items:List<ContentItem>) { runCatching{index?.prefetch(items)} }
    fun lookupPending(item:ContentItem):Boolean = runCatching{index?.lookupPending(item)==true}.getOrDefault(false)
    fun prefetchBadge(item: ContentItem) = runCatching { index?.prefetchBadge(item) ?: true }.getOrDefault(true)
    fun badgeHeight(item: ContentItem) = runCatching { index?.badgeHeight(item) ?: 0 }.getOrDefault(0)
    fun sourceFailed(uri:String) { runCatching{index?.sourceFailed(uri)} }
    fun sourceDecoded(uri:String,width:Int,height:Int) { runCatching{index?.sourceDecoded(uri,width,height)} }
}
