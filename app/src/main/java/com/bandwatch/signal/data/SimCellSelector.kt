package com.bandwatch.signal.data

import android.telephony.CellInfo
import android.telephony.SubscriptionManager
import com.bandwatch.signal.model.SimSlotInfo

/** Decides which SIM to monitor and which reported cells belong to it. */
object SimCellSelector {

    /** A pinned SIM wins while it is present, then the system data SIM, then the first active SIM. */
    fun resolveTargetSubId(
        pinnedSubId: Int?,
        systemDataSubId: Int,
        slots: List<SimSlotInfo>
    ): Int = when {
        pinnedSubId != null && slots.any { it.subscriptionId == pinnedSubId } -> pinnedSubId
        systemDataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
            (slots.isEmpty() || slots.any { it.subscriptionId == systemDataSubId }) -> systemDataSubId
        slots.any { it.isDefaultData } -> slots.first { it.isDefaultData }.subscriptionId
        slots.isNotEmpty() -> slots.first().subscriptionId
        else -> SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    /**
     * Filters a device-wide cell list down to one SIM. With several SIMs, only registered cells on
     * [networkOperator] (MCC+MNC digits) can be attributed safely, so everything else is dropped.
     */
    fun cellsForSim(
        cells: List<CellInfo>,
        networkOperator: String?,
        simCount: Int
    ): List<CellInfo> {
        if (simCount <= 1) return cells
        val operator = networkOperator?.takeIf { it.isNotBlank() } ?: return emptyList()
        return cells.filter { info ->
            info.isRegistered && CellInfoParser.parse(info)?.plmn?.replace("-", "") == operator
        }
    }
}
