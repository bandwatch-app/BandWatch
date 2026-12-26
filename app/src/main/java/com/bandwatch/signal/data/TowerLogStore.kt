package com.bandwatch.signal.data

import android.content.Context
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.rf.NetworkOwner
import com.bandwatch.signal.util.GeoFix
import com.bandwatch.signal.util.TowerLookupHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the phone was connected to, and where it was, when the user tapped the log button. */
data class TowerSighting(
    val id: Long,
    val timeMs: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Double? = null,
    val carrier: String,
    val plmn: String? = null,
    val network: String,
    val enbId: Long? = null,
    val sectorId: Long? = null,
    val gnbId: Long? = null,
    val cellId: Long? = null,
    val tac: Long? = null,
    val bands: String,
    val rsrpDbm: Long? = null,
    val cells: String,
    val note: String = ""
) {
    val mapsUrl: String?
        get() = if (latitude != null && longitude != null) {
            TowerLookupHelper.buildGoogleMapsUrl(latitude, longitude)
        } else {
            null
        }

    /** Read from [cells], so entries saved by older versions have them too. */
    val lteRsrpDbm: Int?
        get() = rsrpOf(NetworkTech.LTE)

    val nrRsrpDbm: Int?
        get() = rsrpOf(NetworkTech.NR)

    private fun rsrpOf(tech: NetworkTech): Int? = cells.split(" | ")
        .filter { it.startsWith("${tech.name} ") }
        .firstNotNullOfOrNull { cell -> RSRP_TEXT.find(cell)?.groupValues?.get(1)?.toIntOrNull() }

    val siteLabel: String?
        get() = towerIdLabel ?: cellId?.let { "Cell $it" }

    val towerIdLabel: String?
        get() = enbId?.let { "eNB $it" } ?: gnbId?.let { "gNB $it" }

    /** Adds the fix, unless it is too old or too new to be where this sighting happened. */
    fun withFix(fix: GeoFix?): TowerSighting =
        if (fix == null || abs(fix.timestampMs - timeMs) > MAX_FIX_AGE_MS) {
            this
        } else {
            copy(
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracyMeters?.toDouble()
            )
        }

    companion object {
        /** A car covers about half a mile in this time at highway speed. */
        const val MAX_FIX_AGE_MS = 30_000L

        private val RSRP_TEXT = Regex("RSRP (-?\\d+)")

        fun from(snapshot: CellularSnapshot, timeMs: Long, id: Long = timeMs): TowerSighting {
            val serving = snapshot.activeServingCells
            val lte = serving.firstOrNull { it.enbId != null }
            val nr = serving.firstOrNull { it.gnbId != null }
            val hiddenNr = if (snapshot.modemHidNrCellInNsa) {
                "NR band hidden" + (snapshot.hiddenNrSignal?.rsrpDbm?.let { " RSRP $it" } ?: "")
            } else {
                null
            }
            return TowerSighting(
                id = id,
                timeMs = timeMs,
                carrier = snapshot.operatorName,
                plmn = snapshot.plmn,
                network = snapshot.mode.badge,
                enbId = lte?.enbId?.toLong(),
                sectorId = lte?.sectorId?.toLong(),
                gnbId = nr?.gnbId,
                cellId = snapshot.primaryCell?.cellId,
                tac = snapshot.primaryCell?.tac?.toLong(),
                bands = snapshot.combinedBandText,
                rsrpDbm = snapshot.displaySignalDbm?.toLong(),
                cells = (serving.map { describe(it) } + listOfNotNull(hiddenNr)).joinToString(" | ")
            )
        }

        private fun describe(cell: CellSnapshot): String = listOfNotNull(
            if (cell.tech == NetworkTech.NR) "NR" else cell.tech.name,
            cell.bandSummary,
            cell.channelNumber?.let { "${cell.channelLabel} $it" },
            cell.pci?.let { "PCI $it" },
            cell.primarySignalDbm?.let { "RSRP $it" },
            cell.rsrqDb?.let { "RSRQ $it" },
            cell.sinrDb?.let { "SINR $it" },
            cell.timingAdvance?.let { "TA $it" }
        ).joinToString(" ")
    }
}

