package com.prippi.stream

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ForumReleaseParserTest {
    private fun page(label:String,tmdb:String="https://www.themoviedb.org/tv/123")=JSONObject()
        .put("tmdb",tmdb).put("links",JSONArray().put(JSONObject().put("label",label)
            .put("url","magnet:?xt=urn:btih:"+"a".repeat(40))))
    @Test fun extractsExactEpisodeAndDeclaredQuality() {
        val r=ForumReleaseParser.parse(page("Example.S02E04.2160p.ITA.ENG.DV.HDR.H.265.mkv")).single()
        assertEquals("123",r.tmdb);assertEquals(2,r.season);assertEquals(4,r.episode)
        assertEquals(2160,r.height);assertTrue(r.hevc);assertTrue(r.hdr)
    }
    @Test fun rejectsAmbiguousSeasonPacksAndForeignAudio() {
        assertTrue(ForumReleaseParser.parse(page("Example.S02.2160p.ITA.mkv")).isEmpty())
        assertTrue(ForumReleaseParser.parse(page("Example.S02E01E02.2160p.ITA.mkv")).isEmpty())
        assertTrue(ForumReleaseParser.parse(page("Example.S02E01.2160p.ENG.mkv")).isEmpty())
    }
    @Test fun rejectsLowResolutionAndMissingIdentity() {
        assertTrue(ForumReleaseParser.parse(page("Example.S02E01.720p.ITA.mkv")).isEmpty())
        assertTrue(ForumReleaseParser.parse(page("Example.1080p.ITA.mkv","")).isEmpty())
    }
    @Test fun acceptsMovieWithNoEpisodeNumber() {
        assertEquals("movie",ForumReleaseParser.parse(page("Example.1080p.ITA.mkv","https://www.themoviedb.org/movie/9")).single().type)
    }
    @Test fun expandsExplicitRangeWithSameTorrentButExactPlaybackTargets() {
        val items=ForumReleaseParser.parse(page("Example.S02E01-04.1080p.ITA.ENG.H.265"))
        assertEquals(listOf(1,2,3,4),items.map{it.episode})
        assertTrue(items.last().playbackUri().endsWith("&prippi_s=2&prippi_e=4"))
    }
    @Test fun rejectsMalformedHashBeforeOfferingTheSource() {
        val p=page("Example.S02E01.1080p.ITA.mkv")
        p.getJSONArray("links").getJSONObject(0).put("url","magnet:?xt=urn:btih:not-valid")
        assertTrue(ForumReleaseParser.parse(p).isEmpty())
    }
    @Test fun strictIdentityAndDistinctDynamicRange() {
        assertTrue(ForumReleaseParser.parse(page("Film.1080p.ITA.H264","https://evil.test/themoviedb.org/movie/9")).isEmpty())
        val dv=ForumReleaseParser.parse(page("Example.S02E01.2160p.ITA.Dolby.Vision.HEVC")).single()
        assertTrue(dv.dolbyVision);assertEquals("dolby_vision",dv.dynamicRange);assertEquals("hevc",dv.codec)
        val plus=ForumReleaseParser.parse(page("Example.S02E01.2160p.ITA.HDR10+.HEVC")).single()
        assertTrue(plus.hdr10plus);assertEquals("hdr10plus",plus.dynamicRange)
        assertTrue(ForumReleaseParser.parse(page("Example.S02E01.2160p.1080p.ITA.H264")).isEmpty())
        assertTrue(ForumReleaseParser.parse(page("Example.S02E01.2160p.ITA.SDR.HDR")).isEmpty())
    }
}
