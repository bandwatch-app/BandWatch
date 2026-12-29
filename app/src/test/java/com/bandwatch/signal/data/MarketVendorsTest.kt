package com.bandwatch.signal.data

import com.bandwatch.signal.rf.NetworkOwner
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketVendorsTest {

    private fun asset(path: String) =
        listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path")).first { it.exists() }

    private val text = asset("market_vendors.tsv").readText()
    private val vendors = MarketVendors.parse(text)
    private val counties = asset("us_county_index.tsv.gz").inputStream().use { FccSpectrumRepository.parseUsCountyIndexStream(it) }

    @Test
    fun countiesOverrideTheirState() {
        assertEquals("Samsung", vendors.label("48201", NetworkOwner.VERIZON)) // Houston
        assertEquals("Ericsson", vendors.label("48201", NetworkOwner.ATT))
        assertEquals("Nokia", vendors.label("48201", NetworkOwner.T_MOBILE))
        assertEquals("Ericsson", vendors.label("48141", NetworkOwner.VERIZON)) // El Paso
        assertEquals("Samsung", vendors.label("47157", NetworkOwner.VERIZON)) // Memphis
        assertEquals("Ericsson", vendors.label("47037", NetworkOwner.VERIZON)) // Nashville
        assertEquals("Nokia", vendors.label("42003", NetworkOwner.T_MOBILE)) // Pittsburgh
        assertEquals("Ericsson", vendors.label("42101", NetworkOwner.T_MOBILE)) // Philadelphia
    }

    @Test
    fun swapsAndLocalReportsAreLabeled() {
        assertEquals("Nokia → Ericsson", vendors.label("32003", NetworkOwner.ATT)) // Las Vegas
        assertEquals("Ericsson", vendors.label("32031", NetworkOwner.ATT)) // Reno
        assertEquals("Nokia → Ericsson (local reports)", vendors.label("17163", NetworkOwner.ATT)) // East St. Louis
    }

    @Test
    fun verizonUsesSamsungAroundCincinnati() {
        // Lawrenceburg, Covington, Crittenden and Maysville
        listOf("18029", "21117", "21081", "21161").forEach {
            assertEquals("Samsung (local reports)", vendors.label(it, NetworkOwner.VERIZON))
        }
        assertEquals("Ericsson", vendors.label("21187", NetworkOwner.VERIZON)) // Owen County, farther south
    }

    @Test
    fun unknownMarketsShowNothing() {
        assertNull(vendors.label("02020", NetworkOwner.T_MOBILE)) // Alaska is partner service
        assertNull(vendors.label("72127", NetworkOwner.ATT))
        assertEquals("Nokia", vendors.label("72127", NetworkOwner.T_MOBILE)) // San Juan
        assertNull(vendors.label("48201", NetworkOwner.ECHOSTAR))
    }

    @Test
    fun everyCountyInTheStatesHasAVendor() {
        val missing = counties.filter { it.fips.take(2).toInt() <= 56 }.filter { county ->
            listOf(NetworkOwner.ATT, NetworkOwner.T_MOBILE, NetworkOwner.VERIZON).any { owner ->
                vendors.label(county.fips, owner) == null && !(county.fips.startsWith("02") && owner == NetworkOwner.T_MOBILE)
            }
        }
        assertTrue("$missing", counties.size > 3_000 && missing.isEmpty())
    }

    @Test
    fun fileUsesOnlyKnownCodesAndNames() {
        val codes = counties.map { it.fips }.toSet() + counties.map { it.fips.take(2) }
        val names = setOf("Ericsson", "Nokia", "Samsung", "Nokia>Ericsson", "-")
        val rows = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        assertEquals(rows.size, rows.map { it[0] }.toSet().size)
        rows.forEach { row ->
            assertTrue("$row", row[0] in codes && row.subList(1, 4).all { it.removeSuffix("?") in names })
        }
    }
}
