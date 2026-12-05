package com.prippi.stream

import org.json.JSONArray
import org.json.JSONObject

/** Treat remote metadata as untrusted; never widen an episode from its label. */
object VodIndexPayload {
    fun parse(q:JSONObject,data:JSONObject,now:Long):List<JSONObject> {
        require(data.optString("mode")=="preventive" && !data.optBoolean("queued",true))
        if(!VodCachePolicy.usable(data.optLong("last_success"),now))return emptyList()
        val type=q.optString("type");val id=q.optString("tmdb");val season=q.optInt("season")
        require(VodCachePolicy.key(type,id,season)!=null)
        val raw=data.optJSONArray("releases") ?: return emptyList()
        require(raw.length()<=200)
        val rows=mutableListOf<ForumReleaseParser.Release>()
        for(i in 0 until raw.length()) {
            val r=raw.optJSONObject(i) ?: continue
            if(r.optString("type")!=type || r.optString("tmdb")!=id || r.optInt("season",-1)!=season)continue
            val links=JSONArray().put(JSONObject().put("label",r.optString("label")).put("url",r.optString("magnet")))
            rows+=ForumReleaseParser.parse(JSONObject().put("tmdb","https://www.themoviedb.org/$type/$id").put("links",links))
                .filter{it.season==season && it.episode==r.optInt("episode",-1) && it.height==r.optInt("height")}
        }
        return rows.distinctBy{Triple(TorrentSourcePolicy.sourceId(it.magnet),it.season,it.episode)}.map{it.toJson()}
    }
}
