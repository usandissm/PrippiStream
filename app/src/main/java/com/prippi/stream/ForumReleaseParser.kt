package com.prippi.stream

import org.json.JSONArray
import org.json.JSONObject

/** Metadata only. Neither authenticates, thanks, nor starts a torrent. */
object ForumReleaseParser {
    data class Release(val tmdb: String,val type: String,val season: Int,val episode: Int,
                       val height: Int,val label: String,val magnet: String,val hevc: Boolean,
                       val av1: Boolean,val hdr: Boolean,val codec:String="unknown",val dynamicRange:String="unknown",
                       val dolbyVision:Boolean=false,val hdr10plus:Boolean=false) {
        fun toJson()=JSONObject().put("tmdb",tmdb).put("type",type).put("season",season)
            .put("episode",episode).put("height",height).put("label",label).put("magnet",magnet)
            .put("hevc",hevc).put("av1",av1).put("hdr",hdr).put("codec",codec)
            .put("source_id",TorrentSourcePolicy.sourceId(magnet)).put("dynamic_range",dynamicRange)
            .put("dolby_vision",dolbyVision).put("hdr10plus",hdr10plus)
            .put("verification","declared").put("availability","unknown")
        fun playbackUri()=if(type=="tv")"$magnet&prippi_s=$season&prippi_e=$episode" else magnet
    }

    fun parse(page: JSONObject): List<Release> {
        val url=runCatching{java.net.URI(page.optString("tmdb"))}.getOrNull() ?: return emptyList()
        if(url.scheme !in setOf("http","https") || url.host !in setOf("www.themoviedb.org","themoviedb.org") || url.userInfo!=null)return emptyList()
        val tmdb=Regex("/(movie|tv)/([1-9][0-9]{0,9})(?:[-/].*)?").matchEntire(url.path.orEmpty()) ?: return emptyList()
        val links=page.optJSONArray("links") ?: JSONArray()
        return (0 until links.length()).mapNotNull { i ->
            val link=links.optJSONObject(i) ?: return@mapNotNull null
            val label=link.optString("label")
            val magnet=link.optString("url")
            if(TorrentSourcePolicy.sourceId(magnet)==null || label.any{it<' '})return@mapNotNull null
            if(!Regex("(?:^|[^a-z])(?:ita|italian|italiano)(?:[^a-z]|$)",RegexOption.IGNORE_CASE)
                    .containsMatchIn(label)) return@mapNotNull null
            val episodes=Regex("(?<![a-z0-9])S(\\d{1,2})E(\\d{1,3})(?!\\d)",RegexOption.IGNORE_CASE).findAll(label).toList()
            if(episodes.size>1)return@mapNotNull null
            val ep=episodes.singleOrNull()
            if(tmdb.groupValues[1]=="tv" && ep==null)return@mapNotNull null
            if(tmdb.groupValues[1]=="movie" && ep!=null)return@mapNotNull null
            if(ep!=null && (ep.groupValues[1].toInt()<1 || ep.groupValues[2].toInt()<1))return@mapNotNull null
            val tail=ep?.let { label.substring(it.range.last+1) }.orEmpty()
            if(Regex("^E\\d",RegexOption.IGNORE_CASE).containsMatchIn(tail))return@mapNotNull null
            val rangeEnd=Regex("^[-_]E?(\\d{1,3})(?!\\d)",RegexOption.IGNORE_CASE)
                .find(tail)?.groupValues?.get(1)?.toInt()
            val firstEpisode=ep?.groupValues?.get(2)?.toInt()?:0
            if(rangeEnd!=null && (rangeEnd<firstEpisode || rangeEnd-firstEpisode>100))return@mapNotNull null
            val heights=Regex("(?<![0-9])(2160|1080)p(?![0-9])",RegexOption.IGNORE_CASE).findAll(label).map{it.groupValues[1].toInt()}.toSet()
            val height=heights.singleOrNull() ?: return@mapNotNull null
            fun has(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE).containsMatchIn(label)
            val hevc=has("(?<![a-z0-9])(?:HEVC|H[ .]?265|x265)(?![0-9])")
            val av1=has("(?<![a-z0-9])AV1(?![a-z0-9])")
            val avc=has("(?<![a-z0-9])(?:AVC|H[ .]?264|x264)(?![0-9])")
            if(listOf(hevc,av1,avc).count{it}>1)return@mapNotNull null
            val dv=has("(?<![a-z0-9])(?:DV|DOVI|Dolby[ ._-]*Vision)(?![a-z0-9])")
            val plus=has("HDR10(?:\\+|Plus)")
            val hdr10=has("HDR10(?!\\+|Plus)")
            val hdr=dv || plus || hdr10 || has("(?<![a-z0-9])HDR(?![a-z0-9])")
            val sdr=has("(?<![a-z0-9])SDR(?![a-z0-9])")
            if(hdr && sdr)return@mapNotNull null
            (firstEpisode..(rangeEnd?:firstEpisode)).map { episode ->
            Release(tmdb.groupValues[2],tmdb.groupValues[1],ep?.groupValues?.get(1)?.toInt()?:0,
                episode,height,label.take(500),magnet,
                hevc,av1,hdr,if(hevc)"hevc" else if(av1)"av1" else if(avc)"avc" else "unknown",
                if(dv)"dolby_vision" else if(plus)"hdr10plus" else if(hdr10)"hdr10" else if(hdr)"hdr" else if(sdr)"sdr" else "unknown",dv,plus)
            }
        }.flatten().groupBy { Triple(TorrentSourcePolicy.sourceId(it.magnet),it.season,it.episode) }
            .values.map{items->items.minBy{it.height}}
    }
}
