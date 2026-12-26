package com.bandwatch.signal.rf

import android.telephony.ServiceState
import android.telephony.TelephonyManager
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.NrSignal

/**
 * Pure classification engine for determining 5G SA vs 5G NSA (EN-DC) vs 4G LTE / 3G / 2G,
 * plus selecting the primary serving cell, all secondary EN-DC/CA serving cells, and neighbor cells.
 */
object NetworkModeResolver {

    // Stable numeric constants matching android.telephony.TelephonyDisplayInfo (API 30+)
    const val OVERRIDE_NONE = 0
    const val OVERRIDE_LTE_CA = 1
    const val OVERRIDE_LTE_ADVANCED_PRO = 2
    const val OVERRIDE_NR_NSA = 3
    const val OVERRIDE_NR_NSA_MMWAVE = 4
    const val OVERRIDE_NR_ADVANCED = 5

    data class Input(
        val dataNetworkType: Int,
        val overrideNetworkType: Int,
        val serviceState: Int = ServiceState.STATE_IN_SERVICE,
        val allCells: List<CellSnapshot>,
        val nrSignal: NrSignal? = null
    )

    data class Resolution(
        val mode: ConnectionMode,
        val reason: String,
        val primaryCell: CellSnapshot?,
        val secondaryCells: List<CellSnapshot>,
        val neighborCells: List<CellSnapshot>,
        val modemHidNrCellInNsa: Boolean,
        val hiddenNrSignal: NrSignal? = null
    ) {
        val secondaryCell: CellSnapshot?
            get() = secondaryCells.firstOrNull()
    }

    fun resolve(input: Input): Resolution {
        val result = classify(input)
        val signal = input.nrSignal ?: return result
        if (result.modemHidNrCellInNsa) return result.copy(hiddenNrSignal = signal)

        // SignalStrength holds one 5G reading, so it only says which cell it is for when one is serving.
        val serving = listOfNotNull(result.primaryCell) + result.secondaryCells
        val nr = serving.singleOrNull { it.tech == NetworkTech.NR } ?: return result
        if (nr.rsrpDbm != null) return result
        val filled = nr.copy(rsrpDbm = signal.rsrpDbm, rsrqDb = signal.rsrqDb, sinrDb = signal.sinrDb)
        return result.copy(
            primaryCell = if (result.primaryCell === nr) filled else result.primaryCell,
            secondaryCells = result.secondaryCells.map { if (it === nr) filled else it }
        )
    }

    /** With carrier aggregation a second carrier can be registered too, and be the stronger one. */
    private val primaryFirst = compareBy<CellSnapshot> { it.role == CellConnectionRole.PRIMARY_SERVING }
        .thenBy { it.primarySignalDbm ?: Int.MIN_VALUE }

