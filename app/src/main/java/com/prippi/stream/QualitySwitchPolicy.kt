package com.prippi.stream

/** Transaction state independent from Media3: no CW identity or content URL rewrite. */
internal class QualitySwitchPolicy(
    val previous:List<PlaybackRequest>,val previousIndex:Int,val targets:List<PlaybackRequest>,val snapshot:Snapshot,
    val descending:Boolean=false,
) {
    data class Snapshot(val positionMs:Long,val durationMs:Long,val playWhenReady:Boolean,
        val volume:Float=1f,val speed:Float=1f,val pitch:Float=1f,
        val tracks:MediaTrackPreferences=MediaTrackPreferences(),val subtitlesUserChanged:Boolean=false)
    enum class Failure { NEXT_TARGET, RESTORE_PREVIOUS, EXHAUSTED }
    enum class Phase { RESOLVING, BUFFERING }
    var phase=Phase.RESOLVING
    var exhausted=false
    var restoring=false;private set
    var durationWarningShown=false
    fun requestStandardRestore(){restoring=true;exhausted=false}
    fun failure(index:Int,candidateCount:Int=if(restoring)1 else targets.size):Failure {
        if(index+1<candidateCount)return Failure.NEXT_TARGET
        if(restoring || descending){exhausted=true;return Failure.EXHAUSTED}
        restoring=true;return Failure.RESTORE_PREVIOUS
    }
    companion object {
        fun resolveBudgetMs()=85_000L // bootstrap may legitimately require 3x20s.
        fun mediaBudgetMs(manifest:String)=if(manifest=="torrent")90_000L else 45_000L
        fun needsFreshSource(request:PlaybackRequest,channel:String)=request.manifest!="torrent" &&
            (channel=="streamingcommunity" || request.server.startsWith("streamingcommunity") || request.bootstrapUrl.isNotBlank())
    }
    fun positionFor(durationMs:Long)=snapshot.positionMs.coerceAtLeast(0).let{position->
        if(durationMs>0)position.coerceAtMost((durationMs-1000).coerceAtLeast(0)) else position
    }
    fun durationDiffers(durationMs:Long)=snapshot.durationMs>0 && durationMs>0 && kotlin.math.abs(snapshot.durationMs-durationMs)>30_000
    init {require(previousIndex in previous.indices && targets.isNotEmpty())}
}
