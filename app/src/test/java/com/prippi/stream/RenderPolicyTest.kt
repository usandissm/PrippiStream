package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class RenderPolicyTest {
    @Test fun verticalNavigationSkipsEmptyRowsAndStopsAtEdges() {
        val content = ContentItem("test","","","","","","","","{}","","","",0,"",0.0,0,0)
        val rows = listOf(HomeRow("1","",listOf(content)),HomeRow("2","",emptyList()),HomeRow("3","",listOf(content)))
        assertEquals(2, adjacentRow(rows,0,1))
        assertEquals(0, adjacentRow(rows,2,-1))
        assertNull(adjacentRow(rows,0,-1))
        assertNull(adjacentRow(rows,2,1))
        assertNull(adjacentRow(rows,1,0))
    }

    @Test fun memoryBoundaries() {
        val tv = DeviceProfile(FormFactor.TELEVISION, InputMode.DPAD, PerformanceTier.STANDARD)
        assertEquals(48, imageBudgetMb(1024, tv))
        assertEquals(16, imageBudgetMb(256, tv.copy(performanceTier=PerformanceTier.LOW)))
        assertEquals(8, imageBudgetMb(128, tv.copy(performanceTier=PerformanceTier.LOW)))
    }

    @Test fun translatesLabels() {
        assertEquals("Serie TV", displayMediaType("Tvshow"))
        assertEquals("Film", displayMediaType("movie"))
        assertEquals("Anime", displayMediaType("anime"))
    }
}
