package com.bandwatch.signal.data

import android.os.Build
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthWcdma
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.NrSignal
import com.bandwatch.signal.rf.NetworkOwner
import com.bandwatch.signal.rf.RfBandLookup

object CellInfoParser {

    fun parseAll(cellInfoList: List<CellInfo>?): List<CellSnapshot> {
        if (cellInfoList.isNullOrEmpty()) return emptyList()
        return cellInfoList.mapNotNull { parse(it) }
    }

    fun parse(info: CellInfo): CellSnapshot? {
        val role = mapConnectionRole(info)
        return when (info) {
            is CellInfoNr -> parseNr(info, role)
            is CellInfoLte -> parseLte(info, role)
            is CellInfoWcdma -> parseWcdma(info, role)
            is CellInfoGsm -> parseGsm(info, role)
            else -> null
        }
    }

    /** Null when the modem gives no usable 5G reading. */
    fun parseNrSignal(sig: CellSignalStrengthNr?): NrSignal? {
        if (sig == null) return null
        val rsrp = sig.ssRsrp.validDbm() ?: sig.csiRsrp.validDbm() ?: return null
        return NrSignal(
            rsrpDbm = rsrp,
            rsrqDb = sig.ssRsrq.validDb() ?: sig.csiRsrq.validDb(),
            sinrDb = sig.ssSinr.validDb() ?: sig.csiSinr.validDb()
        )
    }

    private fun parseNr(info: CellInfoNr, role: CellConnectionRole): CellSnapshot {
        val id = info.cellIdentity as? CellIdentityNr
        val sig = info.cellSignalStrength as? CellSignalStrengthNr

        val nrarfcn = id?.nrarfcn?.validInt()?.takeIf { it > 0 }
        val reportedBands = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && id != null) {
            id.bands
        } else {
            null
        }
        val (band, allBands) = RfBandLookup.resolveNr(nrarfcn, reportedBands)
        val freqMhz = band?.frequencyMhz ?: nrarfcn?.let { RfBandLookup.nrArfcnToFrequencyMhz(it) }

        val nci = id?.nci?.validLong()?.takeIf { it in 1 until MAX_NCI }

        val ssRsrp = sig?.ssRsrp?.validDbm()
        val csiRsrp = sig?.csiRsrp?.validDbm()
        val ssRsrq = sig?.ssRsrq?.validDb()
        val csiRsrq = sig?.csiRsrq?.validDb()
        val ssSinr = sig?.ssSinr?.validDb()
        val csiSinr = sig?.csiSinr?.validDb()

        val plmn = buildPlmn(id?.mccString, id?.mncString)
        val gnbId = nci?.let { gnbIdOf(it, plmn) }

