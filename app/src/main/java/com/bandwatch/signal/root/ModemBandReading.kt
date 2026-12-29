package com.bandwatch.signal.root

import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.RadioChannel
import com.bandwatch.signal.rf.RfBandLookup

/** Serving-cell layouts commonly supported by Quectel LTE and 5G modems. */
internal object ModemBandReading {
    const val COMMAND = "+QENG=\"servingcell\""
    private val lteWidthsKhz = listOf(1_400, 3_000, 5_000, 10_000, 15_000, 20_000)
    private val registeredStates = setOf("NOCONN", "CONNECT")

    fun parse(lines: List<String>): List<RadioChannel> {
        val rows = lines.filter { it.startsWith("+QENG:") }.map { line ->
            line.substringAfter(':').split(',').map { it.trim().removeSurrounding("\"") }
        }
        val header = rows.firstOrNull { it.firstOrNull() == "servingcell" } ?: return emptyList()
        if (header.getOrNull(1) !in registeredStates) return emptyList()

        return rows.mapNotNull { row ->
            val fields = if (row == header) row.drop(2) else row
            val rat = fields.firstOrNull()
            val tech = when (rat) {
                "LTE" -> NetworkTech.LTE
                "NR5G-SA", "NR5G-NSA" -> NetworkTech.NR
                else -> return@mapNotNull null
            }
            val channelIndex = if (tech == NetworkTech.LTE) 6 else 7
            val channel = fields.getOrNull(channelIndex)?.toIntOrNull()?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val band = fields.getOrNull(channelIndex + 1)?.toIntOrNull()?.takeIf { it in 1..1024 }
                ?: return@mapNotNull null
            if (!RfBandLookup.matchesReportedChannel(tech, band, channel)) return@mapNotNull null
            val width = if (tech == NetworkTech.LTE) {
                fields.getOrNull(9)?.toIntOrNull()?.let(lteWidthsKhz::getOrNull)
            } else {
                null // Quectel firmware generations use different NR width encodings.
            }
            RadioChannel(tech, rat != "NR5G-NSA", band, width, channel)
        }.distinct()
    }
}
