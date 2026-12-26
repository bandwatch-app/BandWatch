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

sealed interface FccSpectrumUiState {
    data object Idle : FccSpectrumUiState
    data object Loading : FccSpectrumUiState
    data class Loaded(
        val county: CountyAreaInfo?,
        /** The county the phone is in. Differs from [county] after a search or a tap on the map. */
        val gpsCounty: CountyAreaInfo? = null,
        /** Null when the county is unknown. */
        val spectrum: StateSpectrum? = null,
        /** Why there is nothing to show. */
        val statusNote: String? = null,
        val usCountyIndex: List<UsCountyEntry> = emptyList()
    ) : FccSpectrumUiState

    data class Error(val message: String) : FccSpectrumUiState
}

/**
 * Finds the phone's county and loads that state's spectrum. The county comes from the outlines in the app, then
 * from the FCC's area lookup. The spectrum comes from the `fcc-data` branch, then from the copy in the app.
 */
object FccSpectrumRepository {

    private const val US_COUNTY_INDEX_BASE_PATH = "us_county_index.tsv"
    private const val SPECTRUM_DATA_URL =
        "https://raw.githubusercontent.com/bandwatch-app/BandWatch/fcc-data/spectrum"

    private const val CONNECT_TIMEOUT_MS = 7_500
    private const val READ_TIMEOUT_MS = 9_000

    /** The last state read, so tapping around the map doesn't download it again. Refreshing clears it. */
    @Volatile
    private var cachedState: StateSpectrum? = null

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

    suspend fun lookupForLocation(context: Context): FccSpectrumUiState = withContext(Dispatchers.IO) {
        cachedState = null
        val location = TowerLookupHelper.getBestLastKnownLocation(context)
        val index = loadUsCountyIndex(context)
        val county = location?.let { findCounty(context, it, index) }
        loadCounty(
            context = context,
            county = county,
            gpsCounty = county,
            index = index,
            noCountyNote = if (location == null) {
                "Waiting for GPS. Turn on Location, or search for a county."
            } else {
                "Couldn't tell which county you're in. Refresh, or search for a county."
            }
        )
    }

    suspend fun lookupForCountyEntry(
        context: Context,
        entry: UsCountyEntry,
        gpsCounty: CountyAreaInfo?
    ): FccSpectrumUiState.Loaded = withContext(Dispatchers.IO) {
        loadCounty(context, entry.toArea(), gpsCounty, loadUsCountyIndex(context), noCountyNote = null)
    }

    private fun UsCountyEntry.toArea() =
        CountyAreaInfo(countyName = name, stateCode = stateCode, stateName = stateCode, countyFips = fips, source = "County list")

    private fun findCounty(context: Context, location: GeoPoint, index: List<UsCountyEntry>): CountyAreaInfo? {
        val offline = CountyShapesRepository.countyAt(context, location.longitude.toFloat(), location.latitude.toFloat())
        index.firstOrNull { it.fips == offline }?.let { return it.toArea() }
        // The outlines are simplified, so a spot on the coast can fall just outside them.
        val url = String.format(
            Locale.US,
            "https://geo.fcc.gov/api/census/area?lat=%.6f&lon=%.6f&format=json",
            location.latitude,
            location.longitude
        )
        return fetchHttpGet(url)?.let { parseFccAreaJson(it) } ?: fallbackGeocodeCounty(context, location)
    }

    private fun loadCounty(
        context: Context,
        county: CountyAreaInfo?,
        gpsCounty: CountyAreaInfo?,
        index: List<UsCountyEntry>,
        noCountyNote: String?
    ): FccSpectrumUiState.Loaded {
        val fips = county?.countyFips?.takeIf { it.length == 5 }
        val spectrum = fips?.let { loadState(context, it.take(2)) }?.takeIf { fips in it.counties }
        return FccSpectrumUiState.Loaded(
            county = county,
            gpsCounty = gpsCounty,
            spectrum = spectrum,
            statusNote = when {
                fips == null -> noCountyNote ?: "Couldn't tell which county this is. Search for it instead."
                spectrum == null -> "There's no spectrum data for this county."
                else -> null
            },
            usCountyIndex = index
        )
    }

    private fun loadState(context: Context, stateFips: String): StateSpectrum? {
        cachedState?.takeIf { it.stateFips == stateFips }?.let { return it }
        val online = fetchHttpGet("$SPECTRUM_DATA_URL/$stateFips.json")?.let { StateSpectrum.parse(stateFips, it) }
        return (online ?: StateSpectrum.loadBundled(context, stateFips))?.also { cachedState = it }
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
