package com.bandwatch.signal.data

import android.content.Context
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.rf.NetworkOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TowerSiteIdentity(
    val siteKey: String,
    val siteIdLabel: String,
    val plmn: String?,
    val carrierName: String
)

data class TowerNote(
    val siteKey: String,
    val siteIdLabel: String,
    val plmn: String?,
    val carrierName: String,
    val name: String,
    val note: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Local persistent store for user-defined tower/site labels and notes (e.g. "Home Site").
 * Keys sites by PLMN + physical tower ID (eNB for LTE/NSA anchor, gNB for 5G SA, or Cell ID
 * fallback) so all sectors and bands on the same macro/small-cell site share one label.
 */
class TowerNoteStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _notes = MutableStateFlow(load())
    val notes: StateFlow<Map<String, TowerNote>> = _notes.asStateFlow()

    private fun load(): Map<String, TowerNote> {
        val raw = prefs.getString(KEY_NOTES_JSON, null) ?: return emptyMap()
        return deserialize(raw)
    }

    fun saveNote(
        identity: TowerSiteIdentity,
        name: String,
        note: String
    ) {
        val cleanName = name.trim()
        val cleanNote = note.trim()
        if (cleanName.isEmpty() && cleanNote.isEmpty()) {
            deleteNote(identity.siteKey)
            return
        }
        val entry = TowerNote(
            siteKey = identity.siteKey,
            siteIdLabel = identity.siteIdLabel,
            plmn = identity.plmn,
            carrierName = identity.carrierName,
            name = cleanName.ifEmpty { identity.siteIdLabel },
            note = cleanNote,
            updatedAtMs = System.currentTimeMillis()
        )
        val updated = LinkedHashMap(_notes.value)
        updated[identity.siteKey] = entry
        persist(updated)
    }

    fun deleteNote(siteKey: String) {
        if (!_notes.value.containsKey(siteKey)) return
        val updated = LinkedHashMap(_notes.value)
        updated.remove(siteKey)
        persist(updated)
    }

    private fun persist(map: Map<String, TowerNote>) {
        prefs.edit().putString(KEY_NOTES_JSON, serialize(map)).apply()
        _notes.value = map
    }

    companion object {
        private const val PREFS_NAME = "bandwatch_tower_notes"
        private const val KEY_NOTES_JSON = "tower_notes_v1"

        fun resolveActiveSite(snapshot: CellularSnapshot): TowerSiteIdentity? {
            val candidates = buildList {
                snapshot.primaryCell?.let { add(it) }
                addAll(snapshot.secondaryCells)
            }
            for (cell in candidates) {
                val id = buildSiteIdentity(
                    plmn = cell.plmn ?: snapshot.plmn,
                    carrierName = snapshot.operatorName,
                    cell = cell
                )
                if (id != null) return id
            }
            return null
        }

        fun buildSiteIdentity(
            plmn: String?,
            carrierName: String,
            cell: CellSnapshot?
        ): TowerSiteIdentity? {
            if (cell == null) return null
            val cleanPlmn = plmn?.trim()?.takeIf { it.isNotEmpty() }
            val plmnPrefix = cleanPlmn ?: "UNK"
            return when {
                cell.tech == NetworkTech.LTE && cell.enbId != null -> TowerSiteIdentity(
                    siteKey = "$plmnPrefix:ENB:${cell.enbId}",
                    siteIdLabel = "eNB ${cell.enbId}",
                    plmn = cleanPlmn,
                    carrierName = carrierName
                )
                cell.tech == NetworkTech.NR && cell.gnbId24 != null -> TowerSiteIdentity(
                    siteKey = "$plmnPrefix:GNB:${cell.gnbId24}",
                    siteIdLabel = "gNB ${cell.gnbId24}",
                    plmn = cleanPlmn,
                    carrierName = carrierName
                )
                cell.cellId != null -> TowerSiteIdentity(
                    siteKey = "$plmnPrefix:CID:${cell.cellId}",
                    siteIdLabel = "Cell ${cell.cellId}",
                    plmn = cleanPlmn,
                    carrierName = carrierName
                )
                else -> null
            }
        }

        internal fun serialize(notes: Map<String, TowerNote>): String {
            val sb = StringBuilder()
            sb.append('[')
            var first = true
            for (item in notes.values) {
                if (!first) sb.append(',')
                first = false
                sb.append('{')
                sb.append("\"k\":").append(jsonString(item.siteKey)).append(',')
                sb.append("\"id\":").append(jsonString(item.siteIdLabel)).append(',')
                sb.append("\"p\":").append(item.plmn?.let { jsonString(it) } ?: "null").append(',')
                sb.append("\"c\":").append(jsonString(item.carrierName)).append(',')
                sb.append("\"n\":").append(jsonString(item.name)).append(',')
                sb.append("\"d\":").append(jsonString(item.note)).append(',')
                sb.append("\"t\":").append(item.updatedAtMs)
                sb.append('}')
            }
            sb.append(']')
            return sb.toString()
        }

        internal fun deserialize(json: String): Map<String, TowerNote> {
            val list = SimpleJson.parse(json) as? List<*> ?: return emptyMap()
            val out = linkedMapOf<String, TowerNote>()
            for (raw in list) {
                val m = raw as? Map<*, *> ?: continue
                val key = m["k"]?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val idLabel = m["id"]?.toString().orEmpty()
                val plmn = m["p"]?.toString()?.takeIf { it.isNotBlank() }
                val carrier = m["c"]?.toString().orEmpty()
                val name = m["n"]?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val note = m["d"]?.toString().orEmpty()
                val ts = (m["t"] as? Number)?.toLong() ?: 0L
                out[key] = TowerNote(
                    siteKey = key,
                    siteIdLabel = idLabel,
                    plmn = plmn,
                    carrierName = NetworkOwner.displayName(plmn, carrier),
                    name = name,
                    note = note,
                    updatedAtMs = ts
                )
            }
            return out
        }

        internal fun jsonString(value: String): String {
            val sb = StringBuilder(value.length + 2)
            sb.append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch < ' ') {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
            sb.append('"')
            return sb.toString()
        }
    }
}
