package com.bandwatch.signal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.rf.RfBandLookup
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.ui.theme.networkColor

private data class PipRow(val band: String, val detail: String, val signal: String, val signalColor: Color)

/** The floating picture-in-picture window. Text scales with the window, which the user can resize. */
@Composable
internal fun PipScreen(snapshot: CellularSnapshot, showTowerIds: Boolean) {
    val hiddenNr = if (snapshot.modemHidNrCellInNsa) {
        val signal = snapshot.hiddenNrSignal
        listOf(
            PipRow(
                band = "5G",
                detail = signal?.sinrDb?.let { "Band hidden • SINR $it" } ?: "Band hidden by phone",
                signal = signal?.rsrpDbm?.toString() ?: "ON",
                signalColor = signal?.rsrpDbm?.let { qualityColor(RfBandLookup.rateRsrp(it)) } ?: RfColors.NsaCyan
            )
        )
    } else {
        emptyList()
    }
    // A third band would make the text too small to read.
    val rows = (hiddenNr + buildDisplayOrderedCells(snapshot).map { pipRow(it, snapshot) }).take(2)
    val warning = snapshot.dataSession.warning
    val footer = warning ?: listOfNotNull(snapshot.towerIdLabel.takeIf { showTowerIds }, snapshot.dataQciLabel)
        .joinToString(" • ").ifEmpty { null }
    // With one row there is space to name the other carriers.
    val otherBands = snapshot.channels.filterNot { it.isPrimary }.map { it.band?.label ?: it.tech.shortLabel }
        .takeIf { rows.size == 1 && it.isNotEmpty() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(RfColors.Background)) {
        // Sizes are for the 5:4 window, and shrink if Android gives it another shape.
        val unit = minOf(maxWidth, maxHeight * 1.25f) / 100f
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = unit * 5f, vertical = unit * 4f),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PipText(snapshot.mode.badge, unit * 8f, modeAccentColor(snapshot.mode))
                PipText(
                    snapshot.operatorName,
                    unit * 8f,
                    networkColor(snapshot.networkOwner) ?: RfColors.TextSecondary,
                    Modifier.weight(1f, fill = false).padding(start = unit * 4f)
                )
            }
            if (rows.isEmpty()) PipText("No signal details", unit * 7f, RfColors.TextSecondary)
            rows.forEach { row ->
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        PipText(row.band, unit * 14f, RfColors.TextPrimary, Modifier.weight(1f, fill = false))
                        PipText(row.signal, unit * 14f, row.signalColor)
                    }
                    PipText(row.detail, unit * 6.2f, RfColors.TextSecondary)
                    otherBands?.let { PipText("+ " + it.joinToString(" "), unit * 6.2f, RfColors.TextSecondary) }
                }
            }
            footer?.let {
                PipText(it, unit * 6.2f, if (warning != null) RfColors.ErrorRed else RfColors.TextSecondary)
            }
        }
    }
}

private fun pipRow(cell: CellSnapshot, snapshot: CellularSnapshot): PipRow {
    val sinr = cell.sinrDb?.let { "SINR $it" }
    val widths = snapshot.channels.filter { it.tech == cell.tech }.map { it.widthKhz }
        .takeIf { null !in it }.orEmpty().filterNotNull()
    val detail = when {
        widths.isNotEmpty() -> listOfNotNull(
            widths.joinToString("+") { (it / 1000.0).toString().removeSuffix(".0") } + " MHz",
            sinr.takeIf { widths.size <= 3 }
        )
        cell.tech == NetworkTech.NR -> listOfNotNull(RfBandLookup.formatFrequencyGhz(cell.frequencyMhz), sinr)
        cell == snapshot.primaryCell && snapshot.aggregatedWidths != null ->
            snapshot.aggregatedWidths?.let { (count, widths) -> listOf("$count $widths") }.orEmpty()
        else -> listOfNotNull(cell.bandwidthMhzFormatted?.let { "$it wide" }, sinr)
    }
    return PipRow(
        band = cell.bandSummary,
        detail = detail.joinToString(" • ").ifEmpty { cell.band?.commonName ?: cell.tech.shortLabel },
        signal = cell.primarySignalDbm?.toString() ?: "--",
        signalColor = qualityColor(RfBandLookup.rateRsrp(cell.primarySignalDbm))
    )
}

@Composable
private fun PipText(text: String, size: Dp, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = size.asSp(),
        lineHeight = (size * 1.15f).asSp(),
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
