package com.bandwatch.signal.rf

import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.SignalQuality
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 3GPP TS 36.101 (LTE) and 3GPP TS 38.101-1/2 (5G NR) band and frequency resolver.
 */
object RfBandLookup {

    private data class LteBandSpec(
        val band: Int,
        val fDlLowMhz: Double,
        val nOffsDl: Int,
        val earfcnMin: Int,
        val earfcnMax: Int,
        val duplex: DuplexMode,
        val commonName: String
    )

    private data class NrBandSpec(
        val band: Int,
        val dlMinMhz: Double,
        val dlMaxMhz: Double,
        val duplex: DuplexMode,
        val commonName: String,
        val priority: Int = 10
    )

    private val lteBands: List<LteBandSpec> = listOf(
        LteBandSpec(1, 2110.0, 0, 0, 599, DuplexMode.FDD, "2100 IMT"),
        LteBandSpec(2, 1930.0, 600, 600, 1199, DuplexMode.FDD, "1900 PCS"),
        LteBandSpec(3, 1805.0, 1200, 1200, 1949, DuplexMode.FDD, "1800 DCS"),
        LteBandSpec(4, 2110.0, 1950, 1950, 2399, DuplexMode.FDD, "AWS-1"),
        LteBandSpec(5, 869.0, 2400, 2400, 2649, DuplexMode.FDD, "850 CLR"),
        LteBandSpec(7, 2620.0, 2750, 2750, 3449, DuplexMode.FDD, "2600 IMT-E"),
        LteBandSpec(8, 925.0, 3450, 3450, 3799, DuplexMode.FDD, "900 E-GSM"),
        LteBandSpec(12, 729.0, 5010, 5010, 5179, DuplexMode.FDD, "700 Lower a/b/c"),
        LteBandSpec(13, 746.0, 5180, 5180, 5279, DuplexMode.FDD, "700 Upper C"),
        LteBandSpec(14, 758.0, 5280, 5280, 5379, DuplexMode.FDD, "700 FirstNet"),
        LteBandSpec(17, 734.0, 5730, 5730, 5849, DuplexMode.FDD, "700 Lower b/c"),
        LteBandSpec(18, 860.0, 5850, 5850, 5999, DuplexMode.FDD, "800 Lower"),
        LteBandSpec(19, 875.0, 6000, 6000, 6149, DuplexMode.FDD, "800 Upper"),
        LteBandSpec(20, 791.0, 6150, 6150, 6449, DuplexMode.FDD, "800 DD"),
        LteBandSpec(25, 1930.0, 8040, 8040, 8689, DuplexMode.FDD, "1900+ Extended PCS"),
        LteBandSpec(26, 859.0, 8690, 8690, 9039, DuplexMode.FDD, "850+ Extended CLR"),
        LteBandSpec(28, 758.0, 9210, 9210, 9659, DuplexMode.FDD, "700 APT"),
        LteBandSpec(29, 717.0, 9660, 9660, 9769, DuplexMode.SDL, "700 Lower d/e"),
        LteBandSpec(30, 2350.0, 9770, 9770, 9869, DuplexMode.FDD, "2300 WCS"),
        LteBandSpec(32, 1452.0, 9920, 9920, 10359, DuplexMode.SDL, "1500 L-Band"),
        LteBandSpec(38, 2570.0, 37750, 37750, 38249, DuplexMode.TDD, "2600 IMT-E"),
        LteBandSpec(39, 1880.0, 38250, 38250, 38649, DuplexMode.TDD, "1900 TD"),
        LteBandSpec(40, 2300.0, 38650, 38650, 39649, DuplexMode.TDD, "2300 S-Band"),
        LteBandSpec(41, 2496.0, 39650, 39650, 41589, DuplexMode.TDD, "2500 BRS / EBS"),
        LteBandSpec(42, 3400.0, 41590, 41590, 43589, DuplexMode.TDD, "3500 CBRS/C"),
        LteBandSpec(43, 3600.0, 43590, 43590, 45589, DuplexMode.TDD, "3700 C-Band"),
        LteBandSpec(46, 5150.0, 46790, 46790, 54539, DuplexMode.SDL, "5200 LAA"),
        LteBandSpec(48, 3550.0, 55240, 55240, 56739, DuplexMode.TDD, "3600 CBRS"),
        LteBandSpec(66, 2110.0, 66436, 66436, 67335, DuplexMode.FDD, "AWS-3"),
        LteBandSpec(71, 617.0, 68586, 68586, 68935, DuplexMode.FDD, "600 Digital Dividend")
    )