    private fun classify(input: Input): Resolution {
        val cells = input.allCells
        val registeredCells = cells.filter { it.isRegistered }
        val registeredNr = registeredCells.filter { it.tech == NetworkTech.NR }
        val registeredLte = registeredCells.filter { it.tech == NetworkTech.LTE }
        val registeredWcdma = registeredCells.filter { it.tech == NetworkTech.WCDMA }
        val registeredGsm = registeredCells.filter { it.tech == NetworkTech.GSM }

        // In 5G NSA (EN-DC), modems often report secondary NR cell(s) with isRegistered=false
        // and cellConnectionStatus=SECONDARY_SERVING (or NONE) alongside a registered LTE anchor.
        val secondaryNrCandidates = cells.filter {
            it.tech == NetworkTech.NR && !it.isRegistered
        }.sortedWith(
            compareByDescending<CellSnapshot> { it.role == CellConnectionRole.SECONDARY_SERVING }
                .thenByDescending { it.primarySignalDbm ?: Int.MIN_VALUE }
        )

        val secondaryLteCandidates = cells.filter {
            it.tech == NetworkTech.LTE && !it.isRegistered && it.role == CellConnectionRole.SECONDARY_SERVING
        }.sortedByDescending { it.primarySignalDbm ?: Int.MIN_VALUE }

        val dataType = input.dataNetworkType
        val overrideType = input.overrideNetworkType

        if (input.serviceState == ServiceState.STATE_OUT_OF_SERVICE ||
            input.serviceState == ServiceState.STATE_POWER_OFF
        ) {
            if (registeredCells.isEmpty() && dataType == TelephonyManager.NETWORK_TYPE_UNKNOWN) {
                return Resolution(
                    mode = ConnectionMode.NO_SERVICE,
                    reason = if (input.serviceState == ServiceState.STATE_POWER_OFF) {
                        "Cellular radio powered off (Airplane Mode)"
                    } else {
                        "No cellular network registered"
                    },
                    primaryCell = null,
                    secondaryCells = emptyList(),
                    neighborCells = emptyList(),
                    modemHidNrCellInNsa = false
                )
            }
        }

        val isDataNr = dataType == TelephonyManager.NETWORK_TYPE_NR
        val isDataLte = dataType == TelephonyManager.NETWORK_TYPE_LTE ||
            dataType == TelephonyManager.NETWORK_TYPE_IWLAN && registeredLte.isNotEmpty()
        val isOverrideNsa = overrideType == OVERRIDE_NR_NSA ||
            overrideType == OVERRIDE_NR_NSA_MMWAVE
        val isOverrideNrAdvanced = overrideType == OVERRIDE_NR_ADVANCED
        val isOverrideLteCa = overrideType == OVERRIDE_LTE_CA ||
            overrideType == OVERRIDE_LTE_ADVANCED_PRO

        val activePrimaryNr = registeredNr.maxWithOrNull(primaryFirst)
        val activePrimaryLte = registeredLte.maxWithOrNull(primaryFirst)
        val bestSecondaryNr = secondaryNrCandidates.firstOrNull()

        // 1. 5G STANDALONE (SA)
        if (isDataNr || (activePrimaryNr != null && activePrimaryLte == null && !isOverrideNsa)) {
            val primary = activePrimaryNr ?: bestSecondaryNr
            val secondaryNrCa = (registeredNr + secondaryNrCandidates)
                .filter { it !== primary }
                .filter { it.role == CellConnectionRole.SECONDARY_SERVING || it.isRegistered }
            val mode = if (isOverrideNrAdvanced || secondaryNrCa.isNotEmpty()) {
                ConnectionMode.NR_SA_PLUS
            } else {
                ConnectionMode.NR_SA
            }
            val bandDesc = primary?.bandSummary ?: "NR"
            val reason = when {
                secondaryNrCa.isNotEmpty() ->
                    "5G NR Standalone CA ($bandDesc + ${secondaryNrCa.joinToString(" + ") { it.bandSummary }})"
                isDataNr && primary != null ->
                    "Direct 5G NR core ($bandDesc) — no 4G anchor"
                isDataNr ->
                    "Direct 5G NR core reported by modem"
                else ->
                    "Primary registered 5G NR cell ($bandDesc)"
            }
            return buildResult(
                mode = mode,
                reason = reason,
                primary = primary,
                secondaries = secondaryNrCa,
                allCells = cells,
                modemHidNrInNsa = false
            )
        }

        // 2. 5G NON-STANDALONE (NSA / EN-DC)
        val hasSecondaryNrEvidence = activePrimaryNr != null ||
            bestSecondaryNr != null && (bestSecondaryNr.role == CellConnectionRole.SECONDARY_SERVING || isOverrideNsa || isOverrideNrAdvanced)

        if (isOverrideNsa || (isOverrideNrAdvanced && (isDataLte || activePrimaryLte != null)) || (activePrimaryLte != null && hasSecondaryNrEvidence)) {
            val lteAnchor = activePrimaryLte
            val nrCells = buildList {
                addAll(registeredNr)
                secondaryNrCandidates.forEach { nr ->
                    if (nr.role == CellConnectionRole.SECONDARY_SERVING || isEmpty()) {
                        add(nr)
                    }
                }
            }.distinctBy { Triple(it.tech, it.pci, it.channelNumber) }

            val extraLteCa = (registeredLte.filter { it !== lteAnchor } + secondaryLteCandidates)
                .distinctBy { Triple(it.tech, it.pci, it.channelNumber) }

            // Prioritize 5G NR secondary cells first, followed by any LTE CA secondary cells
            val secondaries = nrCells + extraLteCa

            val isPlus = isOverrideNrAdvanced || overrideType == OVERRIDE_NR_NSA_MMWAVE
            val mode = if (isPlus) ConnectionMode.NR_NSA_PLUS else ConnectionMode.NR_NSA
            val anchorLabel = lteAnchor?.bandSummary ?: "LTE"
            val hidNr = nrCells.isEmpty()
            val reason = when {
                nrCells.isNotEmpty() && extraLteCa.isNotEmpty() ->
                    "4G anchor ($anchorLabel) + CA (${extraLteCa.joinToString("+") { it.bandSummary }}) + 5G NR (${nrCells.joinToString("+") { it.bandSummary }})"
                nrCells.isNotEmpty() ->
                    "4G LTE anchor ($anchorLabel) + 5G NR (${nrCells.joinToString("+") { it.bandSummary }}) via EN-DC"
                else ->
                    "4G LTE anchor ($anchorLabel) + 5G NSA active (modem hides NR band)"
            }
            return buildResult(
                mode = mode,
                reason = reason,
                primary = lteAnchor,
                secondaries = secondaries,
                allCells = cells,
                modemHidNrInNsa = hidNr
            )
        }

        // 3. 4G LTE / LTE-A
        if (isDataLte || activePrimaryLte != null) {
            val lteCell = activePrimaryLte
            val secondaryLtes = (registeredLte.filter { it !== lteCell } + secondaryLteCandidates)
                .distinctBy { Triple(it.tech, it.pci, it.channelNumber) }
            val mode = if (isOverrideLteCa || secondaryLtes.isNotEmpty()) {
                ConnectionMode.LTE_ADV
            } else {
                ConnectionMode.LTE
            }
            val bandLabel = lteCell?.bandSummary ?: "LTE"
            val reason = when {
                secondaryLtes.isNotEmpty() ->
                    "4G LTE CA ($bandLabel + ${secondaryLtes.joinToString(" + ") { it.bandSummary }})"
                mode == ConnectionMode.LTE_ADV ->
                    "4G LTE-Advanced ($bandLabel) — carrier aggregation active"
                else ->
                    "4G LTE ($bandLabel) — no 5G NR active"
            }
            return buildResult(
                mode = mode,
                reason = reason,
                primary = lteCell,
                secondaries = secondaryLtes,
                allCells = cells,
                modemHidNrInNsa = false
            )
        }

        // 4. 3G UMTS / HSPA
        if (is3gNetworkType(dataType) || registeredWcdma.isNotEmpty()) {
            val primary = registeredWcdma.maxByOrNull { it.primarySignalDbm ?: Int.MIN_VALUE }
            return buildResult(
                mode = ConnectionMode.UMTS_3G,
                reason = "3G UMTS / HSPA (${networkTypeName(dataType)})",
                primary = primary,
                secondaries = emptyList(),
                allCells = cells,
                modemHidNrInNsa = false
            )
        }

        // 5. 2G GSM / EDGE
        if (is2gNetworkType(dataType) || registeredGsm.isNotEmpty()) {
            val primary = registeredGsm.maxByOrNull { it.primarySignalDbm ?: Int.MIN_VALUE }
            return buildResult(
                mode = ConnectionMode.GSM_2G,
                reason = "2G GSM / EDGE (${networkTypeName(dataType)})",
                primary = primary,
                secondaries = emptyList(),
                allCells = cells,
                modemHidNrInNsa = false
            )
        }

        return Resolution(
            mode = ConnectionMode.UNKNOWN,
            reason = "Waiting for cell registration (${networkTypeName(dataType)})",
            primaryCell = cells.firstOrNull(),
            secondaryCells = emptyList(),
            neighborCells = cells.drop(1),
            modemHidNrCellInNsa = false
        )
    }

