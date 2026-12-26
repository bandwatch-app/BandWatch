package com.bandwatch.signal.data

import com.bandwatch.signal.rf.NetworkOwner

enum class SpectrumTier(val label: String) {
    LOW("Low band"),
    MID("Mid band"),
    MMWAVE("mmWave")
}

/** One band a carrier can use in a county. */
data class SpectrumRow(
    val band: String,
    val name: String,
    val tier: SpectrumTier,
    /** Download MHz, or the whole channel for TDD bands. Zero for upload-only blocks. */
    val mhz: Double,
    /** Shown when the row is tapped. */
    val details: List<String>
) {
    val mhzLabel: String
        get() = if (mhz > 0.001) "${TxSpectrumRepository.formatMhz(mhz)} MHz" else "UL only"
}

/** Download MHz one carrier has in one county. */
data class SpectrumTotals(val low: Double, val mid: Double, val mmWave: Double) {
    /** Leaves out mmWave, which would dwarf the rest but reaches only a block or two. */
    val sub6: Double get() = low + mid
}

/** Lists one carrier's bands in one county, lowest frequency first, from either FCC dataset. */
object CarrierSpectrum {

    fun rows(state: FccSpectrumUiState.Loaded, owner: NetworkOwner): List<SpectrumRow> {
        val texas = state.txDataset
        val texasCounty = state.initialTxFips?.let { texas?.countiesByFips?.get(it) }
        return if (texas != null && texasCounty != null) {
            fromTexas(texasCounty, texas.bands, owner)
        } else {
            fromNational(state.carriers, owner)
        }
    }

    /** Download MHz below 6 GHz. */
    fun totalMhz(rows: List<SpectrumRow>): Double = totals(rows).sub6

    fun totals(rows: List<SpectrumRow>): SpectrumTotals {
        fun sum(tier: SpectrumTier) = rows.filter { it.tier == tier }.sumOf { it.mhz }
        return SpectrumTotals(sum(SpectrumTier.LOW), sum(SpectrumTier.MID), sum(SpectrumTier.MMWAVE))
    }

    /** Totals for every county in the state on screen, by county FIPS code. */
    fun stateTotals(state: FccSpectrumUiState.Loaded): Map<String, Map<NetworkOwner, SpectrumTotals>> {
        val texas = state.txDataset
        return if (texas != null && state.initialTxFips != null) {
            texas.countiesByFips.mapValues { (_, county) ->
                NetworkOwner.entries.associateWith { totals(fromTexas(county, texas.bands, it)) }
            }
        } else {
            state.stateCounties.mapValues { (_, carriers) ->
                NetworkOwner.entries.associateWith { totals(fromNational(carriers, it)) }
            }
        }
    }

    private class BandName(val band: String, val name: String, val tier: SpectrumTier)

    private val texasNames = mapOf(
        "600" to BandName("B71 / n71", "600 MHz", SpectrumTier.LOW),
        "700" to BandName("700 MHz", "", SpectrumTier.LOW),
        "850" to BandName("B5 / n5", "850 Cellular", SpectrumTier.LOW),
        "pcs" to BandName("B2 / B25 / n25", "1900 PCS", SpectrumTier.MID),
        "aws" to BandName("B66 / n66", "AWS", SpectrumTier.MID),
        "aws4" to BandName("AWS-4", "2 GHz and H block", SpectrumTier.MID),
        "wcs" to BandName("B30", "2300 WCS", SpectrumTier.MID),
        "25" to BandName("B41 / n41", "2.5 GHz", SpectrumTier.MID),
        "cbrs" to BandName("B48 / n48", "3.5 GHz CBRS", SpectrumTier.MID),
        "345" to BandName("n77", "3.45 GHz", SpectrumTier.MID),
        "cband" to BandName("n77", "3.7 GHz C-band", SpectrumTier.MID),
        "mmw" to BandName("mmWave", "", SpectrumTier.MMWAVE)
    )

