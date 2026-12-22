package com.prippi.stream

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VodIndexCacheTest {
    @Test fun v2StoresOnlyHandlesAndBindsEachEpisode() {
        val source=row().put("ref","d".repeat(32))
        val result=VodIndexPayload.parse(query(),payload(JSONArray().put(source)).put("version",2),now).single()
        assertFalse(result.toString().contains("btih"))
        assertFalse(result.has("label"))
        val ref=result.getString("magnet")
        assertEquals("ref:"+"d".repeat(32),TorrentSourcePolicy.sourceId(ref+"&prippi_s=2&prippi_e=3"))
        assertNull(TorrentSourcePolicy.sourceId(ref+"&tr=bad"))
        val restored=VodIndexPayload.parse(query(),payload(JSONArray().put(result)).put("version",2),now)
        assertEquals(ref,restored.single().getString("magnet"))
    }
    private val now=1_000_000L
    private fun query()=JSONObject().put("type","tv").put("tmdb","123").put("season",2)
    private fun row(ep:Int=3)=JSONObject().put("type","tv").put("tmdb","123").put("season",2).put("episode",ep)
        .put("height",2160).put("label","Title.S02E03-04.2160p.ITA.HEVC").put("magnet","magnet:?xt=urn:btih:"+"a".repeat(40))
    private fun payload(rows:JSONArray)=JSONObject().put("mode","preventive").put("queued",false).put("last_success",now).put("releases",rows)
    @Test fun exactIdentityKeysAreSeasonScoped() {
        assertEquals("tv:123:2",VodCachePolicy.key("tv","123",2))
        assertNotEquals(VodCachePolicy.key("tv","123",2),VodCachePolicy.key("tv","123",3))
        assertNull(VodCachePolicy.key("movie","123",2));assertNull(VodCachePolicy.key("tv","",2))
    }
    @Test fun cacheHasBoundedFreshnessAndNegativeCaching() {
        assertFalse(VodCachePolicy.needsRefresh(now,true,now+1000))
        assertTrue(VodCachePolicy.needsRefresh(now,true,now+VodCachePolicy.FRESH_MS))
        assertFalse(VodCachePolicy.needsRefresh(now,false,now+1000))
        assertTrue(VodCachePolicy.needsRefresh(now,false,now+VodCachePolicy.MISS_MS))
        assertTrue(VodCachePolicy.usable(now,now+VodCachePolicy.MAX_AGE_MS))
        assertFalse(VodCachePolicy.usable(now,now+VodCachePolicy.MAX_AGE_MS+1))
        assertFalse(VodCachePolicy.usable(now,now-1))
    }
    @Test fun remoteEpisodeNeverExpandsBeyondPublishedCoverage() {
        val rows=VodIndexPayload.parse(query(),payload(JSONArray().put(row())),now)
        assertEquals(listOf(3),rows.map{it.getInt("episode")})
        val two=VodIndexPayload.parse(query(),payload(JSONArray().put(row()).put(row(4))),now)
        assertEquals(listOf(3,4),two.map{it.getInt("episode")})
    }
    @Test fun foreignIdsSeasonsAndContradictoryQualityAreDropped() {
        for(r in listOf(row().put("tmdb","456"),row().put("season",3),row().put("height",1080),row(8)))
            assertTrue(VodIndexPayload.parse(query(),payload(JSONArray().put(r)),now).isEmpty())
    }
    @Test fun persistentRoundTripAndTrackerDedupRetainValidatedRows() {
        val input=payload(JSONArray().put(row()).put(row().put("magnet",row().getString("magnet")+"&dn=other")))
        val first=VodIndexPayload.parse(query(),input,now)
        val restored=VodIndexPayload.parse(query(),payload(JSONArray(JSONArray(first).toString())),now)
        assertEquals(1,restored.size);assertEquals("declared",restored.single().getString("verification"))
    }
    @Test(expected=IllegalArgumentException::class) fun nonPreventiveResponseIsNotCached() {
        VodIndexPayload.parse(query(),payload(JSONArray()).put("mode","search"),now)
    }
    @Test fun oldMetadataOrUnindexedTitleReturnNoAlternative() {
        assertTrue(VodIndexPayload.parse(query(),payload(JSONArray().put(row())).put("last_success",1),VodCachePolicy.MAX_AGE_MS+100).isEmpty())
        assertTrue(VodIndexPayload.parse(query(),payload(JSONArray()).put("last_success",0),now).isEmpty())
    }
}
