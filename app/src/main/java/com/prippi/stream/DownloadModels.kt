package com.prippi.stream

import org.json.JSONObject
import java.util.Locale

data class DownloadEntry(
    val key: String,
    val title: String,
    val showTitle: String,
    val thumbnail: String,
    val status: String,
    val progress: Float,
    val quality: String,
    val error: String,
    val showKey: String,
    val season: Int,
    val episode: Int,
    val totalBytes: Long,
    val contentJson: String = "",
    val offlineAvailable: Boolean = true,
    val expectedBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val mediaPath: String = "",
) {
    val seriesId: String get() = if (episode <= 0) "" else showKey.trim().ifBlank {
        showTitle.trim().lowercase(Locale.ROOT)
    }
    val displayTitle: String by lazy {
        if (showTitle.isNotBlank() && episode > 0) {
            listOf(
                showTitle,
                "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}",
                episodeName(),
            ).filter(String::isNotBlank).joinToString(" · ")
        } else title
    }

    /** The stored title is sometimes just the series name: fall back to the saved item. */
    private fun episodeName(): String {
        episodeNameOnly(title, showTitle).takeIf(String::isNotBlank)?.let { return it }
        if (contentJson.isBlank()) return ""
        val item = runCatching { JSONObject(contentJson) }.getOrNull() ?: return ""
        val labels = item.optJSONObject("infoLabels")
        return sequenceOf(
            labels?.optString("episodeName").orEmpty(),
            labels?.optString("title").orEmpty(),
            item.optString("contentTitle"),
            item.optString("title"),
            item.optString("fulltitle"),
        ).map { episodeNameOnly(cleanKodiText(it), showTitle) }
            .firstOrNull(String::isNotBlank).orEmpty()
    }

    val isComplete: Boolean get() = status == "done" && offlineAvailable
    val isActive: Boolean get() = status in setOf("queued", "downloading", "waiting_network")
    val canResume: Boolean get() = status in setOf("paused", "error")

    companion object {
        fun fromJson(json: JSONObject) = DownloadEntry(
            key = json.optString("key"),
            title = cleanKodiText(json.optString("title")),
            showTitle = cleanKodiText(json.optString("show_title")),
            thumbnail = json.optString("thumbnail"),
            status = json.optString("status", "queued"),
            progress = json.optDouble("progress", 0.0).toFloat().coerceIn(0f, 100f),
            quality = json.optString("quality"),
            error = json.optString("error"),
            showKey = json.optString("show_key").let { fallback ->
                if (json.optInt("episode") <= 0) fallback else
                    ContinueWatchingPolicy.keyFor(fallback, json.optJSONObject("content_item")?.toString().orEmpty())
                        .takeIf { it.startsWith("cw:series:") } ?: fallback
            },
            season = json.optInt("season"),
            episode = json.optInt("episode"),
            totalBytes = json.optLong("total_bytes"),
            contentJson = json.optJSONObject("content_item")?.toString().orEmpty(),
            offlineAvailable = json.optBoolean("offline_available", true),
            mediaPath = json.optString("file_path"),
            expectedBytes = json.optLong("expected_bytes"),
            speedBytesPerSecond = json.optLong("speed_bps"),
        )
    }
}

/** Keep each series' episodes together and in playback order, without
 * disturbing the position of movies or of other series in the download list.
 */
internal object DownloadOrdering {
    fun groups(entries: List<DownloadEntry>) = entries.groupBy {
        if (it.seriesId.isNotBlank()) "series:${it.seriesId}" else "item:${it.key}"
    }.values.map { group ->
        if (group.size < 2) group else group.sortedWith(compareBy({ it.season }, { it.episode }))
    }
    fun episodesChronologically(entries: List<DownloadEntry>) = groups(entries).flatten()
}
