package com.bandwatch.signal.data

import android.content.Context

/** One county outline. Each ring is [lon0, lat0, lon1, lat1, ...]. Holes are rings too. */
class CountyShape(val fips: String, val rings: List<FloatArray>) {
    val minLon = rings.minOf { ring -> ring.filterIndexed { i, _ -> i % 2 == 0 }.min() }
    val maxLon = rings.maxOf { ring -> ring.filterIndexed { i, _ -> i % 2 == 0 }.max() }
    val minLat = rings.minOf { ring -> ring.filterIndexed { i, _ -> i % 2 == 1 }.min() }
    val maxLat = rings.maxOf { ring -> ring.filterIndexed { i, _ -> i % 2 == 1 }.max() }

    fun contains(lon: Float, lat: Float): Boolean {
        if (lon < minLon || lon > maxLon || lat < minLat || lat > maxLat) return false
        var inside = false
        for (ring in rings) {
            var j = ring.size - 2
            for (i in ring.indices step 2) {
                val crosses = (ring[i + 1] > lat) != (ring[j + 1] > lat)
                if (crosses && lon < (ring[j] - ring[i]) * (lat - ring[i + 1]) / (ring[j + 1] - ring[i + 1]) + ring[i]) {
                    inside = !inside
                }
                j = i
            }
        }
        return inside
    }
}

/** Every county outline in one state or territory. */
class StateShapes(val stateFips: String, val counties: List<CountyShape>) {
    val minLon = counties.minOf { it.minLon }
    val maxLon = counties.maxOf { it.maxLon }
    val minLat = counties.minOf { it.minLat }
    val maxLat = counties.maxOf { it.maxLat }

    fun countyAt(lon: Float, lat: Float): CountyShape? = counties.firstOrNull { it.contains(lon, lat) }
}

/** Reads the outlines that tools/build_county_shapes.py writes to `assets/county_shapes`. */
object CountyShapesRepository {
    private const val UNITS_PER_DEGREE = 10_000f

    @Volatile
    private var allStates: List<StateShapes>? = null

    fun load(context: Context, stateFips: String): StateShapes? =
        allStates?.firstOrNull { it.stateFips == stateFips }
            ?: FccSpectrumRepository.openAssetText(context, "county_shapes/$stateFips.tsv")?.let { parse(stateFips, it) }

    /** FIPS code of the county at a location, or null outside the US. Works without a connection. */
    fun countyAt(context: Context, lon: Float, lat: Float): String? {
        val states = allStates ?: FccSpectrumRepository.loadUsCountyIndex(context).map { it.fips.take(2) }.distinct()
            .mapNotNull { load(context, it) }.also { allStates = it }
        // Alaska's outlines run past -180 to keep the Aleutians in one piece.
        return countyAt(states, lon, lat) ?: countyAt(states, lon - 360f, lat)
    }

    internal fun countyAt(states: List<StateShapes>, lon: Float, lat: Float): String? =
        states.firstNotNullOfOrNull { it.countyAt(lon, lat)?.fips }

    internal fun parse(stateFips: String, text: String): StateShapes? {
        val counties = text.lineSequence().filter { it.isNotBlank() }.map { line ->
            CountyShape(
                fips = line.substringBefore('\t'),
                rings = line.substringAfter('\t').split('|').map(::parseRing)
            )
        }.toList()
        return if (counties.isEmpty()) null else StateShapes(stateFips, counties)
    }

    /** The first point is as is. Later ones are the change from the point before. */
    private fun parseRing(text: String): FloatArray {
        val numbers = text.split(' ')
        val ring = FloatArray(numbers.size)
        var lon = 0
        var lat = 0
        for (i in 0 until numbers.size - 1 step 2) {
            lon += numbers[i].toInt()
            lat += numbers[i + 1].toInt()
            ring[i] = lon / UNITS_PER_DEGREE
            ring[i + 1] = lat / UNITS_PER_DEGREE
        }
        return ring
    }
}
