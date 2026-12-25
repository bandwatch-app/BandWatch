package com.bandwatch.signal.rf

import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.NetworkTech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarrierSiteClassifierTest {

    private fun attLteCell(
        enbId: Int,
        sectorId: Int,
        bandNum: Int = 2,
        plmn: String = "310-410"
    ) = CellSnapshot(
        tech = NetworkTech.LTE,
        role = CellConnectionRole.PRIMARY_SERVING,
        isRegistered = true,
        band = BandInfo(bandNum, "B$bandNum", "LTE", DuplexMode.FDD),
        enbId = enbId,
        sectorId = sectorId,
        plmn = plmn
    )

    @Test
    fun detectsAttIdasBySector() {
        val result = CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 241010, sectorId = 127)))
        assertEquals("ATT iDAS", result?.badge)
    }

    @Test
    fun detectsAttSmallCellBySectorAndEnbPattern() {
        val bySector = CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 26772, sectorId = 99)))
        assertEquals("ATT SC", bySector?.badge)

        val byEnb = CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 246753, sectorId = 1)))
        assertEquals("ATT SC", byEnb?.badge)

        val byLaa = CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 241010, sectorId = 1, bandNum = 46)))
        assertEquals("ATT SC", byLaa?.badge)
    }

    @Test
    fun detectsAttFemtoAndMetrocell() {
        val femto = CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 951234, sectorId = 1)))
        assertEquals("ATT Femto", femto?.badge)

        val metro = CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 1042100, sectorId = 1)))
        assertEquals("ATT Metro", metro?.badge)
    }

    @Test
    fun doesNotTagRegularAttMacroOrNonAttCarriers() {
        assertNull(CarrierSiteClassifier.classify("310-410", listOf(attLteCell(enbId = 241010, sectorId = 12))))
        assertNull(CarrierSiteClassifier.classify("311-480", listOf(attLteCell(enbId = 120264, sectorId = 99, plmn = "311-480"))))
        assertNull(CarrierSiteClassifier.classify("310-260", listOf(attLteCell(enbId = 246753, sectorId = 127, plmn = "310-260"))))
    }
}
