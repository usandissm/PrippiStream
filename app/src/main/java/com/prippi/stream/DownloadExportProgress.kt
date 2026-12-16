package com.prippi.stream

/** Work units span the entire export. Progress never resets when a phase changes. */
internal class DownloadExportProgress(private val startedMs: Long) {
    private var highWater = 0
    data class Sample(val percentage: Int, val remainingSeconds: Long?)

    fun update(start: Int, end: Int, phasePercent: Int, nowMs: Long): Sample {
        return completed(start + ((end - start) * phasePercent.coerceIn(0, 100) / 100), nowMs)
    }

    fun completed(percent: Int, nowMs: Long): Sample {
        highWater = maxOf(highWater, percent.coerceIn(0, 100))
        val elapsed = (nowMs - startedMs).coerceAtLeast(0)
        val remaining = when {
            highWater >= 100 -> 0L
            highWater < 5 || elapsed < 3_000 -> null
            else -> ((elapsed * (100L - highWater) / highWater + 999) / 1000).coerceAtLeast(1L)
        }
        return Sample(highWater, remaining)
    }
}

internal fun exportEta(seconds: Long?): String = when {
    seconds == null -> "Stima in calcolo"
    seconds == 0L -> "Completato"
    seconds < 60L -> "Circa ${seconds}s rimanenti"
    else -> "Circa ${seconds / 60}m ${seconds % 60}s rimanenti"
}
