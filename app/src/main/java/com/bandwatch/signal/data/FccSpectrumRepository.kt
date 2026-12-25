package com.bandwatch.signal.data

import android.content.Context
import android.location.Geocoder
import com.bandwatch.signal.util.GeoPoint
import com.bandwatch.signal.util.TowerLookupHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class CountyAreaInfo(
    val countyName: String,
    val stateCode: String,
    val stateName: String,
    val countyFips: String?,
    val source: String
) {
    val displayTitle: String
        get() {
            val trimmed = countyName.trim()
            val alreadyHasUnit = trimmed.endsWith("County", ignoreCase = true) ||
                trimmed.endsWith("Parish", ignoreCase = true) ||
                trimmed.endsWith("Borough", ignoreCase = true) ||
                trimmed.endsWith("City", ignoreCase = true) ||
                trimmed.endsWith("Municipality", ignoreCase = true)
            val name = if (alreadyHasUnit || trimmed.isBlank()) trimmed else "$trimmed County"
            return if (stateCode.isNotBlank()) "$name, $stateCode" else name
        }
}

data class UsCountyEntry(
    val fips: String,
    val name: String,
    val stateCode: String
) {
    val displayTitle: String
        get() = if (stateCode.isNotBlank()) "$name, $stateCode" else name
}

data class CountyBandHolding(
    val bandKey: String,
    val bandLabel: String,
    val duplex: String,
    val totalMhz: Double,
    val mhzLabel: String,
    val markets: List<String>,
    val callsigns: List<String>,
    val downlinkMhzLabel: String = mhzLabel,
    val duplexDetailLabel: String? = null
)

data class CountyCarrierHoldings(
    val carrierKey: String,
    val carrierDisplayName: String,
    val sub6Mhz: Double,
    val mmWaveMhz: Double,
    val bands: List<CountyBandHolding>
)

sealed interface FccSpectrumUiState {
    data object Idle : FccSpectrumUiState
    data object Loading : FccSpectrumUiState
    data class Loaded(
        val county: CountyAreaInfo?,
        val coordinates: GeoPoint?,
        val activeCarrierKey: String?,
        val activeOperatorName: String,
        val plmn: String?,
        val carriers: List<CountyCarrierHoldings>,
        val datasetUpdatedDate: String?,
        val datasetSource: String?,
        val statusNote: String? = null,
        val queriedAtMs: Long = System.currentTimeMillis(),
        val txDataset: TxSpectrumDataset? = null,
        val initialTxFips: String? = null,
        val gpsCounty: CountyAreaInfo? = null,
        val usCountyIndex: List<UsCountyEntry> = emptyList()
    ) : FccSpectrumUiState

    data class Error(val message: String) : FccSpectrumUiState
}

/**
 * Resolves the user's exact 5-digit U.S. County FIPS via the official FCC Census Area API and
 * fetches real county-by-county FCC ULS spectrum holdings across all 56 U.S. states & territories
 * (no national estimates). For Texas counties (FIPS 48xxx), uses the bundled high-accuracy Texas
 * county spectrum dataset with partition, shared-channel `eff`, lease attribution, 2.5 GHz GSA
 * estimation, and county outlines.
 */
object FccSpectrumRepository {

    const val FCC_ULS_SEARCH_URL = "https://wireless2.fcc.gov/UlsApp/UlsSearch/searchLicense.jsp"
    const val SPECTRUM_TRACKER_URL = "https://www.spectrum-tracker.com/"
    const val FORWARD_PATH_URL = "https://forward-path.net/"

    private const val US_COUNTY_INDEX_BASE_PATH = "us_county_index.tsv"
    private const val FCC_COUNTY_DATASET_BASE =
        "https://raw.githubusercontent.com/bandwatch-app/BandWatch/fcc-data/counties"

    private const val CONNECT_TIMEOUT_MS = 7_500
    private const val READ_TIMEOUT_MS = 9_000

    private val PAIRED_LABEL_REGEX = Regex("""^\s*([0-9]+(?:\.[0-9]+)?)\s*[+×x]\s*([0-9]+(?:\.[0-9]+)?)\s*MHz\s*$""", RegexOption.IGNORE_CASE)

    @Volatile
    private var cachedUsCountyIndex: List<UsCountyEntry>? = null

