package com.bandwatch.signal.data

import android.content.Context
import java.io.InputStream
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TxBandGroup(val label: String) {
    ALL("All sub-6"),
    LOW("Low-band"),
    MID("Mid-band")
}

enum class TxLeaseAttribution(val label: String, val caption: String) {
    OPERATOR("Using it", "Leases counted for company using it"),
    HOLDER("License holder", "Leases counted for license holder")
}

enum class TxMapShadeMode(val label: String, val carrierName: String?) {
    LEADER("Leader", null),
    ATT("AT&T", "AT&T"),
    VERIZON("Verizon", "Verizon"),
    TMOBILE("T-Mobile", "T-Mobile"),
    ECHOSTAR("EchoStar", "EchoStar")
}

data class TxBandMeta(
    val key: String,
    val label: String,
    val tdd: Boolean,
    val low: Boolean,
    val mid: Boolean
)

data class TxHolder(
    val who: String,
    val dl: Double,
    val ul: Double,
    val eff: Double,
    val blocks: String,
    val names: List<String>,
    val partial: Boolean,
    val sharedWith: List<String>,
    /** Licensed frequency ranges in MHz, uplink and downlink together. */
    val freq: List<ClosedFloatingPointRange<Double>> = emptyList(),
    /** Short plain-language note shown under the row. */
    val note: String? = null
)

/** One LTE/NR band inside a wider FCC band, such as Band 12 inside 700 MHz. */
data class TxSubBand(
    val label: String,
    val holders: List<TxHolder>
)

data class TxLease(
    val to: String,
    val from: List<String>,
    val dl: Double,
    val ul: Double,
    val partial: Boolean
)

data class TxBandData(
    val holders: List<TxHolder>,
    val leases: List<TxLease>,
    val approx: Boolean
)

data class TxLeaderResult(
    val who: String,
    val mhz: Double,
    val marginMhz: Double,
    val isNearTie: Boolean
)

data class TxCounty(
    val fips: String,
    val name: String,
    val pop2000: Int,
    val bands: Map<String, TxBandData>,
    val low: Map<String, Double>,
    val mid: Map<String, Double>,
    val total: Map<String, Double>,
    val lowOp: Map<String, Double>,
    val midOp: Map<String, Double>,
    val totalOp: Map<String, Double>
) {
    val displayTitle: String
        get() = "$name County, TX"

    fun totalsFor(group: TxBandGroup, attribution: TxLeaseAttribution): Map<String, Double> {
        return when (attribution) {
            TxLeaseAttribution.OPERATOR -> when (group) {
                TxBandGroup.ALL -> totalOp
                TxBandGroup.LOW -> lowOp
                TxBandGroup.MID -> midOp
            }
            TxLeaseAttribution.HOLDER -> when (group) {
                TxBandGroup.ALL -> total
                TxBandGroup.LOW -> low
                TxBandGroup.MID -> mid
            }
        }
    }

    fun mhzFor(carrier: String, group: TxBandGroup, attribution: TxLeaseAttribution): Double {
        return totalsFor(group, attribution)[carrier] ?: 0.0
    }

    fun leaderFor(group: TxBandGroup, attribution: TxLeaseAttribution): TxLeaderResult? {
        val map = totalsFor(group, attribution)
        var bestWho: String? = null
        var bestMhz = -1.0
        var secondMhz = 0.0
        for ((who, mhz) in map) {
            if (mhz <= 0.0) continue
            if (mhz > bestMhz) {
                if (bestWho != null) secondMhz = bestMhz
                bestWho = who
                bestMhz = mhz
            } else if (mhz > secondMhz) {
                secondMhz = mhz
            }
        }
        val winner = bestWho ?: return null
        val margin = (bestMhz - secondMhz).coerceAtLeast(0.0)
        return TxLeaderResult(
            who = winner,
            mhz = bestMhz,
            marginMhz = margin,
            isNearTie = margin < 5.0
        )
    }
}

