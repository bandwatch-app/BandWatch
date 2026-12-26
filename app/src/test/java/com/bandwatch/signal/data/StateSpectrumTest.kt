package com.bandwatch.signal.data

import com.bandwatch.signal.rf.NetworkOwner
import com.bandwatch.signal.ui.searchUsCounties
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the county data that ships with the app. */
class StateSpectrumTest {

    private fun asset(path: String): String =
        listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path")).first { it.exists() }
            .inputStream().use { FccSpectrumRepository.readStreamAutoDecompress(it) }

    private fun state(fips: String) = StateSpectrum.parse(fips, asset("spectrum/$fips.json.gz"))!!
    private val index by lazy { FccSpectrumRepository.parseUsCountyIndexText(asset("us_county_index.tsv.gz")) }

    private fun List<SpectrumRow>.mhz(band: PhoneBand) = firstOrNull { it.band == band }?.dl ?: 0.0

    @Test
    fun everyCountyHasDataAndAlmostAllAreOnTheMap() {
        val states = index.map { it.fips.take(2) }.distinct()
        assertEquals(56, states.size)
        var mapped = 0
        for (fips in states) {
            val counties = state(fips).counties.keys
            assertEquals(fips, index.map { it.fips }.filter { it.startsWith(fips) }.toSet(), counties)
            val shapes = CountyShapesRepository.parse(fips, asset("county_shapes/$fips.tsv.gz"))!!
            shapes.counties.forEach { assertTrue(it.fips, it.fips in counties) }
            mapped += shapes.counties.size
        }
        assertEquals(3230, mapped)
    }

    @Test
    fun harrisCountyMatchesTheHandCheckedFigures() {
        val texas = state("48")
        val att = CarrierSpectrum.rows(texas, "48201", NetworkOwner.ATT)
        assertEquals(255.5, CarrierSpectrum.totals(att).sub6, 0.01)
        assertEquals(12.0, att.mhz(PhoneBand.B12), 0.01)
        assertEquals(10.0, att.mhz(PhoneBand.B14), 0.01)
        assertEquals(6.0, att.mhz(PhoneBand.B29), 0.01)
        val aws = att.first { it.band == PhoneBand.B66 }
        assertEquals("25 MHz", aws.mhzLabel)
        assertTrue(aws.details.contains("Includes 5 MHz leased from Verizon"))
        assertTrue(att.first { it.band == PhoneBand.B12 }.details.contains("Fits a 10 MHz LTE channel"))

        val verizon = CarrierSpectrum.rows(texas, "48201", NetworkOwner.VERIZON)
        assertEquals("11 MHz", verizon.first { it.band == PhoneBand.B13 }.mhzLabel)
        assertEquals(850.0, verizon.mhz(PhoneBand.N261), 0.01)
        assertEquals(1000.0, verizon.mhz(PhoneBand.N260), 0.01)
        assertTrue(verizon.none { it.band == PhoneBand.B14 })

        val tMobile = CarrierSpectrum.rows(texas, "48201", NetworkOwner.T_MOBILE)
        assertEquals(25.0, tMobile.mhz(PhoneBand.B71), 0.01) // 5 MHz of it leased from Comcast
        assertEquals(186.0, tMobile.mhz(PhoneBand.B41), 3.0)
    }

    @Test
    fun leasesAndBand29AreCountedOutsideTexas() {
        val others = index.map { it.fips.take(2) }.distinct().filter { it != "48" }.map(::state)
        val counties = others.flatMap { state -> state.counties.values.map { state to it } }
        fun share(test: (StateSpectrum, SpectrumCounty) -> Boolean) = counties.count { (s, c) -> test(s, c) } / counties.size.toDouble()

        assertTrue(share { _, county -> county.bands.values.any { band -> band.leases.any { it.to == "T-Mobile" } } } > 0.5)
        assertTrue(share { state, county -> CarrierSpectrum.rows(state, county.fips, NetworkOwner.ATT).mhz(PhoneBand.B29) > 0 } > 0.9)
    }

    @Test
    fun connecticutsOldAndNewCountiesAgree() {
        val connecticut = state("09")
        fun total(fips: String) = CarrierSpectrum.totals(CarrierSpectrum.rows(connecticut, fips, NetworkOwner.VERIZON)).sub6
        assertEquals(total("09003"), total("09110"), 0.01) // Hartford County and the Capitol region
        assertTrue(total("09003") > 150)
    }

    @Test
    fun rowsAreInFrequencyOrderAndMatchTheStateTotals() {
        val illinois = state("17")
        val totals = CarrierSpectrum.stateTotals(illinois)
        assertEquals(illinois.counties.keys, totals.keys)
        NetworkOwner.entries.forEach { owner ->
            val rows = CarrierSpectrum.rows(illinois, "17031", owner)
            assertEquals(rows.map { it.band }.sorted(), rows.map { it.band })
            assertEquals(rows.filter { it.band.tier != SpectrumTier.MMWAVE }.sumOf { it.dl }, totals["17031"]!![owner]!!.sub6, 0.01)
        }
    }

