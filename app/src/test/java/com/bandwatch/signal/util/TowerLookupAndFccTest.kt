package com.bandwatch.signal.util

import com.bandwatch.signal.data.FccSpectrumRepository
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.rf.NetworkOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class TowerLookupAndFccTest {

    @Test
    fun buildCellMapperUrl_preselectsCarrierAndCoords() {
        val url = TowerLookupHelper.buildCellMapperUrl(
            plmn = "311-480",
            tech = NetworkTech.LTE,
            location = GeoPoint(32.776700, -96.797000),
            preselectCarrier = true
        )
        assertEquals(
            "https://www.cellmapper.net/map?MCC=311&MNC=480&type=LTE&latitude=32.776700&longitude=-96.797000&zoom=15",
            url
        )
    }

    @Test
    fun buildCellMapperUrl_manualModeOmitsCarrierAndTech() {
        val url = TowerLookupHelper.buildCellMapperUrl(
            plmn = "310-410",
            tech = NetworkTech.NR,
            location = GeoPoint(34.052200, -118.243700),
            preselectCarrier = false
        )
        assertEquals(
            "https://www.cellmapper.net/map?latitude=34.052200&longitude=-118.243700&zoom=15",
            url
        )
    }

    @Test
    fun buildCellMapperUrl_fallsBackToBaseUrlWhenNoData() {
        val url = TowerLookupHelper.buildCellMapperUrl(
            plmn = null,
            tech = null,
            location = null,
            preselectCarrier = true
        )
        assertEquals("https://www.cellmapper.net/map", url)
    }

    @Test
    fun parseFccAreaJson_parsesCountyAndFips() {
        val sampleJson = """
            {
              "input": {"lat": 29.7604, "lon": -95.3698},
              "results": [
                {
                  "block_fips": "482011000001000",
                  "county_fips": "48201",
                  "county_name": "Harris",
                  "state_fips": "48",
                  "state_code": "TX",
                  "state_name": "Texas"
                }
              ]
            }
        """.trimIndent()

        val area = FccSpectrumRepository.parseFccAreaJson(sampleJson)
        assertNotNull(area)
        assertEquals("Harris County, TX", area!!.displayTitle)
        assertEquals("48201", area.countyFips)
        assertEquals("TX", area.stateCode)
    }

    @Test
    fun resellersShowTheNetworkOwner() {
        assertEquals("Verizon", NetworkOwner.displayName("311-480", "Visible"))
        assertEquals("AT&T", NetworkOwner.displayName("310-410", "cricket"))
        assertEquals("T-Mobile", NetworkOwner.displayName(null, "Metro by T-Mobile"))
        assertEquals("Rogers", NetworkOwner.displayName("302-720", "Rogers"))
    }

    @Test
    fun foreignNetworksAreRecognized() {
        assertTrue(NetworkOwner.isForeign("302-720"))
        assertTrue(NetworkOwner.isForeign("334-020"))
        assertFalse(NetworkOwner.isForeign("310-410"))
        assertFalse(NetworkOwner.isForeign("311-480"))
        assertFalse(NetworkOwner.isForeign(null))
    }

    @Test
    fun carrierLineShowsPhoneNameAndOwner() {
        val att = CellularSnapshot(operatorName = "AT&T", phoneCarrierName = "cricket", plmn = "310-410")
        assertEquals("cricket • AT&T 310-410", att.carrierLine)
        assertEquals("AT&T 310-410", att.copy(phoneCarrierName = "AT&T").carrierLine)
    }
}
