package com.bandwatch.signal.data

import com.bandwatch.signal.model.SimSlotInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class SimCellSelectorTest {

    private val simA = SimSlotInfo(1, 0, "SIM 1", "Verizon", isDefaultData = true)
    private val simB = SimSlotInfo(2, 1, "SIM 2", "AT&T", isDefaultData = false)
    private val both = listOf(simA, simB)

    @Test
    fun autoModeFollowsTheDataSimWhenItSwitches() {
        assertEquals(1, SimCellSelector.resolveTargetSubId(null, 1, both))
        assertEquals(2, SimCellSelector.resolveTargetSubId(null, 2, both))
    }

    @Test
    fun pinnedSimWinsOverTheDataSim() {
        assertEquals(2, SimCellSelector.resolveTargetSubId(2, 1, both))
    }

    @Test
    fun removedPinnedSimFallsBackToTheDataSim() {
        assertEquals(1, SimCellSelector.resolveTargetSubId(2, 1, listOf(simA)))
    }

    @Test
    fun unknownDataSimFallsBackToDefaultThenFirstSlot() {
        assertEquals(1, SimCellSelector.resolveTargetSubId(null, -1, listOf(simB, simA)))
        assertEquals(2, SimCellSelector.resolveTargetSubId(null, -1, listOf(simB)))
    }

    @Test
    fun noSimGivesInvalidId() {
        assertEquals(-1, SimCellSelector.resolveTargetSubId(null, -1, emptyList()))
    }
}
