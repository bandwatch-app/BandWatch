package com.bandwatch.signal.service

import com.bandwatch.signal.data.CellInfoParser
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.NetworkTech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusTextTest {
    private val lte = CellSnapshot(
        tech = NetworkTech.LTE,
        role = CellConnectionRole.PRIMARY_SERVING,
        isRegistered = true,
        band = BandInfo(66, "B66", "AWS-3", DuplexMode.FDD, 2170.0),
        frequencyMhz = 2170.0,
        enbId = 100_000,
        sectorId = 8,
        rsrpDbm = -102
    )
    private val nr = CellSnapshot(
        tech = NetworkTech.NR,
        role = CellConnectionRole.SECONDARY_SERVING,
        isRegistered = false,
        band = BandInfo(77, "n77", "3.45 GHz DoD", DuplexMode.TDD, 3495.36),
        frequencyMhz = 3495.36,
        rsrpDbm = -105
    )
    private val onLte = CellularSnapshot(operatorName = "AT&T", mode = ConnectionMode.LTE, primaryCell = lte)

    @Test
    fun towerIdFollowsTheFrequency() {
        assertEquals("AT&T • 2.17 GHz • eNB 100000", StatusText.body(onLte, showTowerId = true))
        assertFalse(StatusText.body(onLte, showTowerId = false).contains("eNB"))
    }

    @Test
    fun nsaShowsThe4gTower() {
        val nsa = onLte.copy(mode = ConnectionMode.NR_NSA, secondaryCells = listOf(nr))
        val hidden = onLte.copy(mode = ConnectionMode.NR_NSA, modemHidNrCellInNsa = true)
        assertEquals("AT&T • 3.495 GHz • eNB 100000 • LTE B66 (-102 dBm)", StatusText.body(nsa, showTowerId = true))
        assertTrue(StatusText.body(hidden, showTowerId = true).endsWith("eNB 100000 • 5G NSA"))
    }

    @Test
    fun saShowsTheGnb() {
        val sa = CellularSnapshot(
            operatorName = "Verizon",
            mode = ConnectionMode.NR_SA,
            primaryCell = nr.copy(role = CellConnectionRole.PRIMARY_SERVING, gnbId = 2_100_123)
        )
        assertEquals("Verizon • 3.495 GHz • gNB 2100123", StatusText.body(sa, showTowerId = true))
    }

    @Test
    fun gnbLengthDependsOnTheCarrier() {
        assertEquals(2_100_123L, CellInfoParser.gnbIdOf((2_100_123L shl 14) or 5, "311-480"))
        assertEquals(2_100_123L, CellInfoParser.gnbIdOf((2_100_123L shl 12) or 5, "310-260"))
        assertEquals(2_100_123L, CellInfoParser.gnbIdOf((2_100_123L shl 12) or 5, null))
    }

    @Test
    fun privacyModeHidesTowerIdsUnlessAllowed() {
        assertTrue(AppSettings().showsTowerIds)
        assertFalse(AppSettings(privacyMode = true).showsTowerIds)
        assertTrue(AppSettings(privacyMode = true, towerIdsInPrivacyMode = true).showsTowerIds)
    }
}
