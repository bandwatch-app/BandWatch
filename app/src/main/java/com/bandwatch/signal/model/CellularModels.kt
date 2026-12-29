package com.bandwatch.signal.model

import com.bandwatch.signal.rf.DataSession
import com.bandwatch.signal.rf.NetworkModeResolver
import com.bandwatch.signal.rf.NetworkOwner
import java.util.Locale

enum class NetworkTech(val shortLabel: String) {
    NR("5G NR"),
    LTE("4G LTE"),
    WCDMA("3G UMTS"),
    GSM("2G GSM"),
    UNKNOWN("Unknown")
}

enum class DuplexMode(val label: String) {
    FDD("FDD"),
    TDD("TDD"),
    SDL("SDL"),
    SUL("SUL"),
    UNKNOWN("")
}

enum class ConnectionMode(
    val badge: String,
    val title: String,
    val statusBarTag: String,
    val is5G: Boolean,
    val isStandalone: Boolean
) {
    NR_SA_PLUS(
        badge = "5G SA",
        title = "5G Standalone (NR-CA / Wideband)",
        statusBarTag = "SA",
        is5G = true,
        isStandalone = true
    ),
    NR_SA(
        badge = "5G SA",
        title = "5G Standalone",
        statusBarTag = "SA",
        is5G = true,
        isStandalone = true
    ),
    NR_NSA_PLUS(
        badge = "5G NSA",
        title = "5G Non-Standalone (Mid-band / mmWave)",
        statusBarTag = "NSA",
        is5G = true,
        isStandalone = false
    ),
    NR_NSA(
        badge = "5G NSA",
        title = "5G Non-Standalone (EN-DC)",
        statusBarTag = "NSA",
        is5G = true,
        isStandalone = false
    ),
    LTE_ADV(
        badge = "4G LTE+",
        title = "4G LTE-Advanced (Carrier Aggregation)",
        statusBarTag = "LTE+",
        is5G = false,
        isStandalone = false
    ),
    LTE(
        badge = "4G LTE",
        title = "4G LTE",
        statusBarTag = "LTE",
        is5G = false,
        isStandalone = false
    ),
    UMTS_3G(
        badge = "3G",
        title = "3G HSPA / UMTS",
        statusBarTag = "3G",
        is5G = false,
        isStandalone = false
    ),
    GSM_2G(
        badge = "2G",
        title = "2G GSM / EDGE",
        statusBarTag = "2G",
        is5G = false,
        isStandalone = false
    ),
    NO_SERVICE(
        badge = "NO SVC",
        title = "No Cellular Service",
        statusBarTag = "--",
        is5G = false,
        isStandalone = false
    ),
    UNKNOWN(
        badge = "SCAN",
        title = "Scanning Cellular Radio",
        statusBarTag = "...",
        is5G = false,
        isStandalone = false
    )
}

enum class CellConnectionRole(val label: String) {
    PRIMARY_SERVING("Primary Serving"),
    SECONDARY_SERVING("Secondary Serving"),
    NEIGHBOR("Neighbor")
}

enum class SignalQuality(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    UNKNOWN("N/A")
}

data class BandInfo(
    val number: Int,
    val label: String,
    val commonName: String,
    val duplex: DuplexMode,
    val frequencyMhz: Double? = null,
    val fromModemApi: Boolean = false
)

data class CellSnapshot(
    val tech: NetworkTech,
    val role: CellConnectionRole,
    val isRegistered: Boolean,
    val band: BandInfo? = null,
    val reportedBands: List<BandInfo> = emptyList(),
    val channelNumber: Int? = null,
    val frequencyMhz: Double? = null,
    val bandwidthKhz: Int? = null,
    val pci: Int? = null,
    val cellId: Long? = null,
    val enbId: Int? = null,
    val sectorId: Int? = null,
    val gnbId: Long? = null,
    val tac: Int? = null,
    val plmn: String? = null,
    val rsrpDbm: Int? = null,
    val rsrqDb: Int? = null,
    val sinrDb: Int? = null,
    val rssiDbm: Int? = null,
    val cqi: Int? = null,
    val timingAdvance: Int? = null,
    val signalLevel: Int = 0
) {
    val primarySignalDbm: Int?
        get() = rsrpDbm ?: rssiDbm

    val bandSummary: String
        get() = when {
            reportedBands.size > 1 -> reportedBands.joinToString("+") { it.label }
            band != null -> band.label
            else -> tech.shortLabel
        }

    val channelLabel: String
        get() = when (tech) {
            NetworkTech.NR -> "NR-ARFCN"
            NetworkTech.LTE -> "EARFCN"
            NetworkTech.WCDMA -> "UARFCN"
            NetworkTech.GSM -> "ARFCN"
            NetworkTech.UNKNOWN -> "Channel"
        }

    val bandwidthMhzFormatted: String?
        get() {
            val khz = bandwidthKhz ?: return null
            if (khz <= 0) return null
            val mhz = khz / 1000.0
            return if (mhz % 1.0 == 0.0) "${mhz.toInt()} MHz" else String.format("%.1f MHz", mhz)
        }
}