    private val lteByNumber: Map<Int, LteBandSpec> = lteBands.associateBy { it.band }

    // Ordered with priority for overlapping ranges when CellIdentityNr.bands is absent
    private val nrBands: List<NrBandSpec> = listOf(
        NrBandSpec(71, 617.0, 652.0, DuplexMode.FDD, "600 MHz", priority = 1),
        NrBandSpec(12, 729.0, 746.0, DuplexMode.FDD, "700 MHz Lower", priority = 2),
        NrBandSpec(14, 758.0, 768.0, DuplexMode.FDD, "700 MHz FirstNet", priority = 2),
        NrBandSpec(28, 758.0, 803.0, DuplexMode.FDD, "700 MHz APT", priority = 4),
        NrBandSpec(29, 717.0, 728.0, DuplexMode.SDL, "700 MHz SDL", priority = 3),
        NrBandSpec(20, 791.0, 821.0, DuplexMode.FDD, "800 MHz DD", priority = 2),
        NrBandSpec(5, 869.0, 894.0, DuplexMode.FDD, "850 MHz CLR", priority = 1),
        NrBandSpec(26, 859.0, 894.0, DuplexMode.FDD, "850+ MHz", priority = 5),
        NrBandSpec(8, 925.0, 960.0, DuplexMode.FDD, "900 MHz", priority = 2),
        NrBandSpec(3, 1805.0, 1880.0, DuplexMode.FDD, "1800 MHz", priority = 2),
        NrBandSpec(2, 1930.0, 1990.0, DuplexMode.FDD, "1900 MHz PCS", priority = 2),
        NrBandSpec(25, 1930.0, 1995.0, DuplexMode.FDD, "1900+ MHz PCS", priority = 1),
        NrBandSpec(70, 1995.0, 2020.0, DuplexMode.FDD, "AWS-4", priority = 1),
        NrBandSpec(66, 2110.0, 2200.0, DuplexMode.FDD, "AWS-3", priority = 1),
        NrBandSpec(1, 2110.0, 2170.0, DuplexMode.FDD, "2100 MHz IMT", priority = 4),
        NrBandSpec(30, 2350.0, 2360.0, DuplexMode.FDD, "2300 MHz WCS", priority = 1),
        NrBandSpec(40, 2300.0, 2400.0, DuplexMode.TDD, "2300 MHz TDD", priority = 3),
        NrBandSpec(41, 2496.0, 2690.0, DuplexMode.TDD, "2.5 GHz EBS / BRS", priority = 1),
        NrBandSpec(7, 2620.0, 2690.0, DuplexMode.FDD, "2600 MHz FDD", priority = 4),
        NrBandSpec(38, 2570.0, 2620.0, DuplexMode.TDD, "2600 MHz TDD", priority = 5),
        NrBandSpec(48, 3550.0, 3700.0, DuplexMode.TDD, "3.5 GHz CBRS", priority = 3),
        NrBandSpec(77, 3300.0, 4200.0, DuplexMode.TDD, "3.7 GHz C-Band", priority = 1),
        NrBandSpec(78, 3300.0, 3800.0, DuplexMode.TDD, "3.5 GHz C-Band", priority = 2),
        NrBandSpec(79, 4400.0, 5000.0, DuplexMode.TDD, "4.7 GHz", priority = 1),
        NrBandSpec(258, 24250.0, 27500.0, DuplexMode.TDD, "26 GHz mmWave", priority = 1),
        NrBandSpec(261, 27500.0, 28350.0, DuplexMode.TDD, "28 GHz mmWave", priority = 1),
        NrBandSpec(257, 26500.0, 29500.0, DuplexMode.TDD, "28 GHz mmWave", priority = 2),
        NrBandSpec(260, 37000.0, 40000.0, DuplexMode.TDD, "39 GHz mmWave", priority = 1)
    )

