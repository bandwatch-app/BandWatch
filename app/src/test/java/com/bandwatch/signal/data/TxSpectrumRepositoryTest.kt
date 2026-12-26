package com.bandwatch.signal.data

import com.bandwatch.signal.rf.NetworkOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class TxSpectrumRepositoryTest {

    companion object {
        private lateinit var dataset: TxSpectrumDataset

        @JvmStatic
        @BeforeClass
        fun loadBundledAsset() {
            val candidates = listOf(
                File("src/main/assets/spectrum_tx.json.gz"),
                File("app/src/main/assets/spectrum_tx.json.gz")
            )
            val assetFile = candidates.firstOrNull { it.exists() }
                ?: error("Could not locate bundled spectrum_tx.json.gz from ${File(".").absolutePath}")
            dataset = assetFile.inputStream().use { TxSpectrumRepository.parseGzipStream(it) }
                ?: error("Failed to parse spectrum_tx.json.gz")
        }
    }

    @Test
    fun datasetLoadsAll254TexasCountiesAndOutlines() {
        assertEquals("2026-11-15", dataset.ulsDate)
        assertEquals(12, dataset.bands.size)
        assertEquals(254, dataset.counties.size)
        assertEquals(254, dataset.outlines.size)
        assertEquals("600", dataset.bands.first().key)
        assertEquals("mmw", dataset.bands.last().key)
    }

    @Test
    fun splits700MHzIntoLteBands() {
        val subBands = TxSpectrumRepository.splitIntoSubBands("700", dataset.countiesByFips["48201"]!!.bands["700"]!!.holders)
            .associate { it.label to it.holders.associateBy { holder -> holder.who } }

        val att12 = subBands["Band 12 / 17"]!!["AT&T"]!!
        assertEquals(12.0, att12.dl, 0.01)
        assertEquals(12.0, att12.ul, 0.01)
        assertEquals("B, C", att12.blocks)
        assertEquals("Fits a 10 MHz LTE channel", att12.note)
        assertEquals(6.0, subBands["Band 12 / 17"]!!["T-Mobile"]!!.dl, 0.01)

        assertEquals(setOf("Verizon"), subBands["Band 13"]!!.keys)
        assertEquals(11.0, subBands["Band 13"]!!["Verizon"]!!.dl, 0.01)

        val att14 = subBands["Band 14"]!!["AT&T"]!!
        assertEquals(10.0, att14.dl, 0.01)
        assertEquals(20.0, att14.eff, 0.01)

        val att29 = subBands["Band 29 (downlink only)"]!!["AT&T"]!!
        assertEquals(6.0, att29.dl, 0.01)
        assertEquals(0.0, att29.ul, 0.01)
        assertEquals("D", att29.blocks)
    }

    @Test
    fun splitsMmWaveIntoNrBands() {
        val subBands = TxSpectrumRepository.splitIntoSubBands("mmw", dataset.countiesByFips["48201"]!!.bands["mmw"]!!.holders)
            .associate { it.label to it.holders.associate { holder -> holder.who to holder.dl } }

        assertEquals(850.0, subBands["n261 (28 GHz)"]!!["Verizon"]!!, 0.01)
        assertEquals(1000.0, subBands["n260 (37 / 39 GHz)"]!!["Verizon"]!!, 0.01)
        assertEquals(1200.0, subBands["n260 (37 / 39 GHz)"]!!["AT&T"]!!, 0.01)
        assertEquals(700.0, subBands["n258 (24 GHz)"]!!["T-Mobile"]!!, 0.01)
        assertEquals(500.0, subBands["n262 (47 GHz)"]!!["T-Mobile"]!!, 0.01)
    }

    @Test
    fun splittingKeepsEveryLicensedMegahertzInAllCounties() {
        dataset.counties.forEach { county ->
            listOf("700", "mmw").forEach { key ->
                val holders = county.bands[key]?.holders.orEmpty()
                val split = TxSpectrumRepository.splitIntoSubBands(key, holders)
                    .filter { it.label != "Band 14" }
                    .flatMap { it.holders }
                val name = "${county.name} $key"
                assertEquals(name, holders.sumOf { it.dl }, split.sumOf { it.dl }, 0.01)
                assertEquals(name, holders.sumOf { it.ul }, split.sumOf { it.ul }, 0.01)
                assertEquals(name, holders.sumOf { it.eff }, split.sumOf { it.eff }, 0.01)
            }
        }
    }

    @Test
    fun countsFiberTowerLicensesForAtt() {
        dataset.counties.forEach { county ->
            assertFalse(county.name, county.bands.values.any { band -> band.holders.any { "FiberTower" in it.who } })
        }
        val wcs = dataset.countiesByFips["48201"]!!.bands["wcs"]!!.holders.first { it.who == "AT&T" }
        assertEquals("10×10", TxSpectrumRepository.formatBandwidth(wcs.dl, wcs.ul, tdd = false))
    }

    @Test
    fun harrisCountyMatchesRequiredVerificationFigures() {
        val harris = dataset.countiesByFips["48201"]
        assertNotNull(harris)
        harris!!
        assertEquals("Harris", harris.name)
        assertEquals(3400578, harris.pop2000)

        // Sub-6 totals counted for company using it (default)
        assertEquals(417.9, harris.mhzFor("T-Mobile", TxBandGroup.ALL, TxLeaseAttribution.OPERATOR), 0.05)
        // AT&T: 325 MHz of its own licenses plus 20 MHz of FirstNet Band 14, which its customers use
        assertEquals(345.0, harris.mhzFor("AT&T", TxBandGroup.ALL, TxLeaseAttribution.OPERATOR), 0.05)
        assertEquals(85.0, harris.mhzFor("AT&T", TxBandGroup.LOW, TxLeaseAttribution.OPERATOR), 0.05)
        assertEquals(297.0, harris.mhzFor("Verizon", TxBandGroup.ALL, TxLeaseAttribution.OPERATOR), 0.05)

        // Sub-6 totals change when switched to license holder
        assertEquals(325.0, harris.mhzFor("AT&T", TxBandGroup.ALL, TxLeaseAttribution.HOLDER), 0.05)
        assertEquals(20.0, harris.mhzFor("FirstNet", TxBandGroup.LOW, TxLeaseAttribution.HOLDER), 0.05)
        assertEquals(339.9, harris.mhzFor("T-Mobile", TxBandGroup.ALL, TxLeaseAttribution.HOLDER), 0.05)
        assertEquals(62.0, harris.mhzFor("T-Mobile", TxBandGroup.LOW, TxLeaseAttribution.OPERATOR), 0.05)
        assertEquals(52.0, harris.mhzFor("T-Mobile", TxBandGroup.LOW, TxLeaseAttribution.HOLDER), 0.05)

        // 600 MHz: T-Mobile 20x20, AT&T 5x5, Comcast 5x5 (leased to T-Mobile), Bluewater 5x5
        val band600 = harris.bands["600"]!!
        val h600 = band600.holders.associateBy { it.who }
        assertEquals("20×20", TxSpectrumRepository.formatBandwidth(h600["T-Mobile"]!!.dl, h600["T-Mobile"]!!.ul, tdd = false))
        assertEquals("5×5", TxSpectrumRepository.formatBandwidth(h600["AT&T"]!!.dl, h600["AT&T"]!!.ul, tdd = false))
        assertEquals("5×5", TxSpectrumRepository.formatBandwidth(h600["Comcast"]!!.dl, h600["Comcast"]!!.ul, tdd = false))
        assertEquals("5×5", TxSpectrumRepository.formatBandwidth(h600["Bluewater Wireless II, L.P."]!!.dl, h600["Bluewater Wireless II, L.P."]!!.ul, tdd = false))
        assertTrue(band600.leases.any { it.to == "T-Mobile" && "Comcast" in it.from && it.dl == 5.0 && it.ul == 5.0 })

        // 700 MHz: AT&T 18 down + 12 up, EchoStar 6 down only
        val band700 = harris.bands["700"]!!
        val h700 = band700.holders.associateBy { it.who }
        assertEquals("18 down + 12 up", TxSpectrumRepository.formatBandwidth(h700["AT&T"]!!.dl, h700["AT&T"]!!.ul, tdd = false))
        assertEquals("11×11", TxSpectrumRepository.formatBandwidth(h700["Verizon"]!!.dl, h700["Verizon"]!!.ul, tdd = false))
        assertEquals("6 down only", TxSpectrumRepository.formatBandwidth(h700["EchoStar"]!!.dl, h700["EchoStar"]!!.ul, tdd = false))

        // 850 MHz: Verizon 12.5x12.5, AT&T 12.5x12.5
        val band850 = harris.bands["850"]!!
        val h850 = band850.holders.associateBy { it.who }
        assertEquals("12.5×12.5", TxSpectrumRepository.formatBandwidth(h850["Verizon"]!!.dl, h850["Verizon"]!!.ul, tdd = false))
        assertEquals("12.5×12.5", TxSpectrumRepository.formatBandwidth(h850["AT&T"]!!.dl, h850["AT&T"]!!.ul, tdd = false))

        // 2.5 GHz marked approx
        assertTrue(harris.bands["25"]!!.approx)
        assertFalse(band600.approx)
    }

    @Test
    fun pointInPolygonResolvesMajorTexasCountiesAndRejectsOutOfState() {
        assertEquals("48201", dataset.findCountyAt(-95.3698f, 29.7604f)?.fips) // Houston -> Harris
        assertEquals("48453", dataset.findCountyAt(-97.7431f, 30.2672f)?.fips) // Austin -> Travis
        assertEquals("48113", dataset.findCountyAt(-96.7970f, 32.7767f)?.fips) // Dallas -> Dallas
        assertNull(dataset.findCountyAt(-118.2437f, 34.0522f)) // Los Angeles -> null
    }

    @Test
    fun downlinkOnlyFormatterHidesUploadMhzAndDrilldownPreservesFullSplit() {
        // AT&T 600 MHz (5x5): main row shows "5 MHz" (not "5×5"), drill-down shows full pair
        assertEquals("5 MHz", TxSpectrumRepository.formatDownlinkBandwidth(5.0, 5.0, tdd = false))
        assertEquals(
            "Paired FDD: 5 MHz DL + 5 MHz UL (5×5)",
            TxSpectrumRepository.formatDuplexDrilldown(5.0, 5.0, tdd = false)
        )

        // AT&T 700 MHz (18 down + 12 up): main row shows "18 MHz"
        assertEquals("18 MHz", TxSpectrumRepository.formatDownlinkBandwidth(18.0, 12.0, tdd = false))
        assertEquals(
            "Asymmetric FDD: 18 MHz DL + 12 MHz UL",
            TxSpectrumRepository.formatDuplexDrilldown(18.0, 12.0, tdd = false)
        )

        // Uplink-only AWS-3 block: main row shows "UL only", drill-down shows 15 MHz UL
        assertEquals("UL only", TxSpectrumRepository.formatDownlinkBandwidth(0.0, 15.0, tdd = false))
        assertEquals(
            "Uplink only: 15 MHz UL",
            TxSpectrumRepository.formatDuplexDrilldown(0.0, 15.0, tdd = false)
        )

        // TDD band
        assertEquals("160 MHz", TxSpectrumRepository.formatDownlinkBandwidth(160.0, 0.0, tdd = true))
        assertEquals(
            "TDD (shared DL/UL): 160 MHz",
            TxSpectrumRepository.formatDuplexDrilldown(160.0, 0.0, tdd = true)
        )

        // Non-TX FCC paired labels strip "+UL" for main row and preserve drill-down
        val (dl, detail) = FccSpectrumRepository.formatDownlinkAndDetail("11+11 MHz", "FDD", 22.0)
        assertEquals("11 MHz", dl)
        assertEquals("Paired FDD: 11 MHz DL + 11 MHz UL (11×11, 22 MHz total)", detail)
    }

    @Test
    fun nationwideUsCountyIndexAndNonTexasBundledStatesWork() {
        val indexCandidates = listOf(
            File("src/main/assets/us_county_index.tsv.gz"),
            File("app/src/main/assets/us_county_index.tsv.gz")
        )
        val indexFile = indexCandidates.firstOrNull { it.exists() }
            ?: error("Could not locate us_county_index.tsv.gz")
        val index = indexFile.inputStream().use { FccSpectrumRepository.parseUsCountyIndexStream(it) }
        assertEquals(3247, index.size)
        assertTrue(index.any { it.fips == "48201" && it.stateCode == "TX" })
        assertTrue(index.any { it.fips == "06037" && it.stateCode == "CA" })
        assertTrue(index.any { it.fips == "17031" && it.stateCode == "IL" })
        assertTrue(index.any { it.fips == "36061" && it.stateCode == "NY" })

        // Verify real non-TX state file (California 06.json.gz -> Los Angeles County 06037)
        val caCandidates = listOf(
            File("src/main/assets/fcc_counties/06.json.gz"),
            File("app/src/main/assets/fcc_counties/06.json.gz")
        )
        val caFile = caCandidates.firstOrNull { it.exists() }
            ?: error("Could not locate fcc_counties/06.json.gz")
        val caJson = java.util.zip.GZIPInputStream(caFile.inputStream()).bufferedReader().use { it.readText() }
        val la = FccSpectrumRepository.parseStateDatasetJson(caJson)!!.counties["06037"]
        assertNotNull(la)
        val vzw = la!!.first { it.carrierKey == "verizon" }
        val b13 = vzw.bands.first { it.bandKey == "B13" }
        assertEquals("11 MHz", b13.downlinkMhzLabel)
        assertTrue(b13.duplexDetailLabel!!.contains("11×11"))
        val b5 = vzw.bands.first { it.bandKey == "B5_n5" }
        assertEquals("12.5 MHz", b5.downlinkMhzLabel)

        // Verify readStreamAutoDecompress handles plain UTF-8 (what Android AAPT2 unpacks in APKs)
        val plainTsv = "48201\tHarris County\tTX\n48339\tMontgomery County\tTX\n"
        val plainParsed = FccSpectrumRepository.parseUsCountyIndexStream(plainTsv.byteInputStream())
        assertEquals(2, plainParsed.size)
        assertEquals("48339", plainParsed[1].fips)

        // Verify Houston, Austin, and Montgomery searches all resolve expected counties
        val houstonMatches = com.bandwatch.signal.ui.searchUsCounties("houston", index, dataset)
        assertTrue(houstonMatches.any { it.entry.fips == "48201" }) // Harris County (Houston)
        assertTrue(houstonMatches.any { it.entry.fips == "48225" }) // Houston County, TX

        val austinMatches = com.bandwatch.signal.ui.searchUsCounties("austin", index, dataset)
        assertTrue(austinMatches.any { it.entry.fips == "48453" }) // Travis County (Austin)
        assertTrue(austinMatches.any { it.entry.fips == "48015" }) // Austin County, TX

        val montgomeryMatches = com.bandwatch.signal.ui.searchUsCounties("montgomery", index, dataset)
        assertEquals("48339", montgomeryMatches.first().entry.fips) // Montgomery County, TX ranked first

        // Verify Harris County Verizon AWS (B66) is 20 MHz DL (not 40) and T-Mobile 2.5 GHz is 118 + 68 leased = 186 MHz
        val harris = dataset.countiesByFips["48201"]!!
        val vzwAws = harris.bands["aws"]!!.holders.first { it.who == "Verizon" }
        assertEquals("20 MHz", TxSpectrumRepository.formatDownlinkBandwidth(vzwAws.dl, vzwAws.ul, tdd = false))
        val tm25 = harris.bands["25"]!!.holders.first { it.who == "T-Mobile" }
        val tm25Lease = harris.bands["25"]!!.leases.first { it.to == "T-Mobile" }
        assertEquals(118.0, tm25.dl, 0.5)
        assertEquals(68.0, tm25Lease.dl, 0.5)
    }

    @Test
    fun countyRowsShowOnlyOneCarrier() {
        val harris = dataset.countiesByFips["48201"]!!
        fun rows(owner: NetworkOwner) = CarrierSpectrum.fromTexas(harris, dataset.bands, owner)

        val att = rows(NetworkOwner.ATT)
        assertEquals(
            listOf("B71 / n71", "B12 / B17", "B14", "B29", "B5 / n5", "B2 / B25 / n25", "B66 / n66", "B30", "n77", "n77", "n260"),
            att.map { it.band }
        )
        // 20 MHz of its own AWS and 5 MHz leased from Verizon
        val aws = att.first { it.band == "B66 / n66" }
        assertEquals("25 MHz", aws.mhzLabel)
        assertTrue(aws.details.contains("Includes 5 MHz leased from Verizon"))
        assertEquals(255.5, CarrierSpectrum.totalMhz(att), 0.01)

        assertEquals(186.0, rows(NetworkOwner.T_MOBILE).first { it.band == "B41 / n41" }.mhz, 0.5)
        assertEquals("11 MHz", rows(NetworkOwner.VERIZON).first { it.band == "B13" }.mhzLabel)
        assertTrue(rows(NetworkOwner.VERIZON).none { it.band == "B14" })
    }

    @Test
    fun nationalRowsAreInFrequencyOrder() {
        val file = listOf(File("src/main/assets/fcc_counties/17.json.gz"), File("app/src/main/assets/fcc_counties/17.json.gz"))
            .first { it.exists() }
        val json = file.inputStream().use { FccSpectrumRepository.readStreamAutoDecompress(it) }
        val cook = FccSpectrumRepository.parseStateDatasetJson(json)!!.counties["17031"]!!
        val att = CarrierSpectrum.fromNational(cook.first { it.carrierKey == "att" })
        assertEquals("B71 / n71", att.first().band)
        assertEquals("600 MHz", att.first().name)
        assertEquals(5.0, att.first().mhz, 0.01)
        assertEquals(SpectrumTier.MMWAVE, att.last().tier)
        assertEquals(att.map { it.tier.ordinal }.sorted(), att.map { it.tier.ordinal })
    }

    private fun asset(path: String): String =
        listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path")).first { it.exists() }
            .inputStream().use { FccSpectrumRepository.readStreamAutoDecompress(it) }

    @Test
    fun everyStateHasAMapWithDataForEachCounty() {
        val index = FccSpectrumRepository.parseUsCountyIndexText(asset("us_county_index.tsv.gz")).map { it.fips }.toSet()
        val states = index.map { it.take(2) }.toSet()
        assertEquals(56, states.size)
        var counties = 0
        for (state in states) {
            val shapes = CountyShapesRepository.parse(state, asset("county_shapes/$state.tsv.gz"))!!
            val data = FccSpectrumRepository.parseStateDatasetJson(asset("fcc_counties/$state.json.gz"))!!.counties.keys
            for (county in shapes.counties) {
                assertTrue(county.fips, county.fips in index && county.fips in data)
            }
            counties += shapes.counties.size
        }
        assertEquals(3230, counties)
    }

    @Test
    fun mapFindsTheCountyUnderATap() {
        fun countyAt(state: String, lon: Float, lat: Float) =
            CountyShapesRepository.parse(state, asset("county_shapes/$state.tsv.gz"))!!.countyAt(lon, lat)?.fips
        assertEquals("48201", countyAt("48", -95.37f, 29.76f)) // Houston
        assertEquals("17031", countyAt("17", -87.65f, 41.85f)) // Chicago
        assertEquals("24510", countyAt("24", -76.61f, 39.30f)) // Baltimore city, inside a ring of Baltimore County
        assertEquals("02016", countyAt("02", -187.1f, 52.9f)) // Attu, past the 180th meridian
        assertNull(countyAt("17", -95.37f, 29.76f))
    }

    @Test
    fun stateTotalsMatchTheCountyScreen() {
        val texas = FccSpectrumUiState.Loaded(
            county = null, coordinates = null, activeCarrierKey = "att", activeOperatorName = "AT&T", plmn = "310-410",
            carriers = emptyList(), datasetUpdatedDate = null, datasetSource = null,
            txDataset = dataset, initialTxFips = "48201"
        )
        val totals = CarrierSpectrum.stateTotals(texas)
        assertEquals(254, totals.size)
        assertEquals(255.5, totals["48201"]!![NetworkOwner.ATT]!!.sub6, 0.01)

        val counties = FccSpectrumRepository.parseStateDatasetJson(asset("fcc_counties/17.json.gz"))!!.counties
        val illinois = texas.copy(initialTxFips = null, stateCounties = counties, carriers = counties["17031"]!!)
        val cook = CarrierSpectrum.stateTotals(illinois)["17031"]!!
        NetworkOwner.entries.forEach {
            assertEquals(CarrierSpectrum.totalMhz(CarrierSpectrum.rows(illinois, it)), cook[it]!!.sub6, 0.01)
        }
    }
}