/**
 * Compact geometry for one Texas county outline. Each ring is stored as interleaved
 * [lon0, lat0, lon1, lat1, ...] floats to avoid boxed Pair allocations during Canvas drawing
 * and hit testing.
 */
class TxCountyOutline(
    val fips: String,
    val polygons: List<List<FloatArray>>,
    val minLon: Float,
    val maxLon: Float,
    val minLat: Float,
    val maxLat: Float
) {
    fun contains(lon: Float, lat: Float): Boolean {
        if (lon < minLon || lon > maxLon || lat < minLat || lat > maxLat) return false
        for (polygon in polygons) {
            if (polygon.isEmpty()) continue
            if (!ringContains(polygon[0], lon, lat)) continue
            var insideHole = false
            for (r in 1 until polygon.size) {
                if (ringContains(polygon[r], lon, lat)) {
                    insideHole = true
                    break
                }
            }
            if (!insideHole) return true
        }
        return false
    }

    private fun ringContains(ring: FloatArray, px: Float, py: Float): Boolean {
        val n = ring.size / 2
        if (n < 3) return false
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            val xi = ring[i * 2]
            val yi = ring[i * 2 + 1]
            val xj = ring[j * 2]
            val yj = ring[j * 2 + 1]
            val intersects = ((yi > py) != (yj > py)) &&
                (px < (xj - xi) * (py - yi) / (yj - yi) + xi)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }
}

data class TxSpectrumDataset(
    val ulsDate: String,
    val source: String,
    val bands: List<TxBandMeta>,
    val counties: List<TxCounty>,
    val countiesByFips: Map<String, TxCounty>,
    val outlines: Map<String, TxCountyOutline>,
    val minLon: Float,
    val maxLon: Float,
    val minLat: Float,
    val maxLat: Float
) {
    fun maxCarrierMhz(
        carrier: String,
        group: TxBandGroup,
        attribution: TxLeaseAttribution
    ): Double {
        var maxVal = 0.0
        for (county in counties) {
            val v = county.mhzFor(carrier, group, attribution)
            if (v > maxVal) maxVal = v
        }
        return maxVal
    }

    fun findCountyAt(lon: Float, lat: Float): TxCounty? {
        if (lon < minLon || lon > maxLon || lat < minLat || lat > maxLat) return null
        for ((fips, outline) in outlines) {
            if (outline.contains(lon, lat)) {
                return countiesByFips[fips]
            }
        }
        return null
    }
}

/**
 * Loads and parses the bundled Texas county spectrum dataset (`assets/spectrum_tx.json.gz`),
 * built from FCC ULS public license files with partition, shared-channel `eff`, lease attribution,
 * and 2.5 GHz GSA estimation.
 */
object TxSpectrumRepository {

    const val ASSET_BASE_PATH = "spectrum_tx.json"
    const val DEFAULT_COUNTY_FIPS = "48201" // Harris County, TX

    @Volatile
    private var cachedDataset: TxSpectrumDataset? = null

    fun load(context: Context): TxSpectrumDataset? {
        cachedDataset?.let { return it }
        synchronized(this) {
            cachedDataset?.let { return it }
            val text = FccSpectrumRepository.openAssetText(context, ASSET_BASE_PATH)
            val loaded = text?.let { parseJson(it) }
            if (loaded != null) {
                cachedDataset = loaded
            }
            return loaded
        }
    }

    internal fun parseGzipStream(stream: InputStream): TxSpectrumDataset? {
        val text = FccSpectrumRepository.readStreamAutoDecompress(stream)
        return parseJson(text)
    }

