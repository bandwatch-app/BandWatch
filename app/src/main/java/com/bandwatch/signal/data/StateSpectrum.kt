package com.bandwatch.signal.data

import android.content.Context
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

typealias FrequencyRange = ClosedFloatingPointRange<Double>

/** A band as the FCC groups it, such as 700 MHz. */
data class SpectrumBand(val key: String, val tdd: Boolean)

/** What one carrier is licensed for in one band and county. */
data class SpectrumHolder(
    val who: String,
    val dl: Double,
    val ul: Double,
    val blocks: String,
    val names: List<String>,
    val partial: Boolean,
    val sharedWith: List<String>,
    /** Licensed frequencies in MHz, uplink and downlink together. Empty for 2.5 GHz, which is an estimate. */
    val freq: List<FrequencyRange>
)

/** Spectrum a carrier uses under someone else's license. Leaves out what the carrier already holds itself. */
data class SpectrumLease(
    val to: String,
    val from: List<String>,
    val dl: Double,
    val ul: Double,
    val partial: Boolean,
    val freq: List<FrequencyRange>
)

data class BandHoldings(val holders: List<SpectrumHolder>, val leases: List<SpectrumLease>, val approx: Boolean)

data class SpectrumCounty(val fips: String, val name: String, val stateCode: String, val bands: Map<String, BandHoldings>)

/** Holdings and leases for every county in one state, built by tools/us_spectrum from public FCC license files. */
class StateSpectrum(
    val stateFips: String,
    /** Date of the FCC license files, such as 2026-12-20. */
    val updated: String,
    val bands: List<SpectrumBand>,
    val counties: Map<String, SpectrumCounty>
) {
    companion object {
        /** The copy that ships with the app. */
        fun loadBundled(context: Context, stateFips: String): StateSpectrum? =
            FccSpectrumRepository.openAssetText(context, "spectrum/$stateFips.json")?.let { parse(stateFips, it) }

        internal fun parse(stateFips: String, json: String): StateSpectrum? {
            val root = SimpleJson.parse(json) as? Map<*, *> ?: return null
            val meta = root["meta"] as? Map<*, *> ?: return null
            val bands = meta.list("bands").map { SpectrumBand(it.text("key"), it["tdd"] == true) }
            val counties = root.list("counties").map { county ->
                SpectrumCounty(
                    fips = county.text("fips"),
                    name = county.text("name"),
                    stateCode = county.text("state"),
                    bands = (county["bands"] as? Map<*, *>).orEmpty().entries.associate { (key, band) ->
                        key.toString() to parseBand(band as Map<*, *>)
                    }
                )
            }
            if (bands.isEmpty() || counties.isEmpty()) return null
            return StateSpectrum(stateFips, meta.text("uls_date"), bands, counties.associateBy { it.fips })
        }

        private fun parseBand(band: Map<*, *>) = BandHoldings(
            holders = band.list("holders").map {
                SpectrumHolder(
                    who = it.text("who"),
                    dl = it.number("dl"),
                    ul = it.number("ul"),
                    blocks = it.text("blocks"),
                    names = it.strings("names"),
                    partial = it["partial"] == true,
                    sharedWith = it.strings("shared_with"),
                    freq = it.ranges("freq")
                )
            },
            leases = band.list("leases").map {
                SpectrumLease(
                    to = it.text("to"),
                    from = it.strings("from"),
                    dl = it.number("dl"),
                    ul = it.number("ul"),
                    partial = it["partial"] == true,
                    freq = it.ranges("freq")
                )
            },
            approx = band["approx"] == true
        )

        private fun Map<*, *>.text(key: String): String = this[key]?.toString().orEmpty()
        private fun Map<*, *>.number(key: String): Double = (this[key] as? Number)?.toDouble() ?: 0.0
        private fun Map<*, *>.list(key: String): List<Map<*, *>> = (this[key] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        private fun Map<*, *>.strings(key: String): List<String> = (this[key] as? List<*>).orEmpty().map { it.toString() }
        private fun Map<*, *>.ranges(key: String): List<FrequencyRange> = (this[key] as? List<*>).orEmpty().map { range ->
            val (low, high) = (range as List<*>).map { (it as Number).toDouble() }
            low..high
        }
    }
}

/** Text for amounts of spectrum. */
object SpectrumFormat {

    fun mhz(value: Double): String {
        val tenths = (value * 10.0).roundToInt() / 10.0
        return if (tenths % 1.0 == 0.0) tenths.toInt().toString() else String.format(Locale.US, "%.1f", tenths)
    }

    /** Download MHz, or "UL only" for blocks that carry only uploads. */
    fun download(dl: Double, ul: Double): String = if (dl <= 0.001 && ul > 0.001) "UL only" else "${mhz(dl)} MHz"

    /** Both directions, for the details under a band. */
    fun bothDirections(dl: Double, ul: Double, tdd: Boolean): String {
        val hasDl = dl > 0.001
        val hasUl = ul > 0.001
        return when {
            tdd -> "TDD (shared DL/UL): ${mhz(dl)} MHz"
            hasDl && hasUl && abs(dl - ul) < 0.05 ->
                "Paired FDD: ${mhz(dl)} MHz DL + ${mhz(ul)} MHz UL (${mhz(dl)}×${mhz(ul)})"
            hasDl && hasUl -> "Asymmetric FDD: ${mhz(dl)} MHz DL + ${mhz(ul)} MHz UL"
            hasDl -> "Downlink only (SDL): ${mhz(dl)} MHz DL"
            hasUl -> "Uplink only: ${mhz(ul)} MHz UL"
            else -> "0 MHz"
        }
    }
}