    @Test
    fun leasesAddToTheCarrierUsingThem() {
        val json = """{"meta":{"uls_date":"2026-12-20","bands":[{"key":"600","tdd":false},{"key":"700","tdd":false}]},
            "counties":[{"fips":"48001","name":"Anderson County","state":"TX","bands":{
            "600":{"holders":[{"who":"Verizon","dl":10.0,"ul":10.0,"blocks":"A, B","partial":false,"names":["Cellco"],
              "freq":[[617,627],[663,673]],"shared_with":[]}],
              "leases":[{"to":"T-Mobile","from":["Verizon"],"dl":5.0,"ul":5.0,"partial":true,"freq":[[617,622],[663,668]]}]},
            "700":{"holders":[{"who":"AT&T","dl":18.0,"ul":12.0,"blocks":"B, C, D","partial":false,"names":["AT&T"],
              "freq":[[704,722],[734,746]],"shared_with":[]}],"leases":[]}}}]}"""
        val state = StateSpectrum.parse("48", json)!!
        val leased = CarrierSpectrum.rows(state, "48001", NetworkOwner.T_MOBILE).single()
        assertEquals(5.0, leased.dl, 0.01)
        assertEquals("600 MHz • leased • part of county", leased.name)
        val lessor = CarrierSpectrum.rows(state, "48001", NetworkOwner.VERIZON).single()
        assertEquals(10.0, lessor.dl, 0.01)
        assertTrue(lessor.details.contains("Leases 5 MHz to T-Mobile"))

        val att = CarrierSpectrum.rows(state, "48001", NetworkOwner.ATT)
        assertEquals(listOf(PhoneBand.B12, PhoneBand.B14, PhoneBand.B29), att.map { it.band })
        assertTrue(att[0].details.contains("FCC blocks: B, C"))
        assertTrue(att[2].details.contains("FCC blocks: D"))
        assertEquals(6.0, att[2].dl, 0.01)
    }

    @Test
    fun outlinesFindTheCounty() {
        fun shapes(state: String) = CountyShapesRepository.parse(state, asset("county_shapes/$state.tsv.gz"))!!
        val states = listOf("48", "17", "24", "02").map(::shapes)
        fun countyAt(lon: Float, lat: Float) = CountyShapesRepository.countyAt(states, lon, lat)
        assertEquals("48201", countyAt(-95.3698f, 29.7604f)) // Houston
        assertEquals("48453", countyAt(-97.7431f, 30.2672f)) // Austin
        assertEquals("17031", countyAt(-87.65f, 41.85f)) // Chicago
        assertEquals("24510", countyAt(-76.61f, 39.30f)) // Baltimore city, inside a ring of Baltimore County
        assertEquals("02016", countyAt(-187.1f, 52.9f)) // Attu, past the 180th meridian
        assertNull(countyAt(-118.2437f, 34.0522f)) // Los Angeles isn't in these states
    }

    @Test
    fun amountsShowDownloadFirst() {
        assertEquals("18 MHz", SpectrumFormat.download(18.0, 12.0))
        assertEquals("12.5 MHz", SpectrumFormat.download(12.5, 12.5))
        assertEquals("UL only", SpectrumFormat.download(0.0, 15.0))
        assertEquals("Paired FDD: 5 MHz DL + 5 MHz UL (5×5)", SpectrumFormat.bothDirections(5.0, 5.0, tdd = false))
        assertEquals("Asymmetric FDD: 18 MHz DL + 12 MHz UL", SpectrumFormat.bothDirections(18.0, 12.0, tdd = false))
        assertEquals("Uplink only: 15 MHz UL", SpectrumFormat.bothDirections(0.0, 15.0, tdd = false))
        assertEquals("TDD (shared DL/UL): 160 MHz", SpectrumFormat.bothDirections(160.0, 0.0, tdd = true))
    }

    @Test
    fun searchFindsCountiesAndCities() {
        assertEquals(3247, index.size)
        fun search(query: String) = searchUsCounties(query, index).map { it.entry.fips }
        assertTrue(search("houston").containsAll(listOf("48201", "48225")))
        assertTrue(search("austin").containsAll(listOf("48453", "48015")))
        assertEquals("48339", search("montgomery").first())
    }

    @Test
    fun plainTextAssetsAreReadToo() {
        // Android's build tools unpack .gz assets.
        val plain = "48201\tHarris County\tTX\n48339\tMontgomery County\tTX\n"
        assertEquals(listOf("48201", "48339"), FccSpectrumRepository.parseUsCountyIndexStream(plain.byteInputStream()).map { it.fips })
    }
}
