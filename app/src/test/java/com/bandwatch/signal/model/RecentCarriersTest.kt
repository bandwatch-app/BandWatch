package com.bandwatch.signal.model

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentCarriersTest {

    private val anchor = RadioChannel(NetworkTech.LTE, true, 2, 20_000, 1100)
    private val b66 = RadioChannel(NetworkTech.LTE, false, 66, 10_000, null)
    private val blankNr = RadioChannel(NetworkTech.NR, false, null, null, null)
    private val recent = RecentCarriers(keepMs = 1_000)

    private fun recentAt(nowMs: Long, channels: List<RadioChannel>, cellId: Long = 1): List<RadioChannel> {
        val cell = CellSnapshot(
            tech = NetworkTech.LTE,
            role = CellConnectionRole.PRIMARY_SERVING,
            isRegistered = true,
            cellId = cellId
        )
        return recent.addTo(CellularSnapshot(primaryCell = cell, channels = channels), nowMs).recentChannels
    }

    @Test
    fun droppedCarriersStayUntilTheyReturnOrExpire() {
        assertEquals(emptyList<RadioChannel>(), recentAt(0, listOf(anchor, b66, b66)))
        assertEquals(listOf(b66, b66), recentAt(500, listOf(anchor, blankNr)))
        assertEquals(listOf(b66), recentAt(600, listOf(anchor, b66)))
        // The blank 5G carrier can't be named, so it is never kept.
        assertEquals(listOf(b66), recentAt(1_500, listOf(anchor)))
        assertEquals(emptyList<RadioChannel>(), recentAt(1_700, listOf(anchor)))
    }

    @Test
    fun anotherCellStartsOver() {
        recentAt(0, listOf(anchor, b66))
        assertEquals(emptyList<RadioChannel>(), recentAt(1, listOf(anchor), cellId = 2))
    }

    @Test
    fun nothingIsShownWithoutAList() {
        recentAt(0, listOf(anchor, b66))
        assertEquals(emptyList<RadioChannel>(), recentAt(1, emptyList()))
    }
}
