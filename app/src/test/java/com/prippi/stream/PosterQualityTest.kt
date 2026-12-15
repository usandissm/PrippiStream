package com.prippi.stream

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PosterQualityTest {
    private fun media(type: String, id: Int, season: Int = 0, episode: Int = 0): ContentItem = ContentItem.fromJson(
        JSONObject().put("title", "Quality test $id").put("contentType", type)
            .put("infoLabels", JSONObject().put("tmdb_id", id).put("season", season).put("episode", episode))
            .apply {
                if (type == "episode") put("_app_series_parent", media("tvshow", id).toJson())
            },
    )

    @Test fun onlyKnownHdResolutionsHaveBadges() {
        assertNull(PosterQuality.label(0))
        assertNull(PosterQuality.label(576))
        assertEquals("HD", PosterQuality.label(720))
        assertEquals("FHD", PosterQuality.label(1080))
        assertEquals("4K", PosterQuality.label(2160))
        assertEquals(2160, PosterQuality.observedHeight(3840, 1600))
        assertEquals(1080, PosterQuality.observedHeight(1920, 800))
        assertEquals(0, PosterQuality.observedHeight(720, 576))
    }

    @Test fun episodeAndSeasonCoverageIsExact() {
        val episode = media("episode", 112, 2, 3)
        assertTrue(PosterQuality.covers(episode, 2, 3))
        assertFalse(PosterQuality.covers(episode, 1, 3))
        assertFalse(PosterQuality.covers(episode, 2, 4))
        assertFalse(PosterQuality.covers(media("season", 112, 2), 1, 3))
        assertTrue(PosterQuality.covers(media("tvshow", 112), 2, 3))
        assertFalse(PosterQuality.covers(media("tvshow", 112), 2, 0))
        assertFalse(PosterQuality.supports(episode.copy(isLive = true)))
        assertFalse(PosterQuality.supports(episode.copy(isEvent = true)))
    }

    @Test fun observedEpisodesContributeToTheSeriesButNotToOtherEpisodes() {
        val episode = media("episode", 113, 2, 3)
        PosterQuality.rememberPlayback(episode, 3840, 1600, 10_000)
        // A decoded SC standard stream must not advertise a premium/P2P badge.
        assertEquals(720, PosterQuality.rememberedHeight(episode, 11_000))
        assertEquals(720, PosterQuality.rememberedHeight(media("tvshow", 113), 11_000))
        assertEquals(0, PosterQuality.rememberedHeight(media("episode", 113, 2, 4), 11_000))
        assertEquals(0, PosterQuality.rememberedHeight(media("season", 113, 1), 11_000))
        assertEquals(0, PosterQuality.rememberedHeight(media("tvshow", 114), 11_000))
        assertEquals(0, PosterQuality.rememberedHeight(media("tvshow", 113), 4_000_000))
    }

    @Test fun sparseDexterHomeCardHasAStableIdentityAcrossDomainChanges() {
        fun home(host: String) = ContentItem.fromJson(JSONObject()
            .put("fulltitle", "Dexter: Resurrection").put("contentType", "tvshow")
            .put("channel", "streamingcommunity").put("url", "https://$host/it/titles/7654-dexter-resurrection"))
        val item = home("first.invalid")
        assertTrue(PosterQuality.supports(item))
        assertNull(SeriesBadgeIdentity.explicitId(item))
        assertEquals("sc:tv:7654", SeriesBadgeIdentity.aliasKey(item))
        assertEquals(SeriesBadgeIdentity.aliasKey(item), SeriesBadgeIdentity.aliasKey(home("second.invalid")))
        val episode = media("episode", 115, 2, 1)
        assertEquals("115", SeriesBadgeIdentity.explicitId(episode))
        PosterQuality.rememberPlayback(episode, 3840, 2160, 12_000)
        assertEquals(720, PosterQuality.rememberedSeriesHeight("115", null, 13_000))
        assertEquals(0, PosterQuality.rememberedSeriesHeight("115", 1, 13_000))
        assertEquals(0, PosterQuality.rememberedSeriesHeight("116", null, 13_000))
    }

    @Test fun explicitSeriesIdWinsOverEpisodeTmdbAndInvalidIdsAreIgnored() {
        val episode = media("episode", 117, 1, 1)
        val raw = episode.toJson()
        raw.getJSONObject("infoLabels").put("tmdb_id", "901")
        assertEquals("117", SeriesBadgeIdentity.explicitId(ContentItem.fromJson(raw)))
        raw.remove("_app_series_parent")
        raw.put("_app_series_tmdb_id", "117")
        assertEquals("117", SeriesBadgeIdentity.explicitId(ContentItem.fromJson(raw)))
        assertNull(SeriesBadgeIdentity.validId("null"))
    }
}
