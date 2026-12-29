package com.bandwatch.signal.root

import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.RadioChannel
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.model.withFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModemBandReadingTest {
    @Test
    fun readsLteAnchorAndNsaBandWithTheCorrectRoles() {
        assertEquals(
            listOf(
                RadioChannel(NetworkTech.LTE, true, 3, 20_000, 1650),
                RadioChannel(NetworkTech.NR, false, 41, null, 519630)
            ),
            ModemBandReading.parse(
                listOf(
                    """+QENG: "servingcell","NOCONN" """,
                    """+QENG: "LTE","FDD",001,01,ABCDE,41,1650,3,5,5,AA,-95""",
                    """+QENG: "NR5G-NSA",001,01,328,-85,24,-11,519630,41,6,30"""
                )
            )
        )
    }

    @Test
    fun readsStandaloneWhenRegisteredAndRejectsUnregisteredOrInconsistentBands() {
        val line = """+QENG: "servingcell","CONNECT","NR5G-SA","TDD",001,01,ABCDE,109,AA,627264,78,12"""
        assertEquals(
            listOf(RadioChannel(NetworkTech.NR, true, 78, null, 627264)),
            ModemBandReading.parse(listOf(line))
        )
        assertEquals(emptyList<RadioChannel>(), ModemBandReading.parse(listOf(line.replace("CONNECT", "LIMSRV"))))
        assertEquals(emptyList<RadioChannel>(), ModemBandReading.parse(listOf(line.replace(",78,", ",41,"))))
    }

    @Test
    fun preservesOtherAndroidCarriersWithoutReusingThePreviousPrimaryWidth() {
        val stale = RadioChannel(NetworkTech.LTE, true, 3, 20_000, 1650)
        val secondary = RadioChannel(NetworkTech.LTE, false, 7, 20_000, 3000)
        val primary = RadioChannel(NetworkTech.LTE, true, 3, null, 1700)
        val result = RadioDetails(modemChannels = listOf(primary))
            .withFallback(RadioDetails(channels = listOf(stale, secondary)))
        assertEquals(listOf(primary, secondary), result.channels)
    }

    @Test
    fun mapsPortsByUniqueSubscriberIdentityInsteadOfPortOrder() {
        val first = "001010000000001"
        val second = "001010000000002"
        assertEquals(7, ModemAtPort.matchSubscription(mapOf(42 to first, 7 to second), second))
        assertNull(ModemAtPort.matchSubscription(mapOf(42 to first), second))
        assertNull(ModemAtPort.matchSubscription(mapOf(42 to first, 7 to first), first))
    }
}
