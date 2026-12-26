package com.bandwatch.signal.model

import com.bandwatch.signal.rf.RfBandLookup
import org.json.JSONArray
import org.json.JSONObject

/** One carrier the phone is using right now. */
data class RadioChannel(
    val tech: NetworkTech,
    val isPrimary: Boolean,
    val bandNumber: Int?,
    val widthKhz: Int?,
    val channelNumber: Int?
) {
    val band: BandInfo?
        get() {
            val bands = bandNumber?.let { intArrayOf(it) }
            return when (tech) {
                NetworkTech.NR -> RfBandLookup.resolveNr(channelNumber, bands).first
                NetworkTech.LTE -> RfBandLookup.resolveLte(channelNumber, bands).first
                else -> null
            }
        }
}

/** Priority class of a data connection: QCI on 4G and NSA, 5QI on SA. */
data class BearerQos(val isIms: Boolean, val value: Int, val is5qi: Boolean) {
    val label: String
        get() = (if (isIms) "IMS" else if (is5qi) "5QI" else "QCI") + " $value"
}

/** What only a phone's own apps can read, passed on by Shizuku. */
data class RadioDetails(
    val channels: List<RadioChannel> = emptyList(),
    val bearers: List<BearerQos> = emptyList(),
    val error: String? = null,
    /** What Android sent about each data connection, for the modem report. */
    val dataNotes: List<String> = emptyList()
) {
    fun toJson(): String = JSONObject()
        .put("channels", JSONArray(channels.map {
            JSONObject()
                .put("tech", it.tech.name)
                .put("primary", it.isPrimary)
                .putOpt("band", it.bandNumber)
                .putOpt("width", it.widthKhz)
                .putOpt("channel", it.channelNumber)
        }))
        .put("bearers", JSONArray(bearers.map {
            JSONObject().put("ims", it.isIms).put("value", it.value).put("5qi", it.is5qi)
        }))
        .putOpt("error", error)
        .put("dataNotes", JSONArray(dataNotes))
        .toString()

    companion object {
        fun fromJson(json: String): RadioDetails {
            val root = JSONObject(json)
            return RadioDetails(
                channels = root.getJSONArray("channels").objects().map {
                    RadioChannel(
                        tech = NetworkTech.valueOf(it.getString("tech")),
                        isPrimary = it.getBoolean("primary"),
                        bandNumber = it.intOrNull("band"),
                        widthKhz = it.intOrNull("width"),
                        channelNumber = it.intOrNull("channel")
                    )
                },
                bearers = root.getJSONArray("bearers").objects().map {
                    BearerQos(it.getBoolean("ims"), it.getInt("value"), it.getBoolean("5qi"))
                },
                error = if (root.has("error")) root.getString("error") else null,
                dataNotes = root.getJSONArray("dataNotes").let { notes -> List(notes.length()) { notes.getString(it) } }
            )
        }

        private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

        private fun JSONObject.intOrNull(key: String): Int? = if (has(key)) getInt(key) else null
    }
}

/**
 * Adds what Shizuku reported. It names every carrier with its width, and fills in the 5G band
 * when the phone leaves the 5G cell out of its normal answer.
 */
fun CellularSnapshot.withRadioDetails(details: RadioDetails?): CellularSnapshot {
    if (details == null) return this
    val channels = details.channels.let { reported ->
        val loneNrCell = secondaryCells.singleOrNull { it.tech == NetworkTech.NR }
            ?.takeIf { reported.count { it.tech == NetworkTech.NR } == 1 }
        reported.map { it.filledFrom(if (it.isPrimary) primaryCell else loneNrCell) }
    }
    val hiddenNr = channels.firstOrNull { it.tech == NetworkTech.NR && it.band != null }
        ?.takeIf { modemHidNrCellInNsa }
    val nrCell = hiddenNr?.let {
        CellSnapshot(
            tech = NetworkTech.NR,
            role = CellConnectionRole.SECONDARY_SERVING,
            isRegistered = false,
            band = it.band,
            channelNumber = it.channelNumber,
            frequencyMhz = it.band?.frequencyMhz,
            rsrpDbm = hiddenNrSignal?.rsrpDbm,
            rsrqDb = hiddenNrSignal?.rsrqDb,
            sinrDb = hiddenNrSignal?.sinrDb
        )
    }
    val widths = channels.mapNotNull { it.widthKhz }
    return copy(
        primaryCell = primaryCell?.withChannelWidth(channels),
        secondaryCells = (secondaryCells + listOfNotNull(nrCell)).map { it.withChannelWidth(channels) },
        modemHidNrCellInNsa = modemHidNrCellInNsa && nrCell == null,
        hiddenNrSignal = hiddenNrSignal.takeIf { nrCell == null },
        carrierBandwidthsKhz = widths.takeIf { it.isNotEmpty() && it.size == channels.size } ?: carrierBandwidthsKhz,
        channels = channels,
        bearers = details.bearers,
        radioDetailsError = details.error,
        radioDataNotes = details.dataNotes
    )
}

/** Samsungs can leave blanks in a carrier that Android's normal answer for the same [cell] fills in. */
private fun RadioChannel.filledFrom(cell: CellSnapshot?): RadioChannel {
    if (cell == null || cell.tech != tech) return this
    if (bandNumber != null && bandNumber != cell.band?.number) return this
    return copy(
        bandNumber = bandNumber ?: cell.band?.number,
        widthKhz = widthKhz ?: cell.bandwidthKhz,
        channelNumber = channelNumber ?: cell.channelNumber
    )
}

private fun CellSnapshot.withChannelWidth(channels: List<RadioChannel>): CellSnapshot {
    val sameBand = channels.filter { it.tech == tech && it.bandNumber != null && it.bandNumber == band?.number }
    // A band can carry two channels. Without a matching channel number, only a lone one is certain.
    val match = sameBand.firstOrNull { it.channelNumber != null && it.channelNumber == channelNumber }
        ?: sameBand.singleOrNull()
        ?: sameBand.singleOrNull { it.isPrimary && role == CellConnectionRole.PRIMARY_SERVING }
    return match?.widthKhz?.let { copy(bandwidthKhz = it) } ?: this
}
