package com.bandwatch.signal.util

import android.os.Build
import com.bandwatch.signal.BuildConfig
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot

/**
 * Plain text summary of what this phone's modem tells Android, for testers to send back.
 * Leaves out cell IDs, tower IDs, tracking areas and location, because they show where the tester is.
 */
object ModemReport {

    fun forThisPhone(snapshot: CellularSnapshot): String {
        val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
        } else {
            Build.HARDWARE
        }
        return build(
            snapshot = snapshot,
            phone = "${Build.MANUFACTURER} ${Build.MODEL}",
            chip = chip,
            modem = runCatching { Build.getRadioVersion() }.getOrNull(),
            android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    fun build(
        snapshot: CellularSnapshot,
        phone: String,
        chip: String,
        modem: String?,
        android: String
    ): String = buildList {
        add("BandWatch ${BuildConfig.VERSION_NAME} modem report")
        add("Phone: $phone")
        add("Chip: $chip")
        add("Modem: ${modem?.takeIf { it.isNotBlank() } ?: "not reported"}")
        add("Android: $android")
        add("Carrier: ${snapshot.operatorName} (${snapshot.plmn ?: "no PLMN"})")
        add("Mode: ${snapshot.mode.badge}")
        add("Android says: ${snapshot.dataNetworkTypeName}, override ${snapshot.overrideNetworkTypeName}")
        add("Wi-Fi Calling: ${if (snapshot.isWifiCalling) "yes" else "no"}")
        add("Data session: ${snapshot.dataSession.name.lowercase()}")
        add("5G cell hidden: ${if (snapshot.modemHidNrCellInNsa) "yes" else "no"}")
        snapshot.hiddenNrSignal?.let {
            add("Hidden 5G signal: RSRP ${it.rsrpDbm.orDash()}, RSRQ ${it.rsrqDb.orDash()}, SINR ${it.sinrDb.orDash()}")
        }
        add("Carrier widths (kHz): ${snapshot.carrierBandwidthsKhz.joinToString().ifEmpty { "none" }}")
        snapshot.primaryCell?.let { add("Primary: ${describe(it)}") }
        snapshot.secondaryCells.forEach { add("Secondary: ${describe(it)}") }
        if (snapshot.channels.isNotEmpty() || snapshot.bearers.isNotEmpty()) {
            snapshot.channels.forEach {
                add(
                    "Shizuku carrier: ${it.tech.shortLabel} band ${it.bandNumber.orDash()}, " +
                        "channel ${it.channelNumber.orDash()}, width ${it.widthKhz.orDash()} kHz"
                )
            }
            add("Shizuku QCI: ${snapshot.qciLabel ?: "none"}")
        }
        snapshot.radioDataNotes.forEach { add("Shizuku data: $it") }
        snapshot.radioDetailsError?.let { add("Shizuku error: $it") }
        snapshot.wifi?.let { w ->
            val parts = listOfNotNull(
                w.standardLabel,
                w.bandAndWidthLabel,
                w.channel?.let { "Ch $it" },
                w.rssiDbm?.let { "$it dBm" },
                w.speedLabel
            )
            add("Wi-Fi: ${parts.joinToString(", ")}")
        }
        add("Neighbors: ${snapshot.neighborCells.size}")
    }.joinToString("\n")

    private fun describe(cell: CellSnapshot): String =
        "${cell.tech.shortLabel} ${cell.bandSummary}, ${cell.channelLabel} ${cell.channelNumber.orDash()}, " +
            "width ${cell.bandwidthKhz.orDash()} kHz, RSRP ${cell.rsrpDbm.orDash()}, " +
            "RSRQ ${cell.rsrqDb.orDash()}, SINR ${cell.sinrDb.orDash()}, " +
            "PCI ${if (cell.pci != null) "yes" else "no"}, cell ID ${if (cell.cellId != null) "yes" else "no"}"

    private fun Int?.orDash(): String = this?.toString() ?: "-"
}
