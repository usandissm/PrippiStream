package com.prippi.stream

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal object PosterQuality {
    private const val OBSERVATION_TTL_MS = 60 * 60 * 1000L
    private const val MAX_OBSERVATIONS = 128
    private data class ContentKey(val title: String, val season: Int, val episode: Int)
    private data class Observation(val height: Int, val at: Long)
    private val observed = linkedMapOf<ContentKey, Observation>()
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()

    fun invalidate() { changes.update { it + 1 } }

    fun supports(item: ContentItem) = !item.isLive && !item.isEvent &&
        (item.isSeries || item.isEpisode || item.mediaType in setOf("movie", "film"))

    private fun contentKey(item: ContentItem) = ContentKey(
        item.continueWatchingKey, item.season.takeIf { item.isEpisode } ?: 0,
        item.episode.takeIf { item.isEpisode } ?: 0,
    )

    fun label(height: Int): String? = when {
        height >= 2160 -> "4K"
        height >= 1080 -> "FHD"
        height >= 720 -> "HD"
        else -> null
    }

    fun covers(item: ContentItem, season: Int, episode: Int): Boolean = when {
        item.isEpisode -> item.season > 0 && item.episode > 0 && season == item.season && episode == item.episode
        item.mediaType == "season" -> item.season > 0 && season == item.season && episode > 0
        item.isSeries -> season > 0 && episode > 0
        else -> season == 0 && episode == 0
    }

    // Letterboxed/cropped films can expose a shorter coded height.
    fun observedHeight(width: Int, height: Int): Int = when {
        width <= 0 || height <= 0 -> 0
        width >= 3800 && height >= 1400 || width >= 2800 && height >= 2160 -> 2160
        width >= 1900 && height >= 700 || width >= 1400 && height >= 1080 -> 1080
        width >= 1260 && height >= 470 || width >= 900 && height >= 720 -> 720
        else -> 0
    }

    @Synchronized
    fun rememberPlayback(item: ContentItem, width: Int, height: Int, now: Long = System.currentTimeMillis()) {
        if (!supports(item) || item.isSeries && !item.isEpisode ||
            item.isEpisode && (item.season <= 0 || item.episode <= 0)) return
        val measured = observedHeight(width, height)
        val resolution = if(item.channel=="streamingcommunity")minOf(720,measured) else measured
        if (resolution == 0) return
        val key = contentKey(item)
        val old = observed.remove(key)
        val next = old?.takeIf { valid(it, now) && it.height > resolution } ?: Observation(resolution, now)
        observed[key] = next
        val evicted = observed.size > MAX_OBSERVATIONS
        if (evicted) observed.remove(observed.keys.first())
        if (evicted || old == null || !valid(old, now) || old.height != next.height) invalidate()
    }

    private fun valid(value: Observation, now: Long) = now - value.at in 0 until OBSERVATION_TTL_MS

    @Synchronized
    fun rememberedSeriesHeight(id:String,season:Int?,now:Long=System.currentTimeMillis()):Int =
        observed.entries.asSequence().filter {
            it.key.title=="cw:series:tmdb:$id" && it.key.episode>0 &&
                (season==null || it.key.season==season) && valid(it.value,now)
        }.maxOfOrNull { it.value.height } ?: 0

    @Synchronized
    fun rememberedHeight(item: ContentItem, now: Long = System.currentTimeMillis()): Int {
        if (!supports(item)) return 0
        if (item.isSeries && !item.isEpisode) {
            val title = item.continueWatchingKey
            return observed.entries.asSequence().filter {
                it.key.title == title && covers(item, it.key.season, it.key.episode) && valid(it.value, now)
            }
                .maxOfOrNull { it.value.height } ?: 0
        }
        return observed[contentKey(item)]?.takeIf { valid(it, now) }?.height ?: 0
    }
}
