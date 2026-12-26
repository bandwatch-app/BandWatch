package com.bandwatch.signal.data

import android.content.Context
import com.bandwatch.signal.rf.NetworkOwner
import com.bandwatch.signal.util.GeoPoint

/**
 * Who makes the cell site radios in a market, such as Ericsson, from `assets/market_vendors.tsv`. It describes the
 * area, not the connected tower, because phones can't read a tower's vendor.
 */
class MarketVendors private constructor(private val vendors: Map<String, Map<NetworkOwner, String>>) {

    /** Example: "Samsung", or "Nokia → Ericsson" where one is replacing the other. Null when unknown. */
    fun label(countyFips: String, owner: NetworkOwner): String? {
        val vendor = (vendors[countyFips] ?: vendors[countyFips.take(2)])?.get(owner) ?: return null
        val name = vendor.removeSuffix("?").replace(">", " → ")
        return if (vendor.endsWith("?")) "$name (local reports)" else name
    }

    companion object {
        /** Order of the vendor columns in the file. */
        private val COLUMNS = listOf(NetworkOwner.ATT, NetworkOwner.T_MOBILE, NetworkOwner.VERIZON)

        /** About 2 miles, for spots on the coast that fall just outside the simplified outlines. */
        private const val COAST_DEGREES = 0.03f

        @Volatile
        private var bundled: MarketVendors? = null

        /** Reads files the first time, so don't call it on the main thread. */
        fun labelAt(context: Context, location: GeoPoint, plmn: String?, carrier: String): String? {
            if (NetworkOwner.isForeign(plmn)) return null
            val owner = NetworkOwner.forPlmn(plmn) ?: NetworkOwner.forName(carrier) ?: return null
            val vendors = bundled
                ?: FccSpectrumRepository.openAssetText(context, "market_vendors.tsv")?.let(::parse)?.also { bundled = it }
                ?: return null
            return countyNear(context, location)?.let { vendors.label(it, owner) }
        }

        private fun countyNear(context: Context, location: GeoPoint): String? {
            val steps = listOf(0f, COAST_DEGREES, -COAST_DEGREES)
            return steps.firstNotNullOfOrNull { dLat ->
                steps.firstNotNullOfOrNull { dLon ->
                    CountyShapesRepository.countyAt(
                        context,
                        location.longitude.toFloat() + dLon,
                        location.latitude.toFloat() + dLat
                    )
                }
            }
        }

        internal fun parse(text: String): MarketVendors = MarketVendors(
            text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
                val fields = line.split('\t')
                fields[0] to COLUMNS.zip(fields.drop(1)).filter { (_, vendor) -> vendor != "-" }.toMap()
            }
        )
    }
}
