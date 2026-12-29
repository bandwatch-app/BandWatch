package com.bandwatch.signal.root

import com.bandwatch.signal.model.ModemQosContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModemQosReadingTest {
    @Test
    fun parsesAggregateRatesInBothDirectionsForEpsAnd5gs() {
        val reading = ModemQosReading.parseReply(
            """
            +CGEQOSRDP: 1,8,,,,,1000000,75000
            +C5GQOSRDP: 1,9,100,200,300,400,5000000,100000,20
            """.trimIndent()
        )
        assertEquals(
            listOf(
                ModemQosContext(1, false, 8, 1_000_000, 75_000),
                ModemQosContext(1, true, 9, 5_000_000, 100_000)
            ),
            reading.contexts
        )
    }

    @Test
    fun bearerBitratesCannotPopulateMissingAggregateRates() {
        val reading = ModemQosReading.parseReply("+CGEQOSRDP: 2,1,100,200,300,400")
        assertEquals(ModemQosContext(2, false, 1, null, null), reading.contexts.single())
    }

    @Test
    fun keepsIndependentDirectionsAndIgnoresMalformedRows() {
        val reading = ModemQosReading.parseReply(
            """
            +CGEQOSRDP: missing,8,,,,,123,456
            +C5GQOSRDP: 3,9,,,,,2147483648,-1
            +C5GQOSRDP: 3,9,,,,,2147483648,-1
            """.trimIndent()
        )
        assertEquals(2_147_483_648L, reading.contexts.single().downlinkAmbrKbps)
        assertNull(reading.contexts.single().uplinkAmbrKbps)
    }
}
