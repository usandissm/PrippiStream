package com.prippi.stream

/** Counts stalls only after the first frame; caller excludes seeks and inactive playback. */
internal class TorrentAutoQuality {
    private val stalls = ArrayDeque<Long>()
    private var started: Long? = null
    private var counted = false

    fun tick(now: Long, buffering: Boolean, active: Boolean): Boolean {
        if (!active) {
            started = null
            counted = false
            stalls.clear()
            return false
        }
        while (stalls.firstOrNull()?.let { now - it >= 90_000 } == true) stalls.removeFirst()
        if (!buffering) {
            started = null
            counted = false
            return false
        }
        val since = started ?: now.also { started = it }
        val elapsed = now - since
        if (!counted && elapsed >= 4_000) {
            stalls.addLast(now)
            counted = true
        }
        return elapsed >= 20_000 || stalls.size >= 3
    }

    companion object {
        fun sourceKey(request: PlaybackRequest) = TorrentSourcePolicy.sourceId(request.url) ?: request.url

        fun retain(visible: List<PlaybackRequest>, retained: List<PlaybackRequest>): List<PlaybackRequest> =
            (visible + retained).filter { it.manifest == "torrent" }.distinctBy(::sourceKey)

        fun fallback(current: Int, candidates: List<PlaybackRequest>, standard: List<PlaybackRequest>,
                     tried: Set<String>): List<PlaybackRequest> =
            candidates.filter { it.manifest == "torrent" && it.maxVideoHeight in 1080..current &&
                sourceKey(it) !in tried }
                .distinctBy(::sourceKey).sortedByDescending { it.maxVideoHeight } +
                standard.filter { it.manifest != "torrent" }.distinct()

        fun lower(current: Int, alternatives: List<PlaybackRequest>, standard: List<PlaybackRequest>): List<PlaybackRequest> {
            if (current !in setOf(1080, 2160)) return emptyList()
            val fhd = alternatives.filter {
                current == 2160 && it.manifest == "torrent" && it.maxVideoHeight == 1080
            }.distinctBy { TorrentSourcePolicy.sourceId(it.url) ?: it.url }.take(1)
            return fhd + standard.filter { it.manifest != "torrent" }
        }
    }
}