/** Keeps the tower log on the phone, newest first. */
class TowerLogStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _sightings = MutableStateFlow(
        prefs.getString(KEY_LOG_JSON, null)?.let { deserialize(it) }.orEmpty()
    )
    val sightings: StateFlow<List<TowerSighting>> = _sightings.asStateFlow()

    fun add(snapshot: CellularSnapshot, fix: GeoFix?, nowMs: Long = System.currentTimeMillis()): TowerSighting {
        // Two quick taps can land in the same millisecond, so keep IDs unique.
        val id = maxOf(nowMs, (_sightings.value.maxOfOrNull { it.id } ?: 0L) + 1)
        val sighting = TowerSighting.from(snapshot, nowMs, id).withFix(fix)
        persist(listOf(sighting) + _sightings.value)
        return sighting
    }

    fun attachFix(id: Long, fix: GeoFix?) = update(id) { it.withFix(fix) }

    fun setNote(id: Long, note: String) = update(id) { it.copy(note = note.trim()) }

    fun delete(id: Long) = persist(_sightings.value.filter { it.id != id })

    fun clear() = persist(emptyList())

    private fun update(id: Long, change: (TowerSighting) -> TowerSighting) =
        persist(_sightings.value.map { if (it.id == id) change(it) else it })

    private fun persist(list: List<TowerSighting>) {
        prefs.edit().putString(KEY_LOG_JSON, serialize(list)).apply()
        _sightings.value = list
    }

    companion object {
        private const val PREFS_NAME = "bandwatch_tower_log"
        private const val KEY_LOG_JSON = "tower_log_v1"

        internal fun serialize(list: List<TowerSighting>): String = list.joinToString(",", "[", "]") { s ->
            listOf(
                "id" to s.id,
                "time" to s.timeMs,
                "lat" to s.latitude,
                "lon" to s.longitude,
                "acc" to s.accuracyMeters,
                "carrier" to s.carrier,
                "plmn" to s.plmn,
                "network" to s.network,
                "enb" to s.enbId,
                "sector" to s.sectorId,
                "gnb" to s.gnbId,
                "cell" to s.cellId,
                "tac" to s.tac,
                "bands" to s.bands,
                "rsrp" to s.rsrpDbm,
                "cells" to s.cells,
                "note" to s.note
            ).filter { it.second != null }.joinToString(",", "{", "}") { (key, value) ->
                "\"$key\":" + if (value is String) TowerNoteStore.jsonString(value) else value.toString()
            }
        }

        internal fun deserialize(json: String): List<TowerSighting> {
            val list = SimpleJson.parse(json) as? List<*> ?: return emptyList()
            return list.mapNotNull { raw ->
                val m = raw as? Map<*, *> ?: return@mapNotNull null
                fun long(key: String) = (m[key] as? Number)?.toLong()
                fun double(key: String) = (m[key] as? Number)?.toDouble()
                fun text(key: String) = m[key] as? String
                val time = long("time") ?: return@mapNotNull null
                TowerSighting(
                    id = long("id") ?: time,
                    timeMs = time,
                    latitude = double("lat"),
                    longitude = double("lon"),
                    accuracyMeters = double("acc"),
                    carrier = NetworkOwner.displayName(text("plmn"), text("carrier").orEmpty()),
                    plmn = text("plmn"),
                    network = text("network").orEmpty(),
                    enbId = long("enb"),
                    sectorId = long("sector"),
                    gnbId = long("gnb"),
                    cellId = long("cell"),
                    tac = long("tac"),
                    bands = text("bands").orEmpty(),
                    rsrpDbm = long("rsrp"),
                    cells = text("cells").orEmpty(),
                    note = text("note").orEmpty()
                )
            }
        }

        private val CSV_HEADER = listOf(
            "timestamp", "latitude", "longitude", "gps_accuracy_m", "maps_link", "carrier", "plmn", "network",
            "enb_id", "sector_id", "gnb_id", "cell_id", "tac", "bands",
            "lte_rsrp_dbm", "nr_rsrp_dbm", "cells", "note", "market_vendor"
        )

        fun toCsv(
            list: List<TowerSighting>,
            zone: ZoneId = ZoneId.systemDefault(),
            marketVendor: (TowerSighting) -> String? = { null }
        ): String =
            (listOf(CSV_HEADER) + list.map { s ->
                listOf(
                    DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                        Instant.ofEpochMilli(s.timeMs).truncatedTo(ChronoUnit.SECONDS).atZone(zone)
                    ),
                    s.latitude, s.longitude, s.accuracyMeters?.let { Math.round(it) }, s.mapsUrl,
                    s.carrier, s.plmn, s.network,
                    s.enbId, s.sectorId, s.gnbId, s.cellId, s.tac,
                    s.bands, s.lteRsrpDbm, s.nrRsrpDbm, s.cells, s.note, marketVendor(s)
                )
            }).joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",") { csvField(it) } }

        private fun csvField(value: Any?): String {
            if (value == null) return ""
            if (value !is String) return value.toString()
            // A leading quote mark stops spreadsheets from running text as a formula.
            val safe = if (value.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + safe.replace("\"", "\"\"") + "\""
            } else {
                safe
            }
        }
    }
}