    internal fun parseJson(json: String): TxSpectrumDataset? {
        val root = SimpleJson.parse(json) as? Map<*, *> ?: return null
        val meta = root["meta"] as? Map<*, *> ?: return null
        val ulsDate = meta["uls_date"]?.toString()?.trim().orEmpty()
        val source = meta["source"]?.toString()?.trim().orEmpty()

        val bands = (meta["bands"] as? List<*>)?.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val key = m["key"]?.toString().orEmpty()
            val label = m["label"]?.toString().orEmpty()
            if (key.isEmpty() || label.isEmpty()) return@mapNotNull null
            TxBandMeta(
                key = key,
                label = label,
                tdd = m["tdd"] as? Boolean ?: false,
                low = m["low"] as? Boolean ?: false,
                mid = m["mid"] as? Boolean ?: false
            )
        } ?: emptyList()

        val rawCounties = root["counties"] as? List<*> ?: return null
        val counties = mutableListOf<TxCounty>()
        val byFips = linkedMapOf<String, TxCounty>()

        for (rawCounty in rawCounties) {
            val cMap = rawCounty as? Map<*, *> ?: continue
            val fips = cMap["fips"]?.toString()?.trim().orEmpty()
            val name = cMap["name"]?.toString()?.trim().orEmpty()
            if (fips.isEmpty() || name.isEmpty()) continue
            val pop2000 = (cMap["pop2000"] as? Number)?.toInt() ?: 0

            val bandsMap = linkedMapOf<String, TxBandData>()
            val rawBands = cMap["bands"] as? Map<*, *>
            if (rawBands != null) {
                for ((bKeyRaw, bValRaw) in rawBands) {
                    val bKey = bKeyRaw?.toString() ?: continue
                    val bMap = bValRaw as? Map<*, *> ?: continue
                    val holders = (bMap["holders"] as? List<*>)?.mapNotNull { hItem ->
                        val hMap = hItem as? Map<*, *> ?: return@mapNotNull null
                        val who = hMap["who"]?.toString().orEmpty()
                        if (who.isEmpty()) return@mapNotNull null
                        TxHolder(
                            who = who,
                            dl = (hMap["dl"] as? Number)?.toDouble() ?: 0.0,
                            ul = (hMap["ul"] as? Number)?.toDouble() ?: 0.0,
                            eff = (hMap["eff"] as? Number)?.toDouble() ?: 0.0,
                            blocks = hMap["blocks"]?.toString().orEmpty(),
                            names = (hMap["names"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
                            partial = hMap["partial"] as? Boolean ?: false,
                            sharedWith = (hMap["shared_with"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
                            freq = (hMap["freq"] as? List<*>)?.mapNotNull { range ->
                                val ends = (range as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }
                                if (ends?.size == 2) ends[0]..ends[1] else null
                            } ?: emptyList()
                        )
                    } ?: emptyList()

                    val leases = (bMap["leases"] as? List<*>)?.mapNotNull { lItem ->
                        val lMap = lItem as? Map<*, *> ?: return@mapNotNull null
                        val to = lMap["to"]?.toString().orEmpty()
                        if (to.isEmpty()) return@mapNotNull null
                        TxLease(
                            to = to,
                            from = (lMap["from"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
                            dl = (lMap["dl"] as? Number)?.toDouble() ?: 0.0,
                            ul = (lMap["ul"] as? Number)?.toDouble() ?: 0.0,
                            partial = lMap["partial"] as? Boolean ?: false
                        )
                    } ?: emptyList()

                    val approx = bMap["approx"] as? Boolean ?: false
                    bandsMap[bKey] = TxBandData(holders = holders, leases = leases, approx = approx)
                }
            }

            val county = TxCounty(
                fips = fips,
                name = name,
                pop2000 = pop2000,
                bands = bandsMap,
                low = parseDoubleMap(cMap["low"]).plusMhz("FirstNet", FIRSTNET_MHZ),
                mid = parseDoubleMap(cMap["mid"]),
                total = parseDoubleMap(cMap["total"]).plusMhz("FirstNet", FIRSTNET_MHZ),
                lowOp = parseDoubleMap(cMap["low_op"]).plusMhz("AT&T", FIRSTNET_MHZ),
                midOp = parseDoubleMap(cMap["mid_op"]),
                totalOp = parseDoubleMap(cMap["total_op"]).plusMhz("AT&T", FIRSTNET_MHZ)
            )
            counties.add(county)
            byFips[fips] = county
        }

        val outlines = linkedMapOf<String, TxCountyOutline>()
        var globalMinLon = Float.POSITIVE_INFINITY
        var globalMaxLon = Float.NEGATIVE_INFINITY
        var globalMinLat = Float.POSITIVE_INFINITY
        var globalMaxLat = Float.NEGATIVE_INFINITY

        val rawOutlines = root["outline"] as? Map<*, *>
        if (rawOutlines != null) {
            for ((fipsRaw, polysRaw) in rawOutlines) {
                val fips = fipsRaw?.toString() ?: continue
                val polysList = polysRaw as? List<*> ?: continue
                var cMinLon = Float.POSITIVE_INFINITY
                var cMaxLon = Float.NEGATIVE_INFINITY
                var cMinLat = Float.POSITIVE_INFINITY
                var cMaxLat = Float.NEGATIVE_INFINITY
                val parsedPolys = mutableListOf<List<FloatArray>>()

                for (polyItem in polysList) {
                    val ringsRaw = polyItem as? List<*> ?: continue
                    val parsedRings = mutableListOf<FloatArray>()
                    for (ringItem in ringsRaw) {
                        val ptsRaw = ringItem as? List<*> ?: continue
                        if (ptsRaw.size < 3) continue
                        val packed = FloatArray(ptsRaw.size * 2)
                        var idx = 0
                        for (ptItem in ptsRaw) {
                            val pt = ptItem as? List<*> ?: continue
                            if (pt.size < 2) continue
                            val lon = (pt[0] as? Number)?.toFloat() ?: continue
                            val lat = (pt[1] as? Number)?.toFloat() ?: continue
                            packed[idx++] = lon
                            packed[idx++] = lat
                            if (lon < cMinLon) cMinLon = lon
                            if (lon > cMaxLon) cMaxLon = lon
                            if (lat < cMinLat) cMinLat = lat
                            if (lat > cMaxLat) cMaxLat = lat
                        }
                        if (idx >= 6) {
                            val trimmed = if (idx == packed.size) packed else packed.copyOf(idx)
                            parsedRings.add(trimmed)
                        }
                    }
                    if (parsedRings.isNotEmpty()) {
                        parsedPolys.add(parsedRings)
                    }
                }

                if (parsedPolys.isNotEmpty() && cMinLon <= cMaxLon && cMinLat <= cMaxLat) {
                    outlines[fips] = TxCountyOutline(
                        fips = fips,
                        polygons = parsedPolys,
                        minLon = cMinLon,
                        maxLon = cMaxLon,
                        minLat = cMinLat,
                        maxLat = cMaxLat
                    )
                    if (cMinLon < globalMinLon) globalMinLon = cMinLon
                    if (cMaxLon > globalMaxLon) globalMaxLon = cMaxLon
                    if (cMinLat < globalMinLat) globalMinLat = cMinLat
                    if (cMaxLat > globalMaxLat) globalMaxLat = cMaxLat
                }
            }
        }

        if (globalMinLon > globalMaxLon) {
            globalMinLon = -106.65f
            globalMaxLon = -93.51f
            globalMinLat = 25.84f
            globalMaxLat = 36.50f
        }

        counties.sortBy { it.name }

        return TxSpectrumDataset(
            ulsDate = ulsDate,
            source = source,
            bands = bands,
            counties = counties,
            countiesByFips = byFips,
            outlines = outlines,
            minLon = globalMinLon,
            maxLon = globalMaxLon,
            minLat = globalMinLat,
            maxLat = globalMaxLat
        )
    }

    private fun parseDoubleMap(raw: Any?): Map<String, Double> {
        val map = raw as? Map<*, *> ?: return emptyMap()
        val out = linkedMapOf<String, Double>()
        for ((k, v) in map) {
            val key = k?.toString() ?: continue
            val value = (v as? Number)?.toDouble() ?: continue
            out[key] = value
        }
        return out
    }

    /** Band 14, both directions. The bundled Texas totals leave it out, so it is added when loading. */
    private const val FIRSTNET_MHZ = 20.0

    private fun Map<String, Double>.plusMhz(who: String, mhz: Double): Map<String, Double> =
        this + (who to (this[who] ?: 0.0) + mhz)

    /** First Responder Network Authority, nationwide 10+10 MHz license WQQE234. AT&T runs the network. */
    private val firstNetHolder = TxHolder(
        who = "AT&T",
        dl = 10.0,
        ul = 10.0,
        eff = FIRSTNET_MHZ,
        blocks = "FirstNet",
        names = listOf("First Responder Network Authority (WQQE234)"),
        partial = false,
        sharedWith = emptyList(),
        note = "Licensed to FirstNet, used by AT&T"
    )

    private class SubBandSpec(
        val label: String,
        val downlink: ClosedFloatingPointRange<Double>,
        val uplink: ClosedFloatingPointRange<Double>? = null,
        val blockPrefixes: String
    )

    private val subBands700 = listOf(
        SubBandSpec("Band 12 / 17", 728.0..746.0, 698.0..716.0, "ABC"),
        SubBandSpec("Band 13", 746.0..757.0, 776.0..787.0, "C"),
        SubBandSpec("Band 29 (downlink only)", 716.0..728.0, blockPrefixes = "DE")
    )

    private val subBandsMmWave = listOf(
        SubBandSpec("n258 (24 GHz)", 24_250.0..25_250.0, blockPrefixes = "ABCDEFG"),
        SubBandSpec("n261 (28 GHz)", 27_500.0..28_350.0, blockPrefixes = "L"),
        SubBandSpec("29 / 31 GHz (fixed wireless)", 29_100.0..31_300.0, blockPrefixes = "AB"),
        SubBandSpec("n260 (37 / 39 GHz)", 37_000.0..40_000.0, blockPrefixes = "MN"),
        SubBandSpec("n262 (47 GHz)", 47_200.0..48_200.0, blockPrefixes = "P")
    )

    /**
     * Splits wide FCC bands into the LTE/NR bands phones report, using the licensed frequencies.
     * A holder's FCC blocks can span bands: AT&T's B and C blocks are Band 12, its D block is Band 29.
     * Other bands come back as one unlabeled group.
     */
    fun splitIntoSubBands(bandKey: String, holders: List<TxHolder>): List<TxSubBand> = when (bandKey) {
        "700" -> {
            val split = subBands700.map { it.toSubBand(holders, ::lteChannelNote) }
            val band14 = TxSubBand("Band 14", listOf(firstNetHolder))
            split.take(2) + band14 + split.drop(2)
        }
        "mmw" -> subBandsMmWave.map { it.toSubBand(holders) { null } }
        else -> listOf(TxSubBand(label = "", holders = holders))
    }.filter { it.holders.isNotEmpty() }

    private fun SubBandSpec.toSubBand(holders: List<TxHolder>, noteFor: (Double) -> String?) = TxSubBand(
        label = label,
        holders = holders.mapNotNull { holder ->
            val dl = holder.overlapMhz(downlink)
            val ul = uplink?.let { holder.overlapMhz(it) } ?: 0.0
            if (dl <= 0.001 && ul <= 0.001) return@mapNotNull null
            holder.copy(
                dl = dl,
                ul = ul,
                eff = holder.eff * (dl + ul) / (holder.dl + holder.ul),
                blocks = holder.blocks.split(",").map { it.trim() }
                    .filter { it.isNotEmpty() && it.first() in blockPrefixes }
                    .joinToString(", "),
                note = noteFor(dl)
            )
        }.sortedByDescending { it.dl }
    )

    private fun TxHolder.overlapMhz(range: ClosedFloatingPointRange<Double>): Double =
        freq.sumOf { (minOf(it.endInclusive, range.endInclusive) - maxOf(it.start, range.start)).coerceAtLeast(0.0) }

    /** 700 MHz blocks are 6 or 11 MHz wide, but LTE channels only come in 5 and 10 MHz here. */
    private fun lteChannelNote(licensedMhz: Double): String? = when {
        abs(licensedMhz - 6.0) < 0.01 -> "Fits a 5 MHz LTE channel"
        abs(licensedMhz - 11.0) < 0.01 || abs(licensedMhz - 12.0) < 0.01 -> "Fits a 10 MHz LTE channel"
        else -> null
    }

    /**
     * Compact downlink-only bandwidth label for main rows (hides upload MHz unless expanded):
     * - TDD: `100 MHz`
     * - FDD with downlink: `5 MHz`, `18 MHz`, `12.5 MHz`
     * - Uplink-only block (no downlink): `UL only`
     */
    fun formatDownlinkBandwidth(dl: Double, ul: Double, tdd: Boolean): String {
        if (tdd) {
            return "${formatMhz(dl)} MHz"
        }
        return when {
            dl > 0.001 -> "${formatMhz(dl)} MHz"
            ul > 0.001 -> "UL only"
            else -> "0 MHz"
        }
    }

    /**
     * Detailed DL/UL duplex breakdown shown inside tap-to-expand drill-downs.
     */
    fun formatDuplexDrilldown(dl: Double, ul: Double, tdd: Boolean): String {
        if (tdd) {
            return "TDD (shared DL/UL): ${formatMhz(dl)} MHz"
        }
        val hasDl = dl > 0.001
        val hasUl = ul > 0.001
        return when {
            hasDl && hasUl && abs(dl - ul) < 0.05 ->
                "Paired FDD: ${formatMhz(dl)} MHz DL + ${formatMhz(ul)} MHz UL (${formatMhz(dl)}×${formatMhz(ul)})"
            hasDl && hasUl ->
                "Asymmetric FDD: ${formatMhz(dl)} MHz DL + ${formatMhz(ul)} MHz UL"
            hasDl ->
                "Downlink only (SDL): ${formatMhz(dl)} MHz DL"
            hasUl ->
                "Uplink only: ${formatMhz(ul)} MHz UL"
            else -> "0 MHz"
        }
    }

    /**
     * Full DL/UL paired summary (`10×10`, `18 down + 12 up`, `6 down only`, `100 MHz`).
     */
    fun formatBandwidth(dl: Double, ul: Double, tdd: Boolean): String {
        if (tdd) {
            return "${formatMhz(dl)} MHz"
        }
        val hasDl = dl > 0.001
        val hasUl = ul > 0.001
        return when {
            hasDl && hasUl && abs(dl - ul) < 0.05 -> "${formatMhz(dl)}×${formatMhz(ul)}"
            hasDl && hasUl -> "${formatMhz(dl)} down + ${formatMhz(ul)} up"
            hasDl -> "${formatMhz(dl)} down only"
            hasUl -> "${formatMhz(ul)} up only"
            else -> "0 MHz"
        }
    }

    fun formatMhz(value: Double): String {
        val roundedTenths = (value * 10.0).roundToInt() / 10.0
        return if (abs(roundedTenths - roundedTenths.toInt()) < 0.001) {
            roundedTenths.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", roundedTenths)
        }
    }

    fun formatPopulation(pop2000: Int): String {
        return NumberFormat.getIntegerInstance(Locale.US).format(pop2000)
    }

    /**
     * Single-carrier map opacity rule:
     * `0.15 + 0.8 * (county MHz / carrier's highest county MHz)`, or `0f` (neutral none fill) at zero.
     */
    fun singleCarrierOpacity(countyMhz: Double, maxCountyMhz: Double): Float {
        if (countyMhz <= 0.0 || maxCountyMhz <= 0.0) return 0f
        return (0.15 + 0.8 * (countyMhz / maxCountyMhz)).coerceIn(0.15, 0.95).toFloat()
    }
}
