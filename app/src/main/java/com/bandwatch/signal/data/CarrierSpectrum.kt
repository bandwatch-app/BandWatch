package com.bandwatch.signal.data

import com.bandwatch.signal.rf.NetworkOwner
import kotlin.math.abs

enum class SpectrumTier(val label: String) {
    LOW("Low band"),
    MID("Mid band"),
    MMWAVE("mmWave")
}

/** An LTE/NR band as phones report it. Lists sort by the order here, lowest frequency first. */
enum class PhoneBand(
    val label: String,
    val description: String,
    val tier: SpectrumTier,
    /** Key of the FCC band it is part of. */
    val fccBand: String,
    /** Its part of the FCC band, where that holds several phone bands. */
    val downlink: FrequencyRange? = null,
    val uplink: FrequencyRange? = null,
    /** First letters of its FCC blocks, where the FCC band holds several phone bands. */
    val blocks: String = ""
) {
    B71("B71 / n71", "600 MHz", SpectrumTier.LOW, "600"),
    B12("B12 / B17", "700 MHz", SpectrumTier.LOW, "700", 728.0..746.0, 698.0..716.0, "ABC"),
    B13("B13", "700 MHz", SpectrumTier.LOW, "700", 746.0..757.0, 776.0..787.0, "C"),
    B14("B14", "700 MHz • FirstNet", SpectrumTier.LOW, "700", 758.0..768.0, 788.0..798.0),
    B29("B29", "700 MHz • downlink only", SpectrumTier.LOW, "700", 716.0..728.0, blocks = "DE"),
    B5("B5 / n5", "850 Cellular", SpectrumTier.LOW, "850"),
    B2("B2 / B25 / n25", "1900 PCS", SpectrumTier.MID, "pcs"),
    B66("B66 / n66", "AWS", SpectrumTier.MID, "aws"),
    AWS4("AWS-4", "2 GHz and H block", SpectrumTier.MID, "aws4"),
    B30("B30", "2300 WCS", SpectrumTier.MID, "wcs"),
    B41("B41 / n41", "2.5 GHz", SpectrumTier.MID, "25"),
    N77_DOD("n77", "3.45 GHz", SpectrumTier.MID, "345"),
    B48("B48 / n48", "3.5 GHz CBRS", SpectrumTier.MID, "cbrs"),
    N77_C("n77", "3.7 GHz C-band", SpectrumTier.MID, "cband"),
    N258("n258", "24 GHz", SpectrumTier.MMWAVE, "mmw", 24_250.0..25_250.0, blocks = "ABCDEFG"),
    N261("n261", "28 GHz", SpectrumTier.MMWAVE, "mmw", 27_500.0..28_350.0, blocks = "L"),
    FIXED("29 / 31 GHz", "fixed wireless", SpectrumTier.MMWAVE, "mmw", 29_100.0..31_300.0, blocks = "AB"),
    N260("n260", "37 / 39 GHz", SpectrumTier.MMWAVE, "mmw", 37_000.0..40_000.0, blocks = "MN"),
    N262("n262", "47 GHz", SpectrumTier.MMWAVE, "mmw", 47_200.0..48_200.0, blocks = "P")
}

/** One band a carrier can use in a county. */
data class SpectrumRow(
    val band: PhoneBand,
    /** Such as "part of county". Often empty. */
    val note: String,
    /** Download MHz, or the whole channel for TDD bands. Zero for upload-only blocks. */
    val dl: Double,
    val ul: Double,
    /** Shown when the row is tapped. */
    val details: List<String>
) {
    val name: String get() = listOf(band.description, note).filter { it.isNotEmpty() }.joinToString(" • ")
    val mhzLabel: String get() = SpectrumFormat.download(dl, ul)
}

/** Download MHz one carrier has in one county. */
data class SpectrumTotals(val low: Double, val mid: Double, val mmWave: Double) {
    /** Leaves out mmWave, which would dwarf the rest but reaches only a block or two. */
    val sub6: Double get() = low + mid
}

/** Lists one carrier's bands in one county, with the spectrum it leases added in. */
object CarrierSpectrum {

    fun rows(state: StateSpectrum, countyFips: String, owner: NetworkOwner): List<SpectrumRow> {
        val county = state.counties[countyFips] ?: return emptyList()
        val tdd = state.bands.filter { it.tdd }.map { it.key }.toSet()
        return PhoneBand.entries.mapNotNull { band ->
            if (band == PhoneBand.B14) {
                firstNet.takeIf { owner == NetworkOwner.ATT }
            } else {
                county.bands[band.fccBand]?.let { row(band, it, owner.label, band.fccBand in tdd) }
            }
        }
    }

