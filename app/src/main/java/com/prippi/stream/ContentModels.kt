package com.prippi.stream

import android.text.Html
import org.json.JSONArray
import org.json.JSONObject

private val kodiMarkup = Regex("\\[/?(?:B|I|COLOR[^\\]]*)\\]", RegexOption.IGNORE_CASE)

private fun JSONObject.ratingValue(vararg keys: String): Double {
    for (key in keys) {
        val value = opt(key)
        val parsed = when (value) {
            is Number -> value.toDouble()
            is String -> value.replace(',', '.').trim().toDoubleOrNull()
            else -> null
        }
        if (parsed != null && parsed > 0.0) return parsed
    }
    return 0.0
}

private fun JSONObject.cleanTextValue(vararg keys: String): String {
    for (key in keys) {
        val value = opt(key)
        val text = when (value) {
            is JSONArray -> (0 until value.length())
                .mapNotNull { index ->
                    when (val entry = value.opt(index)) {
                        is JSONObject -> entry.optString("name")
                            .ifBlank { entry.optString("title") }
                            .ifBlank { entry.optString("iso_3166_1") }
                        null, JSONObject.NULL -> ""
                        else -> entry.toString()
                    }.takeIf(String::isNotBlank)
                }
                .joinToString(", ")
            is JSONObject -> value.keys().asSequence()
                .mapNotNull { childKey ->
                    value.optString(childKey).takeIf(String::isNotBlank)
                }
                .joinToString(", ")
            null, JSONObject.NULL -> ""
            else -> value.toString()
        }
        cleanKodiText(text).takeIf(String::isNotBlank)?.let { return it }
    }
    return ""
}

private fun JSONObject.runtimeMinutes(): Int {
    val raw = opt("runtime") ?: return 0
    if (raw is Number) return raw.toInt().coerceAtLeast(0)
    val text = raw.toString().trim()
    text.toIntOrNull()?.let { return it.coerceAtLeast(0) }
    Regex("(\\d+)\\s*(?:min|m)", RegexOption.IGNORE_CASE)
        .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
    val parts = text.split(':').mapNotNull(String::toIntOrNull)
    return when (parts.size) {
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 60 + parts[1] + if (parts[2] >= 30) 1 else 0
        else -> 0
    }
}

private val episodeTitleSeparators = Regex("^[\\s\\-–—:·|•.,]+")
private val leadingEpisodeCode = Regex(
    "^(?:S\\.?\\s*\\d{1,3}\\s*(?:E|Ep\\.?|Episodio)\\s*\\d{1,4}|S\\d{1,3}\\s*E\\d{1,4}|\\d{1,3}\\s*[x×]\\s*\\d{1,4}|(?:ep\\.?|episodio|episode)\\s*\\d{1,4})(?![\\p{L}\\d])",
    RegexOption.IGNORE_CASE,
)

/**
 * Episode name without what the card already shows elsewhere: the series name
 * and season/episode codes ("1x05", "S01E05", "Ep.05"). Returns "" when nothing
 * meaningful is left, so callers can omit the part instead of repeating it.
 */
internal fun episodeNameOnly(rawTitle: String, showTitle: String): String {
    var text = rawTitle.trim()
    val show = showTitle.trim()
    repeat(4) {
        val before = text
        if (show.isNotBlank() && text.startsWith(show, ignoreCase = true) &&
            (text.length == show.length || !text[show.length].isLetterOrDigit())
        ) {
            text = text.substring(show.length)
        }
        text = text.replace(episodeTitleSeparators, "")
        text = text.replaceFirst(leadingEpisodeCode, "")
        text = text.replace(episodeTitleSeparators, "")
        if (text == before) return@repeat
    }
    text = text.trim()
    if (text.isBlank() || text.equals(show, ignoreCase = true)) return ""
    return text
}

