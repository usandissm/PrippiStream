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
        if(data.optInt("version")==2) {
            val result=linkedMapOf<String,JSONObject>()
            for(i in 0 until raw.length()) {
                val r=raw.optJSONObject(i) ?: continue
                val episode=r.optInt("episode",-1);val ref=r.optString("ref")
                if(r.optString("type")!=type || r.optString("tmdb")!=id || r.optInt("season",-1)!=season ||
                    (if(type=="tv") episode !in 1..999 else episode!=0) ||
                    r.optInt("height") !in setOf(1080,2160) || !Regex("[0-9a-f]{32}").matches(ref))continue
                val row=JSONObject().put("type",type).put("tmdb",id).put("season",season)
                    .put("episode",episode).put("ref",ref).put("height",r.getInt("height"))
                    .put("magnet","prippivod:?key=$type:$id:$season:$episode:$ref")
                for(k in listOf("hdr","hevc","av1","dolby_vision","hdr10plus"))row.put(k,r.optBoolean(k))
                for(k in listOf("codec","dynamic_range"))row.put(k,r.optString(k).takeIf{Regex("[a-z0-9_]{1,16}").matches(it)}?:"unknown")
                result[ref]=row
            }
            return result.values.toList()
        }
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