    /**
     * Android's aapt2 automatically decompresses `.gz` files in `assets/` and strips the `.gz`
     * suffix when packaging an APK. Check the unpacked base path first, then `.gz`, and auto-detect
     * gzip magic bytes (`0x1f 0x8b`) so reads succeed both on Android devices and in JVM tests.
     */
    internal fun openAssetText(context: Context, basePath: String): String? {
        val candidates = listOf(basePath, "$basePath.gz")
        for (path in candidates) {
            val text = runCatching {
                context.assets.open(path).use { raw ->
                    readStreamAutoDecompress(raw)
                }
            }.getOrNull()
            if (text != null) return text
        }
        return null
    }

    internal fun readStreamAutoDecompress(raw: java.io.InputStream): String {
        val buffered = java.io.BufferedInputStream(raw)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val stream = if (b0 == 0x1f && b1 == 0x8b) {
            java.util.zip.GZIPInputStream(buffered)
        } else {
            buffered
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun loadUsCountyIndex(context: Context): List<UsCountyEntry> {
        cachedUsCountyIndex?.let { return it }
        synchronized(this) {
            cachedUsCountyIndex?.let { return it }
            val text = openAssetText(context, US_COUNTY_INDEX_BASE_PATH)
            val loaded = if (text != null) parseUsCountyIndexText(text) else emptyList()
            if (loaded.isNotEmpty()) {
                cachedUsCountyIndex = loaded
            }
            return loaded
        }
    }

    internal fun parseUsCountyIndexStream(stream: java.io.InputStream): List<UsCountyEntry> {
        return parseUsCountyIndexText(readStreamAutoDecompress(stream))
    }

    internal fun parseUsCountyIndexText(text: String): List<UsCountyEntry> {
        val list = mutableListOf<UsCountyEntry>()
        text.lineSequence().forEach { line ->
            val parts = line.split('\t')
            if (parts.size >= 3) {
                val fips = parts[0].trim()
                val name = parts[1].trim()
                val st = parts[2].trim()
                if (fips.length == 5 && name.isNotEmpty()) {
                    list.add(UsCountyEntry(fips = fips, name = name, stateCode = st))
                }
            }
        }
        return list
    }

    suspend fun lookupForLocation(
        context: Context,
        plmn: String?,
        operatorName: String
    ): FccSpectrumUiState = withContext(Dispatchers.IO) {
        val location = TowerLookupHelper.getBestLastKnownLocation(context)
        val activeCarrierKey = detectCarrierKey(plmn, operatorName)
        val txDataset = TxSpectrumRepository.load(context)
        val usIndex = loadUsCountyIndex(context)

        // 1. Resolve County & 5-digit County FIPS
        var county: CountyAreaInfo? = null
        var areaError: String? = null
        if (location != null) {
            val offlineTxCounty = txDataset?.findCountyAt(
                lon = location.longitude.toFloat(),
                lat = location.latitude.toFloat()
            )
            if (offlineTxCounty != null) {
                county = CountyAreaInfo(
                    countyName = offlineTxCounty.name,
                    stateCode = "TX",
                    stateName = "Texas",
                    countyFips = offlineTxCounty.fips,
                    source = "Texas County Outlines (Offline GPS)"
                )
            } else {
                val fccAreaUrl = String.format(
                    Locale.US,
                    "https://geo.fcc.gov/api/census/area?lat=%.6f&lon=%.6f&format=json",
                    location.latitude,
                    location.longitude
                )
                val areaBody = fetchHttpGet(fccAreaUrl)
                if (areaBody != null) {
                    county = parseFccAreaJson(areaBody)
                }
                if (county == null) {
                    county = fallbackGeocodeCounty(context, location)
                    if (county == null) {
                        areaError = "Could not resolve county from GPS (FCC Area API unavailable)."
                    }
                }
            }
        } else {
            areaError = "Waiting for GPS fix — enable Location to resolve your county."
        }

        buildStateForCounty(
            context = context,
            targetCounty = county,
            gpsCounty = county,
            coordinates = location,
            activeCarrierKey = activeCarrierKey,
            operatorName = operatorName,
            plmn = plmn,
            txDataset = txDataset,
            usIndex = usIndex,
            initialError = areaError
        )
    }

    suspend fun lookupForCountyEntry(
        context: Context,
        entry: UsCountyEntry,
        plmn: String?,
        operatorName: String,
        gpsCounty: CountyAreaInfo?,
        coordinates: GeoPoint?
    ): FccSpectrumUiState.Loaded = withContext(Dispatchers.IO) {
        val activeCarrierKey = detectCarrierKey(plmn, operatorName)
        val txDataset = TxSpectrumRepository.load(context)
        val usIndex = loadUsCountyIndex(context)
        val targetCounty = CountyAreaInfo(
            countyName = entry.name,
            stateCode = entry.stateCode,
            stateName = entry.stateCode,
            countyFips = entry.fips,
            source = "County Search"
        )
        buildStateForCounty(
            context = context,
            targetCounty = targetCounty,
            gpsCounty = gpsCounty,
            coordinates = coordinates,
            activeCarrierKey = activeCarrierKey,
            operatorName = operatorName,
            plmn = plmn,
            txDataset = txDataset,
            usIndex = usIndex,
            initialError = null
        )
    }

    private fun buildStateForCounty(
        context: Context,
        targetCounty: CountyAreaInfo?,
        gpsCounty: CountyAreaInfo?,
        coordinates: GeoPoint?,
        activeCarrierKey: String?,
        operatorName: String,
        plmn: String?,
        txDataset: TxSpectrumDataset?,
        usIndex: List<UsCountyEntry>,
        initialError: String?
    ): FccSpectrumUiState.Loaded {
        val fips = targetCounty?.countyFips
        val isTexasFips = fips != null && txDataset?.countiesByFips?.containsKey(fips) == true
        var carriers: List<CountyCarrierHoldings> = emptyList()
        var datasetUpdated: String? = null
        var datasetSource: String? = null
        var statusNote: String? = initialError

        if (isTexasFips && txDataset != null) {
            datasetUpdated = txDataset.ulsDate
            datasetSource = txDataset.source
            statusNote = null
        } else if (fips != null && fips.length == 5) {
            val stateFips = fips.substring(0, 2)
            val stateUrl = "$FCC_COUNTY_DATASET_BASE/$stateFips.json"
            val remoteJson = fetchHttpGet(stateUrl)
            val stateJson = remoteJson ?: loadBundledStateJson(context, stateFips)
            val loadedFromBundle = remoteJson == null && stateJson != null

            if (stateJson != null) {
                val parsed = parseCountyDatasetJson(stateJson, fips, activeCarrierKey)
                if (parsed != null) {
                    carriers = parsed.carriers
                    datasetUpdated = parsed.updated
                    datasetSource = if (loadedFromBundle) {
                        "FCC ULS Bulk Licenses (On-Device)"
                    } else {
                        parsed.source ?: "FCC ULS Bulk Licenses"
                    }
                    if (carriers.isEmpty()) {
                        statusNote = "No FCC ULS county license records matched FIPS $fips."
                    }
                } else {
                    statusNote = "County FIPS $fips not present in the FCC ULS dataset."
                }
            } else {
                statusNote = "Could not load FCC ULS county dataset for state $stateFips. Tap the external links below for county MHz lookup."
            }
        } else if (statusNote == null) {
            statusNote = "County FIPS code unavailable — search any U.S. county above or refresh once GPS responds."
        }

        return FccSpectrumUiState.Loaded(
            county = targetCounty,
            coordinates = coordinates,
            activeCarrierKey = activeCarrierKey,
            activeOperatorName = operatorName,
            plmn = plmn,
            carriers = carriers,
            datasetUpdatedDate = datasetUpdated,
            datasetSource = datasetSource,
            statusNote = statusNote,
            txDataset = txDataset,
            initialTxFips = if (isTexasFips) fips else null,
            gpsCounty = gpsCounty,
            usCountyIndex = usIndex
        )
    }

    private fun loadBundledStateJson(context: Context, stateFips: String): String? {
        return openAssetText(context, "fcc_counties/$stateFips.json")
    }

    internal fun formatDownlinkAndDetail(
        rawLabel: String,
        duplex: String,
        totalMhz: Double
    ): Pair<String, String?> {
        val trimmed = rawLabel.trim()
        val match = PAIRED_LABEL_REGEX.matchEntire(trimmed)
        if (match != null) {
            val dl = match.groupValues[1]
            val ul = match.groupValues[2]
            val dlLabel = "$dl MHz"
            val totalStr = TxSpectrumRepository.formatMhz(totalMhz)
            val detail = "Paired FDD: $dl MHz DL + $ul MHz UL (${dl}×${ul}, $totalStr MHz total)"
            return dlLabel to detail
        }
        val detail = when {
            duplex.equals("TDD", ignoreCase = true) -> "TDD (shared DL/UL): $trimmed"
            duplex.equals("FDD", ignoreCase = true) -> "FDD: $trimmed"
            else -> null
        }
        return trimmed to detail
    }

    internal fun detectCarrierKey(plmn: String?, operatorName: String): String? {
        val cleanPlmn = plmn?.trim().orEmpty()
        val op = operatorName.lowercase(Locale.US)

        return when {
            cleanPlmn == "311-480" || cleanPlmn == "310-004" || cleanPlmn == "310-012" ||
                cleanPlmn.startsWith("311-27") || cleanPlmn.startsWith("311-28") ||
                cleanPlmn.startsWith("311-48") || op.contains("verizon") || op.contains("visible") -> "verizon"

            cleanPlmn in setOf(
                "310-410", "313-100", "310-150", "310-170",
                "310-280", "310-380", "310-560", "310-680",
                "310-980", "311-180"
            ) || op.contains("at&t") || op.contains("att") || op.contains("cricket") || op.contains("firstnet") -> "att"

            cleanPlmn in setOf(
                "310-260", "310-120", "310-200", "310-210", "310-220",
                "310-230", "310-240", "310-250", "310-270", "310-310",
                "310-490", "310-660", "310-800", "311-490", "312-250"
            ) || op.contains("t-mobile") || op.contains("tmobile") || op.contains("metro") || op.contains("mint") -> "tmobile"

            cleanPlmn == "313-340" || op.contains("dish") || op.contains("boost") -> "dish"

            else -> null
        }
    }

    internal data class ParsedCountyDataset(
        val updated: String?,
        val source: String?,
        val carriers: List<CountyCarrierHoldings>
    )

    internal fun parseCountyDatasetJson(
        json: String,
        countyFips: String,
        preferredCarrierKey: String?
    ): ParsedCountyDataset? {
        val root = SimpleJson.parse(json) as? Map<*, *> ?: return null
        val updated = root["updated"]?.toString()?.takeIf { it.isNotBlank() }
        val source = root["source"]?.toString()?.takeIf { it.isNotBlank() }
        val counties = root["counties"] as? Map<*, *> ?: return null
        val countyNode = counties[countyFips] as? Map<*, *> ?: return null
        val carriersNode = countyNode["c"] as? Map<*, *> ?: return null

        val carrierDisplayNames = mapOf(
            "verizon" to "Verizon",
            "att" to "AT&T",
            "tmobile" to "T-Mobile",
            "dish" to "Dish / EchoStar"
        )

        val list = mutableListOf<CountyCarrierHoldings>()
        for ((rawKey, rawVal) in carriersNode) {
            val cKey = rawKey?.toString()?.lowercase(Locale.US) ?: continue
            val cMap = rawVal as? Map<*, *> ?: continue
            val sub6 = (cMap["sub6"] as? Number)?.toDouble() ?: 0.0
            val mmw = (cMap["mmw"] as? Number)?.toDouble() ?: 0.0
            val rawBands = cMap["bands"] as? List<*> ?: emptyList<Any>()

            val bands = rawBands.mapNotNull { item ->
                val bMap = item as? Map<*, *> ?: return@mapNotNull null
                val bKey = bMap["k"]?.toString().orEmpty()
                val bLabel = bMap["b"]?.toString().orEmpty()
                val duplex = bMap["d"]?.toString().orEmpty()
                val mhz = (bMap["m"] as? Number)?.toDouble() ?: 0.0
                val mhzLabel = bMap["l"]?.toString().orEmpty()
                val markets = (bMap["mk"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                val callsigns = (bMap["cs"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                if (bLabel.isEmpty() || mhz <= 0.0) return@mapNotNull null
                val (dlLabel, detailLabel) = formatDownlinkAndDetail(mhzLabel, duplex, mhz)
                CountyBandHolding(
                    bandKey = bKey,
                    bandLabel = bLabel,
                    duplex = duplex,
                    totalMhz = mhz,
                    mhzLabel = mhzLabel,
                    markets = markets,
                    callsigns = callsigns,
                    downlinkMhzLabel = dlLabel,
                    duplexDetailLabel = detailLabel
                )
            }

            if (bands.isNotEmpty()) {
                list.add(
                    CountyCarrierHoldings(
                        carrierKey = cKey,
                        carrierDisplayName = carrierDisplayNames[cKey] ?: cKey.replaceFirstChar { it.uppercase() },
                        sub6Mhz = sub6,
                        mmWaveMhz = mmw,
                        bands = bands
                    )
                )
            }
        }

        val canonicalOrder = listOf("verizon", "att", "tmobile", "dish")
        val sorted = list.sortedWith(
            compareByDescending<CountyCarrierHoldings> { it.carrierKey == preferredCarrierKey }
                .thenBy { canonicalOrder.indexOf(it.carrierKey).let { idx -> if (idx >= 0) idx else 99 } }
        )

        return ParsedCountyDataset(updated = updated, source = source, carriers = sorted)
    }

    internal fun parseFccAreaJson(json: String): CountyAreaInfo? {
        val root = SimpleJson.parse(json) as? Map<*, *> ?: return null
        val results = root["results"] as? List<*> ?: return null
        val first = results.firstOrNull() as? Map<*, *> ?: return null

        val countyName = first["county_name"]?.toString()?.trim().orEmpty()
        val stateCode = first["state_code"]?.toString()?.trim().orEmpty()
        val stateName = first["state_name"]?.toString()?.trim().orEmpty()
        val countyFips = first["county_fips"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }

        if (countyName.isEmpty() && stateCode.isEmpty()) return null
        return CountyAreaInfo(
            countyName = countyName,
            stateCode = stateCode,
            stateName = stateName,
            countyFips = countyFips,
            source = "FCC Census Area API"
        )
    }

    @Suppress("DEPRECATION")
    private fun fallbackGeocodeCounty(context: Context, loc: GeoPoint): CountyAreaInfo? {
        return runCatching {
            val geocoder = Geocoder(context, Locale.US)
            val addr = geocoder.getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                ?: return@runCatching null
            val county = addr.subAdminArea ?: addr.locality ?: return@runCatching null
            val state = addr.adminArea.orEmpty()
            CountyAreaInfo(
                countyName = county,
                stateCode = state,
                stateName = state,
                countyFips = null,
                source = "Device Geocoder"
            )
        }.getOrNull()
    }

    private fun fetchHttpGet(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "BandWatch-Android/2.3.0")
            }
            val code = conn!!.responseCode
            if (code !in 200..299) return@runCatching null
            BufferedReader(InputStreamReader(conn!!.inputStream)).use { reader ->
                reader.readText()
            }
        }.getOrNull().also {
            conn?.disconnect()
        }
    }
}

/**
 * Minimal zero-dependency JSON parser so FCC JSON responses parse identically on Android and in
 * pure JVM unit tests without requiring org.json test stubs.
 */
internal object SimpleJson {
    fun parse(input: String): Any? = runCatching {
        val parser = Parser(input)
        parser.parseValue()
    }.getOrNull()

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= s.length) return null
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (pos < s.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (pos < s.length && s[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else {
                    if (pos < s.length && s[pos] == '}') pos++
                    break
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                list.add(parseValue())
                skipWhitespace()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else {
                    if (pos < s.length && s[pos] == ']') pos++
                    break
                }
            }
            return list
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') break
                if (c == '\\' && pos < s.length) {
                    when (val esc = s[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= s.length) {
                                val hex = s.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseLiteral(expected: String, result: Any?): Any? {
            if (s.startsWith(expected, pos)) {
                pos += expected.length
                return result
            }
            throw IllegalArgumentException("Unexpected literal at $pos")
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < s.length && s[pos] in "-+0123456789.eE") pos++
            val raw = s.substring(start, pos)
            return if (raw.contains('.') || raw.contains('e') || raw.contains('E')) {
                raw.toDouble()
            } else {
                raw.toLong()
            }
        }

        private fun skipWhitespace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