fun cleanKodiText(value: String?): String {
    val stripped = value.orEmpty().replace(kodiMarkup, "").trim()
    return runCatching {
        Html.fromHtml(stripped, Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }.getOrElse {
        // Mantiene modelli/snapshot leggibili anche in ambienti JVM headless;
        // Android continua a usare il parser HTML completo.
        stripped
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
    }
}

/** HTML treats literal newlines as spaces: clean each guide line separately. */
internal fun cleanLiveGuideText(value: String?): String = LiveGuideFormatting.normalize(
    value.orEmpty().lineSequence().joinToString("\n") { cleanKodiText(it) },
)

data class ContentItem(
    val title: String,
    val subtitle: String,
    val posterUrl: String,
    val backdropUrl: String,
    val action: String,
    val channel: String,
    val source: String,
    val searchType: String,
    val rawJson: String,
    val mediaType: String,
    val tmdbId: String,
    val plot: String,
    val year: Int,
    val genres: String,
    val rating: Double,
    val season: Int,
    val episode: Int,
    val runtimeMinutes: Int = 0,
    val certification: String = "",
    val premiered: String = "",
    val country: String = "",
    val studio: String = "",
    val director: String = "",
    val cast: String = "",
    val isLive: Boolean = false,
    val progressMs: Long = 0,
    val durationMs: Long = 0,
    val isEvent: Boolean = false,
    val eventHomeBadge: String = "",
    val eventAwayBadge: String = "",
    val eventHomeInitials: String = "",
    val eventAwayInitials: String = "",
    val eventMultigol: Boolean = false,
    val eventStatus: String = "",
    val eventLeague: String = "",
) {
    /** Labels used only by Continue Watching cards; playback keeps the original item untouched. */
    val continueWatchingTitle: String
        get() {
            if (!isEpisode) return title
            val payload = toJson()
            val labels = payload.optJSONObject("infoLabels") ?: JSONObject()
            val parent = payload.optJSONObject("_app_series_parent")
            return sequenceOf(
                labels.optString("tvshowtitle"),
                payload.optString("contentSerieName"),
                payload.optString("serieName"),
                payload.optString("show"),
                parent?.optString("fulltitle").orEmpty(),
                parent?.optString("title").orEmpty(),
                parent?.optString("contentSerieName").orEmpty(),
            ).map(::cleanKodiText).firstOrNull(String::isNotBlank) ?: title
        }

    val continueWatchingSubtitle: String
        get() {
            if (!isEpisode) return ""
            val episodeLabel = episodeCode
            val episodeTitle = episodeNameOnly(title, continueWatchingTitle)
            return listOf(episodeLabel, episodeTitle).filter(String::isNotBlank).joinToString(" · ")
        }

    private val episodeCode: String
        get() = buildString {
            if (season > 0) append("S").append(season.toString().padStart(2, '0'))
            if (episode > 0) append("E").append(episode.toString().padStart(2, '0'))
        }

    /** Detail-page heading: "S02E07 · Episode name", or "S08E05 · Series" when the episode has no name. */
    val episodeHeading: String
        get() {
            if (!isEpisode) return title
            val code = episodeCode
            val name = episodeNameOnly(title, continueWatchingTitle).ifBlank { continueWatchingTitle }
            return listOf(code, name).filter(String::isNotBlank).joinToString(" · ").ifBlank { title }
        }

    /** Series name for the detail metadata line, only when the heading does not already show it. */
    val episodeSeriesLabel: String
        get() = if (isEpisode && episodeNameOnly(title, continueWatchingTitle).isNotBlank()) continueWatchingTitle else ""

    val opensEpisodes: Boolean
        get() = action in setOf("episodios", "epmenu", "epMenu", "seasons", "get_seasons")

    fun toJson(): JSONObject = JSONObject(rawJson)

    val isSeries: Boolean
        get() = mediaType in setOf("tvshow", "season", "serie") || opensEpisodes

    val isEpisode: Boolean
        get() = mediaType == "episode" || episode > 0

    val stableKey: String by lazy(LazyThreadSafetyMode.PUBLICATION) { buildStableKey() }

    private fun buildStableKey(): String {
            if (isLive) {
                val payload = toJson()
                if (isEvent) return "live:event:${payload.optString("event_id")}"
                val kind = payload.optString("sport_kind")
                    .ifBlank { payload.optString("_app_live_provider") }
                    .ifBlank { channel }
                val id = payload.optString("sport_par")
                    .ifBlank { payload.optString("url") }
                    .ifBlank { title }
                return "live:$kind:$id"
            }
            val id = tmdbId.ifBlank {
                val payload = toJson()
                payload.optString("id")
                    .ifBlank { payload.optString("contentId") }
                    .ifBlank { payload.optString("slug") }
                    .ifBlank {
                        listOf(
                            title.trim().lowercase(),
                            year.takeIf { it > 0 }?.toString().orEmpty(),
                            source,
                            action,
                        ).joinToString("|")
                    }
            }
            return buildString {
                append(channel).append(':').append(mediaType.ifBlank { "video" }).append(':').append(id)
                if (season > 0) append(":s").append(season)
                if (episode > 0) append(":e").append(episode)
            }
        }

    val progressFraction: Float
        get() = if (durationMs > 0) (progressMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val continueWatchingKey: String
        get() = ContinueWatchingPolicy.keyFor(this)

    fun withProgress(positionMs: Long, totalMs: Long): ContentItem =
        copy(progressMs = positionMs, durationMs = totalMs)

    companion object {
        fun fromJson(json: JSONObject, defaultChannel: String = "streamingcommunity"): ContentItem {
            val info = json.optJSONObject("infoLabels") ?: JSONObject()
            val rawPlot = info.optString("plot").ifBlank { info.optString("plotoutline") }
                .ifBlank { json.optString("contentPlot") }.ifBlank { json.optString("plot") }
                .ifBlank { json.optString("description") }
            val mediaType = info.optString("mediatype").ifBlank { json.optString("contentType") }
            val rawTitle = if (json.optBoolean("_app_event")) {
                json.optString("title").ifBlank { json.optString("fulltitle") }
            } else if (mediaType == "episode" || json.optInt("contentEpisodeNumber") > 0) {
                json.optString("contentTitle")
                    .ifBlank { json.optString("title") }
                    .ifBlank { json.optString("fulltitle") }
            } else {
                json.optString("fulltitle").ifBlank { json.optString("title") }
            }
            return ContentItem(
                title = cleanKodiText(rawTitle),
                subtitle = cleanKodiText(json.optString("title")),
                posterUrl = json.optString("thumbnail").ifBlank { info.optString("thumbnail") },
                backdropUrl = json.optString("fanart").ifBlank { info.optString("fanart") },
                action = json.optString("action"),
                channel = json.optString("channel").ifBlank { defaultChannel },
                source = json.optString("_app_search_source"),
                searchType = json.optString("_search_type").ifBlank {
                    when (mediaType) {
                        "tvshow", "season", "episode", "serie" -> "serie"
                        else -> "film"
                    }
                },
                rawJson = json.toString(),
                mediaType = mediaType,
                tmdbId = info.optString("tmdb_id"),
                plot = if (json.optBoolean("_app_live")) cleanLiveGuideText(rawPlot) else cleanKodiText(rawPlot),
                year = info.optInt("year", json.optInt("year")),
                genres = info.optString("genre"),
                rating = info.ratingValue("rating", "vote_average", "tmdb_rating")
                    .takeIf { it > 0.0 }
                    ?: json.ratingValue("rating", "vote_average", "tmdb_rating"),
                season = info.optInt("season").takeIf { it > 0 }
                    ?: json.optInt("contentSeason").takeIf { it > 0 }
                    ?: json.optInt("season"),
                episode = info.optInt("episode").takeIf { it > 0 }
                    ?: json.optInt("contentEpisodeNumber").takeIf { it > 0 }
                    ?: json.optInt("episode"),
                runtimeMinutes = info.runtimeMinutes().takeIf { it > 0 }
                    ?: json.runtimeMinutes(),
                certification = info.cleanTextValue(
                    "mpaa",
                    "certification",
                    "age_rating",
                ).ifBlank {
                    json.cleanTextValue("mpaa", "certification", "age_rating")
                },
                premiered = info.cleanTextValue(
                    "premiered",
                    "firstaired",
                    "release_date",
                ).ifBlank {
                    json.cleanTextValue("premiered", "firstaired", "release_date")
                },
                country = info.cleanTextValue(
                    "country",
                    "country_origin",
                    "origin_country",
                ).ifBlank {
                    json.cleanTextValue("country", "country_origin", "origin_country")
                },
                studio = info.cleanTextValue("studio", "production_company").ifBlank {
                    json.cleanTextValue("studio", "production_company")
                },
                director = info.cleanTextValue("director").ifBlank {
                    json.cleanTextValue("director")
                },
                cast = info.cleanTextValue("cast").ifBlank {
                    json.cleanTextValue("cast")
                },
                isLive = json.optBoolean("_app_live") ||
                    json.optString("contentType").equals("live", ignoreCase = true),
                isEvent = json.optBoolean("_app_event"),
                eventHomeBadge = json.optString("event_home_badge"),
                eventAwayBadge = json.optString("event_away_badge"),
                eventHomeInitials = json.optString("event_home_initials"),
                eventAwayInitials = json.optString("event_away_initials"),
                eventMultigol = json.optString("event_multi") == "1",
                eventStatus = cleanKodiText(json.optString("event_status")),
                eventLeague = cleanKodiText(json.optString("event_league")),
            )
        }
    }
}

// Keep unchanged rows and cards by identity, but never ignore a source-only change.
internal fun reuseRows(previous: List<HomeRow>, next: List<HomeRow>): List<HomeRow> {
    if (previous.isEmpty()) return next
    val merged = next.mapIndexed { i, row ->
        val old = previous.getOrNull(i)
        when {
            old == null || old.id != row.id -> row
            old == row -> old
            else -> row.copy(items = row.items.mapIndexed { j, item ->
                old.items.getOrNull(j)?.takeIf { it == item } ?: item
            })
        }
    }
    return if (merged.size == previous.size && merged.indices.all { merged[it] === previous[it] })
        previous else merged
}

data class HomeRow(
    val id: String,
    val title: String,
    val items: List<ContentItem>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("items", org.json.JSONArray().apply {
            items.forEach { item ->
                runCatching { put(item.toJson()) }
            }
        })
    }

    companion object {
        fun fromJson(json: JSONObject): HomeRow {
            val array = json.optJSONArray("items")
            val items = if (array == null) emptyList() else
                (0 until array.length()).mapNotNull { index ->
                    runCatching {
                        ContentItem.fromJson(array.getJSONObject(index))
                    }.getOrNull()
                }
            return HomeRow(json.optString("id"), json.optString("title"), items)
        }
    }
}

data class PlaybackRequest(
    val url: String,
    val bootstrapUrl: String,
    val manifest: String,
    val audioLanguage: String,
    val headersJson: String,
    val label: String = "Sorgente",
    val server: String = "directo",
    val subtitleUrls: List<String> = emptyList(),
    val drmType: String = "",
    val licenseKey: String = "",
    val askQuality: Boolean = false,
    val maxVideoHeight: Int = 0,
    val textLanguage: String = "it",
    val subtitlesEnabled: Boolean = false,
    val autoplayNext: Boolean = true,
    val fallbackEnabled: Boolean = true,
    val liveTimeshiftEnabled: Boolean = false,
    val scFreeFallbackJson: String = "",
    val liveSourceIndex: Int = 0,
    val videoCodec: String = "unknown",
    val requiresMain10: Boolean = false,
    val dynamicRange: String = "unknown",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("bootstrap_url", bootstrapUrl)
        put("manifest_type", manifest)
        put("audio_language", audioLanguage)
        put("headers", JSONObject(headersJson))
        put("label", label)
        put("server", server)
        put("subtitles", org.json.JSONArray(subtitleUrls))
        put("drm_type", drmType)
        put("license_key", licenseKey)
        put("ask_quality", askQuality)
        put("max_video_height", maxVideoHeight)
        put("text_language", textLanguage)
        put("subtitles_enabled", subtitlesEnabled)
        put("autoplay_next", autoplayNext)
        put("fallback_enabled", fallbackEnabled)
        put("live_timeshift_enabled", liveTimeshiftEnabled)
        put("video_codec",videoCodec)
        put("requires_main10",requiresMain10)
        put("dynamic_range",dynamicRange)
        if (scFreeFallbackJson.isNotBlank()) put("sc_free_fallback_json", scFreeFallbackJson)
        if (liveSourceIndex > 0) put("live_source_index", liveSourceIndex)
    }

    companion object {
        fun fromJson(json: JSONObject) = PlaybackRequest(
            url = json.optString("url"),
            bootstrapUrl = json.optString("bootstrap_url"),
            manifest = json.optString("manifest_type", "hls"),
            audioLanguage = json.optString("audio_language", "it"),
            headersJson = json.optJSONObject("headers")?.toString() ?: "{}",
            label = cleanKodiText(json.optString("label")).ifBlank {
                json.optString("server").ifBlank { "Sorgente" }
            },
            server = json.optString("server", "directo"),
            subtitleUrls = parseSubtitleUrls(json.opt("subtitles")),
            drmType = json.optString("drm_type"),
            licenseKey = json.optString("license_key"),
            askQuality = json.optBoolean("ask_quality"),
            maxVideoHeight = json.optInt("max_video_height"),
            textLanguage = json.optString("text_language", "it"),
            subtitlesEnabled = json.optBoolean("subtitles_enabled", false),
            autoplayNext = json.optBoolean("autoplay_next", true),
            fallbackEnabled = json.optBoolean("fallback_enabled", true),
            liveTimeshiftEnabled = json.optBoolean("live_timeshift_enabled", false),
            scFreeFallbackJson = json.optString("sc_free_fallback_json"),
            liveSourceIndex = json.optInt("live_source_index").coerceIn(0, 4),
            requiresMain10 = json.optBoolean("requires_main10",false),
            videoCodec = json.optString("video_codec","unknown").takeIf{it in setOf("avc","hevc","av1")} ?: "unknown",
            dynamicRange = json.optString("dynamic_range","unknown").takeIf{it in setOf("sdr","hdr","hdr10","hdr10plus","dolby_vision")} ?: "unknown",
        )

        private fun parseSubtitleUrls(raw: Any?): List<String> {
            fun valid(value: String) = value.takeIf {
                it.startsWith("http://") || it.startsWith("https://") || it.startsWith("file://")
            }
            return when (raw) {
                is org.json.JSONArray -> (0 until raw.length()).mapNotNull { index ->
                    when (val entry = raw.opt(index)) {
                        is String -> valid(entry)
                        is JSONObject -> valid(entry.optString("url"))
                        else -> null
                    }
                }
                is String -> valid(raw)?.let(::listOf).orEmpty()
                else -> emptyList()
            }.distinct()
        }
    }
}
