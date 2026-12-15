package com.prippi.stream

import org.json.JSONObject

internal object SeriesBadgeIdentity {
    private val idPattern = Regex("[1-9][0-9]{0,9}")
    private val scPath = Regex("/(?:[a-z]{2}/)?titles/([1-9][0-9]*)(?:[-/]|$)")

    fun validId(id:String) = id.trim().takeIf(idPattern::matches)

    fun explicitId(item: ContentItem, raw: JSONObject = item.toJson()): String? {
        fun explicit(json: JSONObject): String? {
            val info = json.optJSONObject("infoLabels")
            return sequenceOf(info?.optString("tmdb_id"), info?.optString("tmdb"),
                json.optString("tmdb_id"), json.optString("tmdb")).firstOrNull {
                it != null && idPattern.matches(it.trim())
            }?.trim()
        }
        val parent = raw.optJSONObject("_app_series_parent")
        val seriesId = sequenceOf(raw, raw.optJSONObject("infoLabels")).filterNotNull()
            .flatMap { json -> sequenceOf("_app_series_tmdb_id", "series_tmdb_id", "tvshow_tmdb_id", "tmdb_tv_id")
                .map { json.optString(it).trim() } }
            .firstOrNull(idPattern::matches)
        return parent?.let(::explicit) ?: seriesId ?: explicit(raw) ?: item.tmdbId.trim().takeIf(idPattern::matches)
    }

    fun aliasKey(item: ContentItem, raw: JSONObject = item.toJson()): String? {
        if (item.isEpisode || item.isLive || item.isEvent || !PosterQuality.supports(item)) return null
        val type = if(item.isSeries) "tv" else "movie"
        val title = item.title.trim().lowercase(java.util.Locale.ROOT)
        if (title.length !in 2..140) return null
        val providerId = if (item.channel == "streamingcommunity") {
            val path = runCatching { java.net.URI(raw.optString("url")).path }.getOrNull().orEmpty()
            scPath.find(path)?.groupValues?.get(1)
        } else null
        return providerId?.let { "sc:$type:$it" } ?: "${item.channel}:$type:${item.year}:$title"
    }
}
