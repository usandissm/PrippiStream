package com.prippi.stream

/** Declared caps are not a measurement of decoded video resolution. */
object AlternativeQualityPolicy {
    data class Choice(val height:Int,val range:String,val sources:List<PlaybackRequest>) {
        val title:String get()=when{height>=2160->"4K · 2160p";height>=1080->"Full HD · 1080p";height>=720->"HD · 720p";else->"${height}p"}
        val rangeLabel:String get()=when(range){"sdr"->"SDR";"hdr10"->"HDR10";"hdr10plus"->"HDR10+";"dolby_vision"->"Dolby Vision";"hdr"->"HDR";else->"Gamma non indicata"}
        val detail:String get()=listOf(rangeLabel,sources.map{when(it.videoCodec){"hevc"->"HEVC";"avc"->"H.264";"av1"->"AV1";else->""}}.filter{it.isNotBlank()}.distinct().joinToString(" / ")).filter{it.isNotBlank()}.joinToString(" · ")
    }
    fun standardHeight(request:PlaybackRequest?):Int = request?.maxVideoHeight?.takeIf{it>0}
        ?: Regex("(2160|1080|720|480|360)p",RegexOption.IGNORE_CASE)
            .find(request?.label.orEmpty())?.groupValues?.get(1)?.toInt() ?: 0

    fun alternatives(standard:PlaybackRequest?,found:List<PlaybackRequest>):List<PlaybackRequest> {
        return choices(standard,found).map{it.sources.first()}
    }
    fun choices(standard:PlaybackRequest?,found:List<PlaybackRequest>):List<Choice> {
        val height=standardHeight(standard)
        val ranges=listOf("sdr","unknown","hdr10","hdr10plus","dolby_vision","hdr")
        return found.filter{it.maxVideoHeight in setOf(1080,2160) && (height==0 || it.maxVideoHeight>height)}
            .groupBy{it.maxVideoHeight to it.dynamicRange.takeIf{r->r in ranges}.orEmpty().ifBlank{"unknown"}}
            .map{(key,sources)->Choice(key.first,key.second,sources.distinctBy{TorrentSourcePolicy.sourceId(it.url) ?: it.url})}
            .sortedWith(compareByDescending<Choice>{it.height}.thenBy{ranges.indexOf(it.range)})
    }
    fun nominalHeight(width:Int,height:Int)=when{width>=3800->2160;width>=1900->1080;width>=1260->720;else->height}
    fun menuKey(height:Int,range:String)=height to (if(range in setOf("unknown","sdr"))"base" else range)
    fun qualityOrder(heights: List<Int>): List<Int> =
        heights.indices.sortedByDescending { heights[it] }
    fun sourceRows(choices: List<Choice>): List<Choice> =
        choices.flatMap { choice -> choice.sources.map { choice.copy(sources=listOf(it)) }.ifEmpty { listOf(choice) } }
    fun unified(remote:List<Choice>,native:List<Choice>):List<Choice> =
        (native+remote).distinctBy{menuKey(it.height,it.range)}.sortedWith(compareByDescending<Choice>{it.height}.thenBy{when(it.range){"sdr","unknown"->0;"hdr10"->1;"hdr10plus"->2;"dolby_vision"->3;else->4}})
}
