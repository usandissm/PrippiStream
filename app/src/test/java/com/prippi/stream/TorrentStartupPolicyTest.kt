package com.prippi.stream

import com.prippi.stream.TorrentPlaybackRuntime.Phase
import com.prippi.stream.TorrentPlaybackRuntime.Status
import com.prippi.stream.TorrentStartupPolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentStartupPolicyTest {
    private val mib = 1024L * 1024
    private fun transfer(total: Long, speed: Int, startup: Long = 24 * mib) =
        Status(Phase.TRANSFER, speed, 5, total, startup)

    /** Advances active time second by second, feeding [feed] before each tick. */
    private fun run(policy: TorrentStartupPolicy, from: Int, to: Int, feed: (Int) -> Status?): TorrentStartupPolicy.State {
        var state = policy.tick(from * 1000L, true)
        for (s in from + 1..to) {
            feed(s)?.let(policy::sample)
            state = policy.tick(s * 1000L, true)
            if (state.verdict != Verdict.WAIT) return state
        }
        return state
    }

    @Test fun noDataSwitchesAfterThirtySeconds() {
        val p = TorrentStartupPolicy(0)
        assertEquals(Verdict.WAIT, run(p, 0, 29) { Status(Phase.TRANSFER, 0, 0, 0, 24 * mib) }.verdict)
        assertEquals(Verdict.NO_DATA, run(p, 29, 31) { Status(Phase.TRANSFER, 0, 0, 0, 24 * mib) }.verdict)
    }

    @Test fun dataArrivingInLastSecondsKeepsWaiting() {
        val p = TorrentStartupPolicy(0)
        run(p, 0, 27) { Status(Phase.TRANSFER, 0, 0, 0, 24 * mib) }
        // 28 s: data starts; 512 kB/s for 24 MB means ~45 s more: within the 80 s cap.
        val state = run(p, 27, 40) { s -> transfer((s - 27) * 512L * 1024, 512 * 1024) }
        assertEquals(Verdict.WAIT, state.verdict)
        assertEquals(true, (state.etaSeconds ?: 0) in 1..45)
    }

    @Test fun estimateBeyondCapSwitchesOnlyAfterFirstWindow() {
        val p = TorrentStartupPolicy(0)
        // 64 kB/s for 24 MB: ~6 minutes. Not judged before 30 s, switched right after.
        assertEquals(Verdict.WAIT, run(p, 0, 29) { s -> transfer(s * 64L * 1024, 64 * 1024) }.verdict)
        assertEquals(Verdict.TOO_SLOW, run(p, 29, 31) { s -> transfer(s * 64L * 1024, 64 * 1024) }.verdict)
    }

    @Test fun stalledDownloadSwitchesAfterTwentyFiveSeconds() {
        val p = TorrentStartupPolicy(0)
        run(p, 0, 5) { s -> transfer(s * mib, 1_000_000) }
        val state = run(p, 5, 40) { Status(Phase.TRANSFER, 0, 3, 5 * mib, 24 * mib) }
        assertEquals(Verdict.STALLED, state.verdict)
        // Last payload seen at 4 s: switch 25 s later, well before the 80 s cap.
        assertEquals(29_000L, p.elapsedMs)
    }

    @Test fun steadySlowSourceStopsAtCap() {
        val p = TorrentStartupPolicy(0)
        // Fast enough for the estimate, but the player never opens: hard cap at 80 s.
        val state = run(p, 0, 120) { s -> transfer(s * 200L * 1024, 200 * 1024, startup = 8 * mib) }
        assertEquals(Verdict.CAP, state.verdict)
        assertEquals(80_000L, p.elapsedMs)
    }

    @Test fun estimateIsHiddenOnceStartupBytesArrived() {
        val p = TorrentStartupPolicy(0)
        val state = run(p, 0, 10) { s -> transfer(s * 4 * mib, 4_000_000) }
        assertEquals(Verdict.WAIT, state.verdict)
        assertNull(state.etaSeconds)
    }

    @Test fun pausedTimeIsNotCharged() {
        val p = TorrentStartupPolicy(0)
        p.tick(0, true)
        p.tick(10_000, true)
        p.tick(100_000, false)
        assertEquals(Verdict.WAIT, p.tick(110_000, true).verdict)
        assertEquals(10_000L, p.elapsedMs)
    }

    @Test fun startupEstimateBounds() {
        assertNull(TorrentStreamPolicy.startupBytes(0))
        assertEquals(8 * mib, TorrentStreamPolicy.startupBytes(256 * 1024))
        assertEquals(48 * mib, TorrentStreamPolicy.startupBytes(16 * mib))
        assertEquals(64 * mib, TorrentStreamPolicy.startupBytes(32 * mib))
    }
}