    private fun buildResult(
        mode: ConnectionMode,
        reason: String,
        primary: CellSnapshot?,
        secondaries: List<CellSnapshot>,
        allCells: List<CellSnapshot>,
        modemHidNrInNsa: Boolean
    ): Resolution {
        val servingKeys = buildSet {
            primary?.let { add(Triple(it.tech, it.pci, it.channelNumber)) }
            secondaries.forEach { add(Triple(it.tech, it.pci, it.channelNumber)) }
        }
        val neighbors = allCells
            .filter { cell ->
                cell !== primary &&
                    secondaries.none { it === cell } &&
                    Triple(cell.tech, cell.pci, cell.channelNumber) !in servingKeys
            }
            .map { it.copy(role = CellConnectionRole.NEIGHBOR) }
            .sortedByDescending { it.primarySignalDbm ?: Int.MIN_VALUE }

        return Resolution(
            mode = mode,
            reason = reason,
            primaryCell = primary?.copy(role = CellConnectionRole.PRIMARY_SERVING),
            secondaryCells = secondaries.map { it.copy(role = CellConnectionRole.SECONDARY_SERVING) },
            neighborCells = neighbors,
            modemHidNrCellInNsa = modemHidNrInNsa
        )
    }

    fun is3gNetworkType(type: Int): Boolean = when (type) {
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_EVDO_B,
        TelephonyManager.NETWORK_TYPE_EHRPD,
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> true
        else -> false
    }

    fun is2gNetworkType(type: Int): Boolean = when (type) {
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_IDEN,
        TelephonyManager.NETWORK_TYPE_GSM -> true
        else -> false
    }

    /**
     * Android names IWLAN over a working cellular connection only when it routes some of the SIM's traffic
     * over Wi-Fi, which is what Wi-Fi Calling does. A SIM can also register over Wi-Fi with Wi-Fi Calling off,
     * and without cellular Android names IWLAN for that alone, so neither counts here.
     */
    fun isWifiCalling(dataNetworkType: Int, onCellular: Boolean): Boolean =
        onCellular && dataNetworkType == TelephonyManager.NETWORK_TYPE_IWLAN

    fun networkTypeName(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "NR (5G)"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE (4G)"
        TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
        TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPA+"
        TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
        TelephonyManager.NETWORK_TYPE_HSDPA -> "HSDPA"
        TelephonyManager.NETWORK_TYPE_HSUPA -> "HSUPA"
        TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
        TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
        TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
        TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
        TelephonyManager.NETWORK_TYPE_CDMA -> "CDMA"
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> "UNKNOWN"
        else -> "TYPE_$type"
    }

    fun overrideNetworkTypeName(overrideType: Int): String = when (overrideType) {
        OVERRIDE_NONE -> "NONE"
        OVERRIDE_LTE_CA -> "LTE_CA"
        OVERRIDE_LTE_ADVANCED_PRO -> "LTE_ADV_PRO"
        OVERRIDE_NR_NSA -> "NR_NSA"
        OVERRIDE_NR_NSA_MMWAVE -> "NR_NSA_MMWAVE"
        OVERRIDE_NR_ADVANCED -> "NR_ADVANCED"
        else -> "OVERRIDE_$overrideType"
    }
}
