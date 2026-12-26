package com.bandwatch.signal.service

import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.rf.RfBandLookup

/** The second line of the pull-down notification. */
internal object StatusText {
    fun body(snapshot: CellularSnapshot, showTowerId: Boolean): String = buildList {
        val preferred = snapshot.preferredStatusCell
        val anchor = snapshot.primaryCell?.takeIf { snapshot.secondaryCell != null && preferred == snapshot.secondaryCell }
        add(snapshot.operatorName)
        snapshot.siteTypeBadge?.let { add(it) }
        RfBandLookup.formatFrequencyGhz(preferred?.frequencyMhz)?.let { add(it) }
        // Phones don't report a tower ID for the 5G side of NSA, so this is the 4G tower there.
        if (showTowerId) snapshot.towerIdLabel?.let { add(it) }
        if (anchor != null) {
            add("LTE " + anchor.bandSummary + anchor.primarySignalDbm?.let { " ($it dBm)" }.orEmpty())
        } else if (snapshot.modemHidNrCellInNsa) {
            add(snapshot.hiddenNrSignal?.rsrpDbm?.let { "5G NSA ($it dBm)" } ?: "5G NSA")
        }
    }.joinToString(" • ")
}