/** The widths LTE allows, so a lone 5G width is never taken for the LTE one. */
private val LTE_WIDTHS_KHZ = setOf(1_400, 3_000, 5_000, 10_000, 15_000, 20_000)

/**
 * Many phones leave the width out of the LTE cell but report it for the connection. With one width in that
 * list, it belongs to this cell. With more, Android doesn't say which is which.
 */
internal fun CellSnapshot.withConnectionWidth(widthsKhz: List<Int>): CellSnapshot {
    val width = widthsKhz.singleOrNull()
    return if (tech == NetworkTech.LTE && bandwidthKhz == null && width in LTE_WIDTHS_KHZ) {
        copy(bandwidthKhz = width)
    } else {
        this
    }
}

/** 5G signal from Android's SignalStrength. Some phones fill this in while leaving the 5G cell out. */
data class NrSignal(
    val rsrpDbm: Int?,
    val rsrqDb: Int?,
    val sinrDb: Int?
)

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val isDefaultData: Boolean
)

data class CellularSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val simSlots: List<SimSlotInfo> = emptyList(),
    val activeSubId: Int = -1,
    val isAutoSimMode: Boolean = true,
    /** The network's owner, such as AT&T. See [NetworkOwner]. */
    val operatorName: String = "Unknown Carrier",
    /** The name the phone shows by the signal bars, such as Cricket. */
    val phoneCarrierName: String? = null,
    val plmn: String? = null,
    val isRoaming: Boolean = false,
    /** This SIM's calls and texts go over Wi-Fi. See [NetworkModeResolver.isWifiCalling]. */
    val isWifiCalling: Boolean = false,
    val dataSession: DataSession = DataSession.UNKNOWN,
    val mode: ConnectionMode = ConnectionMode.UNKNOWN,
    val modeReason: String = "Waiting for cellular telemetry...",
    val dataNetworkTypeName: String = "UNKNOWN",
    val overrideNetworkTypeName: String = "NONE",
    val primaryCell: CellSnapshot? = null,
    val secondaryCells: List<CellSnapshot> = emptyList(),
    val neighborCells: List<CellSnapshot> = emptyList(),
    /** Downlink widths from ServiceState, one per carrier. Android may hold the peak for the current cell. */
    val carrierBandwidthsKhz: List<Int> = emptyList(),
    val fallbackSignalDbm: Int? = null,
    val hasRequiredPermissions: Boolean = false,
    val locationServicesEnabled: Boolean = true,
    val modemHidNrCellInNsa: Boolean = false,
    /** 5G signal for the cell the modem left out. Only set when [modemHidNrCellInNsa] is true. */
    val hiddenNrSignal: NrSignal? = null,
    val siteTypeBadge: String? = null,
    val siteTypeDetail: String? = null,
    /** Every carrier in use, and QCI. Filled in by privileged radio readings. See [withRadioDetails]. */
    val channels: List<RadioChannel> = emptyList(),
    /** Carriers that were in [channels] a few minutes ago on this same main cell. */
    val recentChannels: List<RadioChannel> = emptyList(),
    val bearers: List<BearerQos> = emptyList(),
    val radioDetailsError: String? = null,
    val radioDataNotes: List<String> = emptyList(),
    /** Live Wi-Fi connection stats while connected to Wi-Fi, or null when disconnected. */
    val wifi: WifiSnapshot? = null
) {
    val secondaryCell: CellSnapshot?
        get() = secondaryCells.firstOrNull()

    val activeServingCells: List<CellSnapshot>
        get() = buildList {
            primaryCell?.let { add(it) }
            addAll(secondaryCells)
        }

    /** Example: "eNB 100000", or "gNB 2100123" on 5G SA. Null when the phone reports no tower ID. */
    val towerIdLabel: String?
        get() = activeServingCells.firstNotNullOfOrNull { cell ->
            cell.enbId?.let { "eNB $it" } ?: cell.gnbId?.let { "gNB $it" }
        }

    /** Example: "QCI 8 • IMS 5", or "5QI 9" on SA. Null when no bearer class was reported. */
    val qciLabel: String?
        get() = bearers.map { it.label }.distinct().takeIf { it.isNotEmpty() }?.joinToString(" • ")

    /** The part of [qciLabel] for mobile data, such as "QCI 8". */
    val dataQciLabel: String?
        get() = bearers.firstOrNull { !it.isIms }?.label

    /** Example: "20 + 20 + 100 MHz (3 carriers, 140 MHz total)". Null when Android reports nothing. */
    val carrierWidthsSummary: String?
        get() {
            if (carrierBandwidthsKhz.isEmpty()) return null
            val widths = carrierBandwidthsKhz.joinToString(" + ") { mhz(it) }
            val count = carrierBandwidthsKhz.size
            if (count == 1) return "$widths MHz (1 carrier)"
            return "$widths MHz ($count carriers, ${mhz(carrierBandwidthsKhz.sum())} MHz total)"
        }

    private fun mhz(khz: Int): String =
        if (khz % 1000 == 0) "${khz / 1000}" else String.format(Locale.US, "%.1f", khz / 1000.0)

    val isCarrierAggregationActive: Boolean
        get() = secondaryCells.isNotEmpty() ||
            (primaryCell?.reportedBands?.size ?: 0) > 1 ||
            mode == ConnectionMode.LTE_ADV ||
            mode == ConnectionMode.NR_NSA ||
            mode == ConnectionMode.NR_NSA_PLUS ||
            mode == ConnectionMode.NR_SA_PLUS

    /** True when the radio reported a width for every carrier, so they can be added up. */
    val hasEveryWidth: Boolean
        get() = channels.isNotEmpty() && channels.all { it.widthKhz != null }

    /** True when [channels] already gives each 4G width, so [aggregatedWidths] adds nothing. */
    val hasEvery4gWidth: Boolean
        get() = channels.filter { it.tech == NetworkTech.LTE }.let { lte -> lte.isNotEmpty() && lte.all { it.widthKhz != null } }

    /**
     * Example: "5xCA" to "10+20+10+10+15 MHz". These belong to [primaryCell]'s network, so on NSA they are the
     * 4G widths. Null unless Android reports two or more carriers, or if a 5G width is mixed in with the 4G ones.
     */
    val aggregatedWidths: Pair<String, String>?
        get() = carrierBandwidthsKhz.takeIf { widths ->
            widths.size > 1 && (primaryCell?.tech != NetworkTech.LTE || widths.all { it in LTE_WIDTHS_KHZ })
        }?.let { widths ->
            "${widths.size}xCA" to widths.joinToString("+") { mhz(it) } + " MHz"
        }

    /** Example: "cricket • AT&T 310-410". The phone's name is left out when it already names the owner. */
    val carrierLine: String
        get() {
            val phoneName = phoneCarrierName?.takeIf { !it.contains(operatorName, ignoreCase = true) }
            val network = listOfNotNull(operatorName, plmn).joinToString(" ")
            return listOfNotNull(phoneName, network).joinToString(" • ")
        }

    val networkOwner: NetworkOwner?
        get() = NetworkOwner.forPlmn(plmn) ?: NetworkOwner.forName(operatorName)

    val caBadgeLabel: String?
        get() {
            val hasMultiCell = secondaryCells.isNotEmpty()
            return when {
                // NSA already means one 4G and one 5G band, and both are listed below.
                mode.is5G && !mode.isStandalone ->
                    if (secondaryCells.size > 1) "CA (${activeServingCells.size}CC)" else null
                mode == ConnectionMode.NR_SA_PLUS && hasMultiCell ->
                    "NR-CA (${activeServingCells.size}CC)"
                mode == ConnectionMode.NR_SA_PLUS ->
                    "NR-CA"
                !mode.is5G && carrierBandwidthsKhz.size > 1 ->
                    "CA (${carrierBandwidthsKhz.size}CC)"
                hasMultiCell ->
                    "CA (${activeServingCells.size}CC)"
                mode == ConnectionMode.LTE_ADV ->
                    "LTE CA"
                (primaryCell?.reportedBands?.size ?: 0) > 1 ->
                    "CA"
                else -> null
            }
        }

    val preferredStatusCell: CellSnapshot?
        get() = when {
            primaryCell?.tech == NetworkTech.NR -> primaryCell
            else -> secondaryCells.firstOrNull { it.tech == NetworkTech.NR }
                ?: primaryCell
                ?: secondaryCells.firstOrNull()
        }

    val displaySignalDbm: Int?
        get() = preferredStatusCell?.primarySignalDbm
            ?: primaryCell?.primarySignalDbm
            ?: secondaryCell?.primarySignalDbm
            ?: fallbackSignalDbm

    val combinedBandText: String
        get() {
            val all = activeServingCells.map { it.bandSummary }
            return when {
                all.size > 1 -> all.joinToString(" + ")
                all.size == 1 && modemHidNrCellInNsa -> "${all.first()} + 5G NR"
                all.size == 1 -> all.first()
                else -> mode.badge
            }
        }
}

enum class StatusBarIconMode(val label: String, val description: String) {
    BAND_DBM("Band + dBm", "Shows 5G band & RSRP (e.g. n77 / -107), or LTE band & RSRP"),
    DBM("Signal (dBm)", "Shows 5G NR RSRP when active, else LTE RSRP (e.g. -107)"),
    BAND("Band Only", "Shows single active band (prefers 5G NR like n77, else LTE like B66)"),
    MODE("5G/4G Mode", "Shows SA, NSA, or LTE")
}

data class AppSettings(
    val notificationEnabled: Boolean = false,
    val statusBarIconMode: StatusBarIconMode = StatusBarIconMode.BAND_DBM,
    val refreshIntervalSeconds: Int = 2,
    val keepScreenOn: Boolean = false,
    val privacyMode: Boolean = false,
    /** Keeps the eNB or gNB on screen while Privacy Mode hides everything else. */
    val towerIdsInPrivacyMode: Boolean = false,
    val shizukuEnabled: Boolean = false,
    val rootReadingsEnabled: Boolean = false,
    val showRecentCarriers: Boolean = true
) {
    val showsTowerIds: Boolean
        get() = !privacyMode || towerIdsInPrivacyMode
}
