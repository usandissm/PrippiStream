package com.prippi.stream

import android.content.Context
import org.json.JSONObject

internal object OfflinePlaybackPolicy {
    // Progress/speed polling must not invalidate the completed-content badges.
    fun availabilityRevision(entries: List<DownloadEntry>): List<Pair<String, String>> =
        entries.filter { it.isComplete }.sortedBy { it.key }.map { it.key to it.contentJson }

    /** Build once off the UI thread, not once per visible row/recomposition. */
    class Availability(entries: List<DownloadEntry>) {
        private data class Identity(val series: String, val episode: Boolean,
                                    val season: Int, val number: Int, val url: String)
        private fun identity(item: ContentItem) = Identity(item.continueWatchingKey,
            item.isEpisode, item.season, item.episode, item.toJson().optString("url"))
        private val saved = entries.asSequence().filter { it.isComplete }
            .mapNotNull { content(it) }.map(::identity).groupBy { it.series }

        fun contains(item: ContentItem): Boolean {
            val target = identity(item)
            return saved[target.series].orEmpty().any { candidate ->
                !target.episode || candidate.episode &&
                    if (candidate.season > 0 && candidate.number > 0 && target.season > 0 && target.number > 0)
                        candidate.season == target.season && candidate.number == target.number
                    else candidate.url.isNotBlank() && candidate.url == target.url
            }
        }
    }

    fun content(entry: DownloadEntry): ContentItem? = runCatching {
        ContentItem.fromJson(JSONObject(entry.contentJson))
    }.getOrNull()

    fun find(item: ContentItem, entries: List<DownloadEntry>): DownloadEntry? =
        if(item.isSeries && !item.isEpisode) null else entries.firstOrNull { entry ->
            entry.isComplete && content(entry)?.let { candidate ->
                candidate.continueWatchingKey == item.continueWatchingKey &&
                    candidate.isEpisode == item.isEpisode &&
                    (!item.isEpisode || ContinueWatchingPolicy.sameEpisode(candidate.rawJson, item))
            } == true
        }

    fun playerTitle(item: ContentItem): String = listOf(
        item.continueWatchingTitle, item.continueWatchingSubtitle,
    ).filter(String::isNotBlank).joinToString(" · ")

    fun resumePosition(bookmark: JSONObject?, shared: WatchProgress?, resume: Boolean): Long {
        if (!resume) return 0L
        // A 0/0 CW entry created by "next episode" names the episode, not a
        // seek to zero. Do not mask an existing per-file bookmark for it.
        val nextEpisodeMarker=shared?.positionMs==0L && shared.durationMs==0L
        if (shared != null && !nextEpisodeMarker && shared.updatedAt >= (bookmark?.optLong("updated") ?: 0L)) {
            return if(ContinueWatchingPolicy.isCompleted(shared.positionMs,shared.durationMs))0L
                else shared.positionMs.coerceAtLeast(0)
        }
        val position = bookmark?.optLong("position") ?: 0L
        return if (ContinueWatchingPolicy.isCompleted(position, bookmark?.optLong("duration") ?: 0L)) 0L else position.coerceAtLeast(0)
    }
}

/** A per-file bookmark, independent of the single series-level CW entry. */
internal class OfflineWatchStore(context: Context, profile: String = "") {
    private val prefs = context.applicationContext.getSharedPreferences("offline_watch" +
        if (profile.isBlank()) "" else "_" + java.security.MessageDigest.getInstance("SHA-256")
            .digest(profile.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }, Context.MODE_PRIVATE)
    fun find(key: String): JSONObject? = runCatching {
        JSONObject(prefs.getString(key, "").orEmpty())
    }.getOrNull()

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun save(key: String, position: Long, duration: Long, synchronous: Boolean) {
        if (key.isBlank()) return
        val record = JSONObject().put("position", position.coerceAtLeast(0))
            .put("duration", duration).put("updated", System.currentTimeMillis())
        val editor = prefs.edit().putString(key, record.toString())
        if (synchronous) editor.commit() else editor.apply()
    }
}
