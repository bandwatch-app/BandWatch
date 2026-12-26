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
    fun parseCountyDatasetJson_parsesRealPerCountyHoldingsAndPrioritizesActiveCarrier() {
        val stateJson = """
            {
              "v": 1,
              "updated": "2026-12-25",
              "source": "FCC ULS Weekly Bulk Licenses",
              "stateFips": "48",
              "counties": {
                "48201": {
                  "n": "Harris County",
                  "s": "TX",
                  "c": {
                    "att": {
                      "sub6": 265.0,
                      "mmw": 800.0,
                      "bands": [
                        {"k": "n77_CBand", "b": "n77 (3.7 GHz C-Band)", "d": "TDD", "m": 80.0, "l": "80 MHz", "mk": ["PEA006"], "cs": ["WRNE100"]}
                      ]
                    },
                    "verizon": {
                      "sub6": 277.0,
                      "mmw": 800.0,
                      "bands": [
                        {"k": "B13", "b": "B13 (700 Upper C)", "d": "FDD", "m": 22.0, "l": "11+11 MHz", "mk": ["REA005"], "cs": ["WQJQ689"]},
                        {"k": "n77_CBand", "b": "n77 (3.7 GHz C-Band)", "d": "TDD", "m": 160.0, "l": "160 MHz", "mk": ["PEA006"], "cs": ["WRNE721"]}
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = FccSpectrumRepository.parseCountyDatasetJson(
            json = stateJson,
            countyFips = "48201",
            preferredCarrierKey = "verizon"
        )
        assertNotNull(parsed)
        assertEquals("2026-12-25", parsed!!.updated)
        assertEquals(2, parsed.carriers.size)
        // Active carrier (verizon) must be ordered first
        assertEquals("verizon", parsed.carriers[0].carrierKey)
        assertEquals(277.0, parsed.carriers[0].sub6Mhz, 0.01)
        assertEquals("160 MHz", parsed.carriers[0].bands[1].mhzLabel)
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

    @Test
    fun detectCarrierKey_identifiesMajorUsCarriers() {
        assertEquals("verizon", FccSpectrumRepository.detectCarrierKey("311-480", "Visible"))
        assertEquals("att", FccSpectrumRepository.detectCarrierKey("310-410", "Cricket"))
        assertEquals("tmobile", FccSpectrumRepository.detectCarrierKey("310-260", "T-Mobile"))
        assertEquals("dish", FccSpectrumRepository.detectCarrierKey("313-340", "Boost"))
    }
}