    private val nrByNumber: Map<Int, NrBandSpec> = nrBands.associateBy { it.band }

    /** Cross-checks the two fields of a modem serving-cell report when the band is in our tables. */
    internal fun matchesReportedChannel(tech: NetworkTech, band: Int, channel: Int): Boolean = when (tech) {
        NetworkTech.LTE -> lteByNumber[band]?.let { channel in it.earfcnMin..it.earfcnMax } ?: (channel in 1..262_143)
        NetworkTech.NR -> {
            val frequency = nrArfcnToFrequencyMhz(channel)
            frequency != null && (nrByNumber[band]?.let { frequency in it.dlMinMhz..it.dlMaxMhz } ?: true)
        }
        else -> false
    }

    /**
     * Resolve LTE Band & downlink center frequency from EARFCN and optional modem-reported band IDs.
     */
    fun resolveLte(earfcn: Int?, reportedBands: IntArray? = null): Pair<BandInfo?, List<BandInfo>> {
        val earfcnSpec = earfcn?.takeIf { it > 0 }?.let { ch ->
            lteBands.firstOrNull { ch in it.earfcnMin..it.earfcnMax }
        }
        val freqMhz = if (earfcnSpec != null && earfcn != null && earfcn > 0) {
            round1(earfcnSpec.fDlLowMhz + 0.1 * (earfcn - earfcnSpec.nOffsDl))
        } else {
            null
        }

        val modemBands = reportedBands
            ?.filter { it > 0 }
            ?.distinct()
            ?.map { bandNum ->
                val spec = lteByNumber[bandNum]
                BandInfo(
                    number = bandNum,
                    label = "B$bandNum",
                    commonName = spec?.commonName ?: "LTE Band $bandNum",
                    duplex = spec?.duplex ?: DuplexMode.UNKNOWN,
                    frequencyMhz = if (earfcnSpec?.band == bandNum) freqMhz else null,
                    fromModemApi = true
                )
            }
            .orEmpty()

        val primary = when {
            earfcnSpec != null -> {
                val matchingModem = modemBands.firstOrNull { it.number == earfcnSpec.band }
                matchingModem ?: BandInfo(
                    number = earfcnSpec.band,
                    label = "B${earfcnSpec.band}",
                    commonName = earfcnSpec.commonName,
                    duplex = earfcnSpec.duplex,
                    frequencyMhz = freqMhz,
                    fromModemApi = false
                )
            }
            modemBands.isNotEmpty() -> modemBands.first()
            else -> null
        }

        val allBands = if (modemBands.isNotEmpty()) modemBands else listOfNotNull(primary)
        return primary to allBands
    }

    /**
     * Calculate exact 3GPP TS 38.101 5G NR reference frequency (MHz) from NR-ARFCN.
     */
    fun nrArfcnToFrequencyMhz(nrarfcn: Int): Double? {
        if (nrarfcn <= 0 || nrarfcn > 3279165) return null
        val mhz = when {
            nrarfcn <= 599999 -> nrarfcn * 0.005
            nrarfcn <= 2016666 -> 3000.0 + (nrarfcn - 600000) * 0.015
            else -> 24250.08 + (nrarfcn - 2016667) * 0.060
        }
        return round2(mhz)
    }

