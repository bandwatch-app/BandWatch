package com.bandwatch.signal.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.bandwatch.signal.data.TowerSighting
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.rf.RfBandLookup
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.ui.theme.networkColor
import kotlinx.coroutines.delay

/** One big line on the driving screen, such as "n77" and "-101". */
private data class DriveRow(val label: String, val band: String, val value: String, val valueColor: Color)

/** Large-type view for a phone on a car mount, with one big button that logs what the phone is connected to. */
@Composable
internal fun DriveModeScreen(
    snapshot: CellularSnapshot,
    privacyMode: Boolean,
    hasGps: Boolean,
    logCount: Int,
    onLog: () -> TowerSighting,
    onExit: () -> Unit
) {
    BackHandler(onBack = onExit)

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val haptics = LocalHapticFeedback.current
    var justLogged by remember { mutableStateOf<TowerSighting?>(null) }
    LaunchedEffect(justLogged) {
        if (justLogged != null) {
            delay(3_000)
            justLogged = null
        }
    }
    val log = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        justLogged = onLog()
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RfColors.Background)
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        DriveHeader(snapshot, privacyMode, onExit)
        if (landscape) {
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                DriveReadout(snapshot, Modifier.weight(1.6f).fillMaxHeight())
                DriveLogButton(justLogged, privacyMode, hasGps, logCount, log, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            DriveReadout(snapshot, Modifier.weight(1f).fillMaxWidth())
            DriveLogButton(justLogged, privacyMode, hasGps, logCount, log, Modifier.fillMaxWidth().height(190.dp))
        }
    }
}

@Composable
private fun DriveHeader(snapshot: CellularSnapshot, privacyMode: Boolean, onExit: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = snapshot.mode.badge,
                fontSize = 34.dp.asSp(),
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                color = modeAccentColor(snapshot.mode),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val site = snapshot.activeServingCells.firstNotNullOfOrNull { cell ->
                cell.enbId?.let { "eNB $it" } ?: cell.gnbId24?.let { "gNB $it" }
            }.takeIf { !privacyMode }
            Text(
                text = listOfNotNull(snapshot.operatorName, site).joinToString(" • "),
                fontSize = 20.dp.asSp(),
                fontWeight = FontWeight.SemiBold,
                color = networkColor(snapshot.networkOwner) ?: RfColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onExit, modifier = Modifier.size(64.dp)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Exit driving mode",
                tint = RfColors.TextSecondary,
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

@Composable
private fun DriveReadout(snapshot: CellularSnapshot, modifier: Modifier) {
    val isNsa = snapshot.mode.is5G && !snapshot.mode.isStandalone
    val cells = buildDisplayOrderedCells(snapshot).map { cell ->
        DriveRow(
            label = listOfNotNull(carrierRoleTag(cell, snapshot, isNsa), cell.band?.commonName).joinToString(" • "),
            band = cell.bandSummary,
            value = cell.primarySignalDbm?.toString() ?: "--",
            valueColor = qualityColor(RfBandLookup.rateRsrp(cell.primarySignalDbm))
        )
    }
    val hidden = if (snapshot.modemHidNrCellInNsa) {
        val rsrp = snapshot.hiddenNrSignal?.rsrpDbm
        listOf(
            DriveRow("5G active • band hidden by phone", "5G", rsrp?.toString() ?: "ON", if (rsrp != null) {
                qualityColor(RfBandLookup.rateRsrp(rsrp))
            } else {
                RfColors.NsaCyan
            })
        )
    } else {
        emptyList()
    }
    // More than three lines would be too small to read at a glance.
    val rows = (hidden + cells).take(3)

    Column(modifier = modifier) {
        if (rows.isEmpty()) {
            Text(
                text = snapshot.modeReason,
                fontSize = 24.dp.asSp(),
                color = RfColors.TextSecondary
            )
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.CenterStart
            ) {
                // Monospace characters are about 0.6 as wide as they are tall. Fill the line without clipping.
                val characters = row.band.length + row.value.length + 1
                val size = minOf(maxHeight * 0.55f, maxWidth / (characters * 0.62f), 120.dp)
                Column {
                    Text(
                        text = row.label,
                        fontSize = 18.dp.asSp(),
                        color = RfColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DriveNumber(row.band, size, RfColors.TextPrimary)
                        DriveNumber(row.value, size, row.valueColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveNumber(text: String, size: Dp, color: Color) {
    Text(
        text = text,
        fontSize = size.asSp(),
        lineHeight = (size * 1.1f).asSp(),
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        color = color,
        maxLines = 1,
        softWrap = false
    )
}

@Composable
private fun DriveLogButton(
    justLogged: TowerSighting?,
    privacyMode: Boolean,
    hasGps: Boolean,
    logCount: Int,
    onLog: () -> Unit,
    modifier: Modifier
) {
    Button(
        onClick = onLog,
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (justLogged != null) RfColors.SaBright else RfColors.LteAmber,
            contentColor = RfColors.Background
        )
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (justLogged != null) "SAVED" else "LOG TOWER",
                fontSize = 38.dp.asSp(),
                lineHeight = 42.dp.asSp(),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = when {
                    justLogged != null ->
                        listOfNotNull(justLogged.bands, justLogged.siteLabel.takeIf { !privacyMode })
                            .joinToString(" • ")
                    hasGps -> "GPS ready • $logCount saved"
                    else -> "Finding GPS • $logCount saved"
                },
                fontSize = 18.dp.asSp(),
                lineHeight = 22.dp.asSp(),
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Sizes here are already large, so they don't grow again with the system font size and overflow the screen. */
@Composable
private fun Dp.asSp(): TextUnit = with(LocalDensity.current) { toSp() }
