package com.prippi.stream

internal object OfflineVodPolicy {
    const val PREFIX = "vod-local-"
    const val MAX_BYTES = 64L * 1024 * 1024 * 1024
    const val MAX_SUBTITLE_BYTES = 2L * 1024 * 1024
    private val forcedTokens = setOf("forced", "forzati", "forzato", "forzate", "forzata")
    private val italianTokens = setOf("it", "ita", "italiano", "italian")
    private val englishTokens = setOf("en", "eng", "inglese", "english")
    private val nameSeparator = Regex("[^a-z0-9]+")
    data class Member(val index:Int,val path:String,val bytes:Long)
    data class Subtitle(val language:String,val forced:Boolean)
    data class Selection(val video:Member,val subtitles:List<Member>) {
        val totalBytes get()=video.bytes+subtitles.sumOf{it.bytes}
    }

    fun safePath(path:String):Boolean = path.length in 1..1024 && !path.contains(':') &&
        !path.contains('\\') && path.split('/').all{it.isNotBlank() && it!="." && it!=".." && it.none{c->c<' '}}

    fun select(members:List<Member>,season:Int,episode:Int):Selection? {
        if(members.isEmpty() || members.size>5000 || members.any{!safePath(it.path)})return null
        val video=members.filter{it.bytes in 1..MAX_BYTES && TorrentStreamPolicy.isVideo(it.path) &&
            (episode<=0 || TorrentStreamPolicy.episodeMatches(it.path,season,episode))}.singleOrNull() ?: return null
        val stem=video.path.substringAfterLast('/').substringBeforeLast('.')
        val subs=members.filter{m->
            val name=m.path.substringAfterLast('/')
            val base=name.substringBeforeLast('.')
            m.bytes in 1..MAX_SUBTITLE_BYTES && name.substringAfterLast('.',"").lowercase() in setOf("srt","vtt","ass","ssa") &&
                (base.equals(stem,true) || base.startsWith("$stem.",true) || episode>0 && TorrentStreamPolicy.episodeMatches(m.path,season,episode))
        }.take(12)
        return Selection(video,subs)
    }
    fun subtitle(fileName:String):Subtitle {
        val tokens=fileName.substringBeforeLast('.').lowercase().split(nameSeparator).toSet()
        val italian=tokens.any{it in italianTokens}
        val english=tokens.any{it in englishTokens}
        val language=when {
            italian && !english->"it"
            english && !italian->"en"
            else->"und"
        }
        return Subtitle(language,tokens.any{it in forcedTokens})
    }

    fun fits(remaining:Long,free:Long):Boolean=
        remaining in 0..(MAX_BYTES+12*MAX_SUBTITLE_BYTES) && free>=remaining+TorrentStreamPolicy.FREE_RESERVE_BYTES
    fun progress(done:Long,total:Long):Float=if(total<=0)0f else (100.0*done.coerceAtLeast(0)/total).toFloat().coerceIn(0f,99.9f)
    fun etaSeconds(done:Long,total:Long,speed:Long):Long? =
        if(total>done && done>=0 && speed>0)1+(total-done-1)/speed else null

    fun alternatives(item:ContentItem):List<AlternativeQualityPolicy.Choice> =
        AlternativeQualityPolicy.choices(null,ExperimentalTorrentAccess.manualCandidates(item).filter{it.manifest=="torrent"})
}
