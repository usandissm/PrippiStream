package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class DownloadExportProgressTest {
    @Test fun neverResetsAtPhaseSwitchAndWaitsForAnEstimate() {
        val meter = DownloadExportProgress(0)
        assertNull(meter.update(1, 20, 10, 1000).remainingSeconds)
        assertEquals(20, meter.update(1, 20, 100, 8000).percentage)
        assertEquals(32L, meter.update(20, 84, 0, 8000).remainingSeconds)
        assertEquals(52, meter.update(20, 84, 50, 18000).percentage)
        assertEquals(52, meter.update(1, 20, 100, 18001).percentage)
        assertEquals(0L, meter.completed(100, 40000).remainingSeconds)
    }
}