    fun totals(rows: List<SpectrumRow>): SpectrumTotals {
        fun sum(tier: SpectrumTier) = rows.filter { it.band.tier == tier }.sumOf { it.dl }
        return SpectrumTotals(sum(SpectrumTier.LOW), sum(SpectrumTier.MID), sum(SpectrumTier.MMWAVE))
    }

    /** Totals for every county in a state, by county FIPS code. */
    fun stateTotals(state: StateSpectrum): Map<String, Map<NetworkOwner, SpectrumTotals>> =
        state.counties.keys.associateWith { fips -> NetworkOwner.entries.associateWith { totals(rows(state, fips, it)) } }

    /** First Responder Network Authority, nationwide 10+10 MHz license. AT&T runs the network. */
    private val firstNet = SpectrumRow(
        band = PhoneBand.B14,
        note = "",
        dl = 10.0,
        ul = 10.0,
        details = listOf(
            SpectrumFormat.bothDirections(10.0, 10.0, tdd = false),
            "Licensed to FirstNet, used by AT&T",
            "Licensed to First Responder Network Authority (WQQE234)"
        )
    )

    private fun row(band: PhoneBand, holdings: BandHoldings, who: String, tdd: Boolean): SpectrumRow? {
        class Part(val dl: Double, val ul: Double) {
            val held = dl + ul > 0.001
        }

        /** MHz of a holding inside this phone band. */
        fun part(dl: Double, ul: Double, freq: List<FrequencyRange>) =
            if (band.downlink == null) Part(dl, ul) else Part(freq.overlap(band.downlink), band.uplink?.let { freq.overlap(it) } ?: 0.0)

        val holder = holdings.holders.firstOrNull { it.who == who }
        val own = holder?.let { part(it.dl, it.ul, it.freq) }?.takeIf { it.held }
        val leasedIn = holdings.leases.filter { it.to == who }.map { it to part(it.dl, it.ul, it.freq) }.filter { it.second.held }
        val leasedOut = holdings.leases.filter { who in it.from }.map { it to part(it.dl, it.ul, it.freq) }.filter { it.second.held }
        if (own == null && leasedIn.isEmpty()) return null

        val dl = (own?.dl ?: 0.0) + leasedIn.sumOf { it.second.dl }
        val ul = (own?.ul ?: 0.0) + leasedIn.sumOf { it.second.ul }
        val blocks = holder?.takeIf { own != null }?.blocks.orEmpty().split(", ")
            .filter { it.isNotEmpty() && (band.blocks.isEmpty() || it.first() in band.blocks) }
        val partial = (own != null && holder?.partial == true) || leasedIn.any { it.first.partial }
        return SpectrumRow(
            band = band,
            note = listOfNotNull(
                "leased".takeIf { own == null },
                "part of county".takeIf { partial },
                holder?.sharedWith?.takeIf { own != null && it.isNotEmpty() }?.let { "shared with ${it.joinToString()}" }
            ).joinToString(" • "),
            dl = dl,
            ul = ul,
            details = listOfNotNull(
                SpectrumFormat.bothDirections(dl, ul, tdd),
                lteChannelNote(dl).takeIf { band == PhoneBand.B12 || band == PhoneBand.B13 || band == PhoneBand.B29 }
            ) + leasedIn.map { (lease, part) ->
                "Includes ${SpectrumFormat.download(part.dl, part.ul)} leased from ${lease.from.joinToString()}"
            } + leasedOut.map { (lease, part) ->
                "Leases ${SpectrumFormat.download(part.dl, part.ul)} to ${lease.to}"
            } + listOfNotNull(
                "Estimated from license areas".takeIf { holdings.approx },
                blocks.takeIf { it.isNotEmpty() }?.joinToString(prefix = "FCC blocks: "),
                holder?.names?.takeIf { own != null && it.isNotEmpty() }?.joinToString(prefix = "Licensed to ")
            )
        )
    }

    private fun List<FrequencyRange>.overlap(range: FrequencyRange): Double =
        sumOf { (minOf(it.endInclusive, range.endInclusive) - maxOf(it.start, range.start)).coerceAtLeast(0.0) }

    /** 700 MHz blocks are 6 or 11 MHz wide, but LTE channels only come in 5 and 10 MHz here. */
    private fun lteChannelNote(licensedMhz: Double): String? = when {
        abs(licensedMhz - 6.0) < 0.01 -> "Fits a 5 MHz LTE channel"
        abs(licensedMhz - 11.0) < 0.01 || abs(licensedMhz - 12.0) < 0.01 -> "Fits a 10 MHz LTE channel"
        else -> null
    }
}