    internal fun fromTexas(county: TxCounty, bands: List<TxBandMeta>, owner: NetworkOwner): List<SpectrumRow> =
        bands.flatMap { meta ->
            val data = county.bands[meta.key] ?: TxBandData(emptyList(), emptyList(), approx = false)
            val names = texasNames[meta.key] ?: BandName(meta.label, "", SpectrumTier.MID)
            val leasedIn = data.leases.filter { it.to == owner.label }
            val leasedOut = data.leases.filter { owner.label in it.from }
            val leasedOutNotes = leasedOut.map {
                "Leases ${TxSpectrumRepository.formatDownlinkBandwidth(it.dl, it.ul, meta.tdd)} to ${it.to}"
            }

            val rows = TxSpectrumRepository.splitIntoSubBands(meta.key, data.holders).flatMap { sub ->
                sub.holders.filter { it.who == owner.label }.map { holder ->
                    val (band, name) = subBandName(meta.key, sub.label) ?: (names.band to names.name)
                    SpectrumRow(
                        band = band,
                        name = listOfNotNull(
                            name,
                            "part of county".takeIf { holder.partial },
                            holder.sharedWith.takeIf { it.isNotEmpty() }?.let { "shared with ${it.joinToString()}" }
                        ).joinToString(" • "),
                        tier = names.tier,
                        mhz = holder.dl,
                        details = listOfNotNull(
                            TxSpectrumRepository.formatDuplexDrilldown(holder.dl, holder.ul, meta.tdd),
                            holder.note,
                            "Estimated from license areas".takeIf { data.approx },
                            holder.blocks.takeIf { it.isNotBlank() }?.let { "FCC blocks: $it" },
                            holder.names.distinct().takeIf { it.isNotEmpty() }?.joinToString(prefix = "Licensed to ")
                        )
                    )
                }
            }
            if (leasedIn.isEmpty()) {
                rows.withDetails(leasedOutNotes)
            } else {
                val leasedMhz = leasedIn.sumOf { it.dl }
                val notes = leasedIn.map {
                    "Includes ${TxSpectrumRepository.formatDownlinkBandwidth(it.dl, it.ul, meta.tdd)} leased from " +
                        it.from.joinToString()
                } + leasedOutNotes
                val single = rows.singleOrNull()
                if (single != null) {
                    listOf(single.copy(mhz = single.mhz + leasedMhz)).withDetails(notes)
                } else {
                    rows + SpectrumRow(names.band, listOf(names.name, "leased").filter { it.isNotEmpty() }.joinToString(" • "),
                        names.tier, leasedMhz, notes)
                }
            }
        }

    /** Puts [notes] on the first row, since leases aren't split by band. */
    private fun List<SpectrumRow>.withDetails(notes: List<String>): List<SpectrumRow> =
        mapIndexed { index, row -> if (index == 0) row.copy(details = row.details + notes) else row }

    /** Turns "Band 29 (downlink only)" into "B29" and "700 MHz, downlink only". */
    private fun subBandName(bandKey: String, label: String): Pair<String, String>? {
        if (label.isEmpty()) return null
        val note = label.substringAfter(" (", "").removeSuffix(")")
        return when (bandKey) {
            "700" -> label.substringBefore(" (").replace("Band 12 / 17", "B12 / B17").replace("Band ", "B") to
                listOf("700 MHz", if (label == "Band 14") "FirstNet" else note)
                    .filter { it.isNotEmpty() }.joinToString(" • ")
            else -> label.substringBefore(" (") to note
        }
    }

    private val nationalOrder = listOf(
        "B71_n71", "n29", "B12", "B13", "B14", "B5_n5", "B2_n25", "B66_n66", "B30", "B41_n41",
        "n77_DoD", "B48_n48", "n77_CBand", "n258", "n261", "n260", "mmWave"
    )
    private val nationalLow = setOf("B71_n71", "n29", "B12", "B13", "B14", "B5_n5")
    private val nationalMmWave = setOf("n258", "n261", "n260", "mmWave")

    private fun fromNational(carriers: List<CountyCarrierHoldings>, owner: NetworkOwner): List<SpectrumRow> =
        carriers.firstOrNull { it.carrierKey == owner.key }?.let { fromNational(it) }.orEmpty()

    internal fun fromNational(holdings: CountyCarrierHoldings): List<SpectrumRow> =
        holdings.bands.map { band ->
            SpectrumRow(
                band = band.bandLabel.substringBefore(" ("),
                name = band.bandLabel.substringAfter(" (", "").removeSuffix(")"),
                tier = when (band.bandKey) {
                    in nationalLow -> SpectrumTier.LOW
                    in nationalMmWave -> SpectrumTier.MMWAVE
                    else -> SpectrumTier.MID
                },
                mhz = band.downlinkMhzLabel.substringBefore(" ").toDoubleOrNull() ?: 0.0,
                details = listOfNotNull(
                    band.duplexDetailLabel,
                    band.markets.takeIf { it.isNotEmpty() }?.joinToString(prefix = "FCC markets: "),
                    band.callsigns.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Call signs: ")
                )
            ) to nationalOrder.indexOf(band.bandKey).let { if (it >= 0) it else nationalOrder.size }
        }.sortedBy { it.second }.map { it.first }
}
