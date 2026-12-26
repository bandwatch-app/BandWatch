package com.bandwatch.signal.rf

import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class RfBandLookupTest {

    @Test
    fun resolveLteBand66FromEarfcn() {
        val (band, all) = RfBandLookup.resolveLte(earfcn = 66786)
        assertNotNull(band)
        assertEquals(66, band!!.number)
        assertEquals("B66", band.label)
        assertEquals(DuplexMode.FDD, band.duplex)
        assertEquals(2145.0, band.frequencyMhz!!, 0.1)
        assertEquals(1, all.size)
    }

    @Test
    fun resolveLteBand2AndBand12AndBand41() {
        val (b2, _) = RfBandLookup.resolveLte(earfcn = 900)
        assertEquals("B2", b2?.label)
        assertEquals(1960.0, b2?.frequencyMhz!!, 0.1)

        val (b12, _) = RfBandLookup.resolveLte(earfcn = 5110)
        assertEquals("B12", b12?.label)
        assertEquals(739.0, b12?.frequencyMhz!!, 0.1)

        val (b41, _) = RfBandLookup.resolveLte(earfcn = 40620)
        assertEquals("B41", b41?.label)
        assertEquals(DuplexMode.TDD, b41?.duplex)
        assertEquals(2593.0, b41?.frequencyMhz!!, 0.1)
    }

    @Test
    fun resolveNrFrequencyAndBands() {
        // n41 (~2593 MHz -> NR-ARFCN 518600)
        val freq41 = RfBandLookup.nrArfcnToFrequencyMhz(518600)
        assertEquals(2593.0, freq41!!, 0.05)
        val (n41, _) = RfBandLookup.resolveNr(nrarfcn = 518600)
        assertEquals("n41", n41?.label)
        assertEquals("2.5 GHz EBS / BRS", n41?.commonName)
        assertEquals(DuplexMode.TDD, n41?.duplex)

        // n77 C-Band (~3740.01 MHz -> NR-ARFCN 649334)
        val freq77 = RfBandLookup.nrArfcnToFrequencyMhz(649334)
        assertEquals(3740.01, freq77!!, 0.05)
        val (n77, _) = RfBandLookup.resolveNr(nrarfcn = 649334)
        assertEquals("n77", n77?.label)
        assertEquals("3.7 GHz C-Band", n77?.commonName)

        // n77 3.45 GHz DoD (~3495.36 MHz -> NR-ARFCN 633024)
        val (n77Dod, _) = RfBandLookup.resolveNr(nrarfcn = 633024, reportedBands = intArrayOf(77))
        assertEquals("n77", n77Dod?.label)
        assertEquals("3.45 GHz DoD", n77Dod?.commonName)

        // n71 600 MHz (~632 MHz -> NR-ARFCN 126400)
        val (n71, _) = RfBandLookup.resolveNr(nrarfcn = 126400)
        assertEquals("n71", n71?.label)
        assertEquals(632.0, n71?.frequencyMhz!!, 0.05)
    }

    @Test
    fun modemReportedNrBandTakesPrecedenceOverOverlap() {
        // 3600 MHz overlaps n77, n78, and n48 — modem explicitly reports n48
        val (band, all) = RfBandLookup.resolveNr(
            nrarfcn = 640000, // 3600 MHz
            reportedBands = intArrayOf(48)
        )
        assertEquals("n48", band?.label)
        assertEquals(true, band?.fromModemApi)
        assertEquals(1, all.size)
    }

    @Test
    fun signalQualityRatingsAndCalibratedBars() {
        assertEquals(SignalQuality.EXCELLENT, RfBandLookup.rateRsrp(-80))
        assertEquals(SignalQuality.GOOD, RfBandLookup.rateRsrp(-95))
        assertEquals(SignalQuality.FAIR, RfBandLookup.rateRsrp(-112))
        assertEquals(SignalQuality.POOR, RfBandLookup.rateRsrp(-116))
        assertEquals(SignalQuality.EXCELLENT, RfBandLookup.rateSinr(22))
        assertEquals(SignalQuality.POOR, RfBandLookup.rateSinr(-2))

        // Calibrated 0..4 bars: beyond -115 dBm is cell edge (0 bars)
        assertEquals(4, RfBandLookup.rsrpBars(-82))
        assertEquals(3, RfBandLookup.rsrpBars(-94))
        assertEquals(2, RfBandLookup.rsrpBars(-106))
        assertEquals(1, RfBandLookup.rsrpBars(-112))
        assertEquals(1, RfBandLookup.rsrpBars(-115))
        assertEquals(0, RfBandLookup.rsrpBars(-116))

        assertEquals(34, RfBandLookup.rsrpToAsu(-106))
        assertEquals("TA 3 (~0.15 mi)", RfBandLookup.formatTimingAdvance(3))
        assertEquals("3809.28 MHz", RfBandLookup.formatFrequencyMhz(3809.28))
        assertEquals("2127.5 MHz", RfBandLookup.formatFrequencyMhz(2127.5))
        assertEquals("2.355 GHz", RfBandLookup.formatFrequencyGhz(2355.0))
        assertEquals("1.98 GHz", RfBandLookup.formatFrequencyGhz(1980.0))
        assertEquals("2.0 GHz", RfBandLookup.formatFrequencyGhz(2000.0))
        assertEquals("739.0 MHz", RfBandLookup.formatFrequencyGhz(739.0))
    }
}