        return CellSnapshot(
            tech = NetworkTech.NR,
            role = role,
            isRegistered = info.isRegistered,
            band = band,
            reportedBands = allBands,
            channelNumber = nrarfcn,
            frequencyMhz = freqMhz,
            bandwidthKhz = null,
            pci = id?.pci?.validInt()?.takeIf { it <= MAX_NR_PCI },
            cellId = nci,
            gnbId = gnbId,
            tac = id?.tac?.validInt(),
            plmn = plmn,
            rsrpDbm = ssRsrp ?: csiRsrp,
            rsrqDb = ssRsrq ?: csiRsrq,
            sinrDb = ssSinr ?: csiSinr,
            rssiDbm = null,
            cqi = null,
            timingAdvance = null,
            signalLevel = sig?.level ?: 0
        )
    }

    private fun parseLte(info: CellInfoLte, role: CellConnectionRole): CellSnapshot {
        val id: CellIdentityLte = info.cellIdentity
        val sig: CellSignalStrengthLte = info.cellSignalStrength

        val earfcn = id.earfcn.validInt()
        val reportedBands = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            id.bands
        } else {
            null
        }
        val (band, allBands) = RfBandLookup.resolveLte(earfcn, reportedBands)

        val ci = id.ci.validInt()?.takeIf { it in 1 until MAX_LTE_CI }
        val enbId = ci?.let { it ushr 8 }
        val sectorId = ci?.let { it and 0xFF }
        val bandwidthKhz = id.bandwidth.validInt()?.takeIf { it > 0 }

        val rssi = sig.rssi.validDbm()

        return CellSnapshot(
            tech = NetworkTech.LTE,
            role = role,
            isRegistered = info.isRegistered,
            band = band,
            reportedBands = allBands,
            channelNumber = earfcn,
            frequencyMhz = band?.frequencyMhz,
            bandwidthKhz = bandwidthKhz,
            pci = id.pci.validInt(),
            cellId = ci?.toLong(),
            enbId = enbId,
            sectorId = sectorId,
            tac = id.tac.validInt(),
            plmn = buildPlmn(id.mccString, id.mncString),
            rsrpDbm = sig.rsrp.validDbm(),
            rsrqDb = sig.rsrq.validDb(),
            sinrDb = sig.rssnr.validDb(),
            rssiDbm = rssi,
            cqi = sig.cqi.validInt()?.takeIf { it in 0..15 },
            timingAdvance = sig.timingAdvance.validInt()?.takeIf { it >= 0 },
            signalLevel = sig.level
        )
    }

    private fun parseWcdma(info: CellInfoWcdma, role: CellConnectionRole): CellSnapshot {
        val id: CellIdentityWcdma = info.cellIdentity
        val sig: CellSignalStrengthWcdma = info.cellSignalStrength

        return CellSnapshot(
            tech = NetworkTech.WCDMA,
            role = role,
            isRegistered = info.isRegistered,
            channelNumber = id.uarfcn.validInt(),
            pci = id.psc.validInt(),
            cellId = id.cid.validInt()?.toLong(),
            tac = id.lac.validInt(),
            plmn = buildPlmn(id.mccString, id.mncString),
            rssiDbm = sig.dbm.validDbm(),
            signalLevel = sig.level
        )
    }

    private fun parseGsm(info: CellInfoGsm, role: CellConnectionRole): CellSnapshot {
        val id: CellIdentityGsm = info.cellIdentity
        val sig: CellSignalStrengthGsm = info.cellSignalStrength

        return CellSnapshot(
            tech = NetworkTech.GSM,
            role = role,
            isRegistered = info.isRegistered,
            channelNumber = id.arfcn.validInt(),
            pci = id.bsic.validInt(),
            cellId = id.cid.validInt()?.toLong(),
            tac = id.lac.validInt(),
            plmn = buildPlmn(id.mccString, id.mncString),
            rssiDbm = sig.dbm.validDbm(),
            timingAdvance = sig.timingAdvance.validInt()?.takeIf { it >= 0 },
            signalLevel = sig.level
        )
    }

    private fun mapConnectionRole(info: CellInfo): CellConnectionRole = when {
        info.cellConnectionStatus == CellInfo.CONNECTION_PRIMARY_SERVING -> CellConnectionRole.PRIMARY_SERVING
        info.cellConnectionStatus == CellInfo.CONNECTION_SECONDARY_SERVING -> CellConnectionRole.SECONDARY_SERVING
        info.isRegistered -> CellConnectionRole.PRIMARY_SERVING
        else -> CellConnectionRole.NEIGHBOR
    }

    /** The top bits of a 36-bit NR cell ID name the tower. Verizon uses 22 of them, and T-Mobile and DISH use 24. */
    internal fun gnbIdOf(nci: Long, plmn: String?): Long =
        nci ushr (if (NetworkOwner.forPlmn(plmn) == NetworkOwner.VERIZON) 14 else 12)

    private fun buildPlmn(mcc: String?, mnc: String?): String? {
        if (mcc.isNullOrBlank() || mnc.isNullOrBlank()) return null
        return "$mcc-$mnc"
    }

    // Modems also send the highest value a field can hold when they don't know it.
    private const val MAX_NCI = 0xFFFFFFFFFL
    private const val MAX_LTE_CI = 0xFFFFFFF
    private const val MAX_NR_PCI = 1007

    private fun Int.validInt(): Int? =
        if (this == CellInfo.UNAVAILABLE || this == Int.MAX_VALUE || this == Int.MIN_VALUE || this < 0) {
            null
        } else {
            this
        }

    private fun Long.validLong(): Long? =
        if (this == CellInfo.UNAVAILABLE_LONG || this == Long.MAX_VALUE || this == Long.MIN_VALUE || this < 0L) {
            null
        } else {
            this
        }

    private fun Int.validDbm(): Int? =
        if (this == CellInfo.UNAVAILABLE || this == Int.MAX_VALUE || this < -160 || this > -20) {
            null
        } else {
            this
        }

    private fun Int.validDb(): Int? =
        if (this == CellInfo.UNAVAILABLE || this == Int.MAX_VALUE || this < -50 || this > 60) {
            null
        } else {
            this
        }
}
