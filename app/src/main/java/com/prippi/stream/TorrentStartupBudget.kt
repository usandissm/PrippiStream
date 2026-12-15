package com.prippi.stream

/** Monotonic, active-only startup budget. A pause/background gap is not charged. */
class TorrentStartupBudget(startMs:Long, private val limitMs:Long=45_000L) {
    private var previousMs=startMs
    private var previouslyActive=false
    var elapsedMs=0L
        private set
    val remainingSeconds: Long get() = ((limitMs-elapsedMs).coerceAtLeast(0)+999)/1000
    fun tick(nowMs:Long,active:Boolean):Boolean {
        if(active && previouslyActive)elapsedMs+=(nowMs-previousMs).coerceAtLeast(0)
        previousMs=nowMs
        previouslyActive=active
        return elapsedMs>=limitMs
    }
}
