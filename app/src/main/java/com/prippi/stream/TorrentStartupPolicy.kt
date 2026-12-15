package com.prippi.stream

/**
 * Decides how long a P2P source may take to show its first frame, from what it is doing:
 * - no data at all: [FIRST_DATA_MS], then the next source;
 * - data arriving: wait, showing an estimate, up to [CAP_MS] per source;
 * - data that stopped arriving for [STALL_MS]: next source;
 * - estimate clearly beyond the cap once [FIRST_DATA_MS] is over: next source.
 * Data arriving in the last seconds of the first window is enough to keep waiting.
 * Only active time counts (a paused or backgrounded player is not charged).
 * Slowness after the first frame is handled by [TorrentAutoQuality], not here.
 */
internal class TorrentStartupPolicy(startMs: Long) {
    enum class Verdict { WAIT, NO_DATA, STALLED, TOO_SLOW, CAP }

    /** [etaSeconds] is shown as "Avvio tra ~N s"; otherwise [remainingSeconds] is a countdown. */
    data class State(val verdict: Verdict, val etaSeconds: Long?, val remainingSeconds: Long)

    private var previousMs = startMs
    private var previouslyActive = false
    var elapsedMs = 0L
        private set
    private var baseBytes: Long? = null
    private var received = 0L
    private var lastProgressMs: Long? = null
    private var speed = 0
    private var startupBytes: Long? = null

    fun sample(status: TorrentPlaybackRuntime.Status) {
        speed = status.bytesPerSecond ?: 0
        status.startupBytes?.let { startupBytes = it }
        val total = status.downloadedBytes ?: return
        val base = baseBytes ?: total.also { baseBytes = it }
        val now = total - base
        if (now > received) {
            received = now
            lastProgressMs = elapsedMs
        } else if (speed > 0 && received > 0) {
            // Rate is averaged by libtorrent: a positive rate means payload is still flowing.
            lastProgressMs = elapsedMs
        }
    }

    fun tick(nowMs: Long, active: Boolean): State {
        if (active && previouslyActive) elapsedMs += (nowMs - previousMs).coerceAtLeast(0)
        previousMs = nowMs
        previouslyActive = active
        val progress = lastProgressMs
        if (elapsedMs >= CAP_MS) return State(Verdict.CAP, null, 0)
        if (progress == null) {
            val left = FIRST_DATA_MS - elapsedMs
            return State(if (left <= 0) Verdict.NO_DATA else Verdict.WAIT, null, seconds(left))
        }
        val idle = elapsedMs - progress
        if (idle >= STALL_MS) return State(Verdict.STALLED, null, 0)
        val eta = estimateSeconds()
        if (eta != null && elapsedMs >= FIRST_DATA_MS && elapsedMs + eta * 1000 > CAP_MS) {
            return State(Verdict.TOO_SLOW, eta, 0)
        }
        val left = minOf(CAP_MS - elapsedMs, STALL_MS - idle)
        return State(Verdict.WAIT, eta, seconds(left))
    }

    private fun estimateSeconds(): Long? {
        val needed = startupBytes ?: return null
        if (speed <= 0) return null
        val missing = needed - received
        // Past the estimate the player is still opening the file: show the countdown, not "~1 s".
        if (missing <= 0) return null
        return (missing + speed - 1) / speed
    }

    private fun seconds(ms: Long) = (ms.coerceAtLeast(0) + 999) / 1000

    companion object {
        const val FIRST_DATA_MS = 30_000L
        const val STALL_MS = 25_000L
        const val CAP_MS = 80_000L
    }
}