    private fun nrCommonName(bandNum: Int, freqMhz: Double?, fallback: String): String {
        if (bandNum == 77 && freqMhz != null) {
            return when {
                freqMhz in 3450.0..3550.0 -> "3.45 GHz DoD"
                freqMhz in 3700.0..3980.0 -> "3.7 GHz C-Band"
                freqMhz in 3300.0..3450.0 -> "3.4 GHz Mid-Band"
                freqMhz in 3550.0..3700.0 -> "3.5 GHz Mid-Band"
                else -> "C-Band"
            }
        }
        return fallback
    }

    /**
     * Infer a 5G NR band from downlink center frequency (MHz) when NR-ARFCN and band ID are omitted.
     */
    fun inferNrBandFromFrequencyMhz(freqMhz: Double): BandInfo? {
        if (freqMhz < 400.0) return null
        val inferred = nrBands
            .filter { freqMhz >= it.dlMinMhz && freqMhz <= it.dlMaxMhz }
            .minByOrNull { it.priority }
            ?: return null
        return BandInfo(
            number = inferred.band,
            label = "n${inferred.band}",
            commonName = nrCommonName(inferred.band, freqMhz, inferred.commonName),
            duplex = inferred.duplex,
            frequencyMhz = round2(freqMhz),
            fromModemApi = false
        )
    }

    /**
     * Infer an LTE band from downlink center frequency (MHz) when EARFCN and band ID are omitted.
     * Prefers North American bands (B66 over B4/B1, B2 over B25, B12 over B17) on overlapping ranges.
     */
    fun inferLteBandFromFrequencyMhz(freqMhz: Double): BandInfo? {
        if (freqMhz < 400.0) return null
        val priorityOrder = listOf(66, 2, 12, 13, 14, 5, 71, 41, 48, 30, 29, 25, 4, 7, 3, 20, 28, 1)
        val matches = lteBands.filter { spec ->
            val maxMhz = spec.fDlLowMhz + 0.1 * (spec.earfcnMax - spec.nOffsDl)
            freqMhz >= spec.fDlLowMhz && freqMhz <= maxMhz
        }
        val spec = matches.minByOrNull { candidate ->
            val idx = priorityOrder.indexOf(candidate.band)
            if (idx >= 0) idx else 100 + candidate.band
        } ?: return null
        return BandInfo(
            number = spec.band,
            label = "B${spec.band}",
            commonName = spec.commonName,
            duplex = spec.duplex,
            frequencyMhz = round1(freqMhz),
            fromModemApi = false
        )
    }

    /**
     * Resolve 5G NR Band & frequency from NR-ARFCN and optional modem-reported band IDs.
     * Modem-reported bands (API 30+) take precedence because several NR bands overlap in spectrum
     * (for example n2/n25, n5/n26, n66/n1, n77/n78/n48).
     */
    fun resolveNr(nrarfcn: Int?, reportedBands: IntArray? = null): Pair<BandInfo?, List<BandInfo>> {
        val freqMhz = nrarfcn?.takeIf { it > 0 }?.let { nrArfcnToFrequencyMhz(it) }

        val modemBands = reportedBands
            ?.filter { it > 0 }
            ?.distinct()
            ?.map { bandNum ->
                val spec = nrByNumber[bandNum]
                BandInfo(
                    number = bandNum,
                    label = "n$bandNum",
                    commonName = nrCommonName(bandNum, freqMhz, spec?.commonName ?: "NR Band n$bandNum"),
                    duplex = spec?.duplex ?: DuplexMode.UNKNOWN,
                    frequencyMhz = freqMhz,
                    fromModemApi = true
                )
            }
            .orEmpty()

        if (modemBands.isNotEmpty()) {
            return modemBands.first() to modemBands
        }

        if (freqMhz != null) {
            val inferred = inferNrBandFromFrequencyMhz(freqMhz)
            if (inferred != null) {
                return inferred to listOf(inferred)
            }
        }

        return null to emptyList()
    }

    /** Shorter form for the notification: "2.355 GHz". Low bands stay in MHz, as in "739.0 MHz". */
    fun formatFrequencyGhz(freqMhz: Double?): String? {
        if (freqMhz == null || freqMhz < 1000.0) return formatFrequencyMhz(freqMhz)
        val digits = String.format(Locale.US, "%.3f", freqMhz / 1000.0).trimEnd('0')
        return (if (digits.endsWith('.')) "${digits}0" else digits) + " GHz"
    }

    fun formatFrequencyMhz(freqMhz: Double?): String? {
        if (freqMhz == null) return null
        return when {
            freqMhz >= 10000.0 -> String.format("%.2f GHz", freqMhz / 1000.0)
            (freqMhz * 100).roundToInt() % 10 != 0 -> String.format("%.2f MHz", freqMhz)
            else -> String.format("%.1f MHz", freqMhz)
        }
    }

    /**
     * Calibrated 0..4 signal bars directly from RSRP (avoids pessimistic OEM secondary-NR level=0 bugs).
     * Beyond -115 dBm is cell-edge (0 bars).
     */
    fun rsrpBars(rsrpDbm: Int?, fallbackLevel: Int = 0): Int {
        if (rsrpDbm == null) return fallbackLevel.coerceIn(0, 4)
        return when {
            rsrpDbm >= -85 -> 4
            rsrpDbm >= -98 -> 3
            rsrpDbm >= -108 -> 2
            rsrpDbm >= -115 -> 1
            else -> 0
        }
    }

    fun rsrpToAsu(rsrpDbm: Int?): Int? = rsrpDbm?.let { (it + 140).coerceIn(0, 97) }

    /**
     * LTE 3GPP Timing Advance distance approximation: 1 TA unit ~= 78.12 m (~0.04854 mi) one-way.
     */
    fun formatTimingAdvance(ta: Int?): String? {
        if (ta == null || ta < 0) return null
        val miles = ta * 0.04854
        return String.format("TA %d (~%.2f mi)", ta, miles)
    }

    fun rateRsrp(rsrpDbm: Int?): SignalQuality = when {
        rsrpDbm == null -> SignalQuality.UNKNOWN
        rsrpDbm >= -85 -> SignalQuality.EXCELLENT
        rsrpDbm >= -98 -> SignalQuality.GOOD
        rsrpDbm >= -115 -> SignalQuality.FAIR
        else -> SignalQuality.POOR
    }

    fun rateRsrq(rsrqDb: Int?): SignalQuality = when {
        rsrqDb == null -> SignalQuality.UNKNOWN
        rsrqDb >= -9 -> SignalQuality.EXCELLENT
        rsrqDb >= -13 -> SignalQuality.GOOD
        rsrqDb >= -17 -> SignalQuality.FAIR
        else -> SignalQuality.POOR
    }

    fun rateSinr(sinrDb: Int?): SignalQuality = when {
        sinrDb == null -> SignalQuality.UNKNOWN
        sinrDb >= 20 -> SignalQuality.EXCELLENT
        sinrDb >= 12 -> SignalQuality.GOOD
        sinrDb >= 3 -> SignalQuality.FAIR
        else -> SignalQuality.POOR
    }

    /** Normalized 0f..1f bar fraction for RSRP (-128..-65 dBm). */
    fun rsrpFraction(rsrpDbm: Int?): Float {
        if (rsrpDbm == null) return 0f
        return ((rsrpDbm - (-128f)) / ((-65f) - (-128f))).coerceIn(0.06f, 1f)
    }

    /** Normalized 0f..1f bar fraction for RSRQ (-20..-3 dB). */
    fun rsrqFraction(rsrqDb: Int?): Float {
        if (rsrqDb == null) return 0f
        return ((rsrqDb - (-20f)) / ((-3f) - (-20f))).coerceIn(0.05f, 1f)
    }

    /** Normalized 0f..1f bar fraction for SINR (-10..30 dB). */
    fun sinrFraction(sinrDb: Int?): Float {
        if (sinrDb == null) return 0f
        return ((sinrDb - (-10f)) / (30f - (-10f))).coerceIn(0.05f, 1f)
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
}
