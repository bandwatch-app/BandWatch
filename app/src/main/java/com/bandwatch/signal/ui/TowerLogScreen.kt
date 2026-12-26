package com.bandwatch.signal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.data.TowerSighting
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.util.TowerLookupHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val LOG_TIME_FORMAT = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Composable
internal fun TowerLogScreen(
    sightings: List<TowerSighting>,
    marketVendors: Map<Long, String>,
    privacyMode: Boolean,
    showTowerIds: Boolean,
    onSaveCsv: () -> Unit,
    onShareCsv: () -> Unit,
    onSetNote: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onClear: () -> Unit,
    onCopyText: (label: String, value: String, toast: String) -> Unit,
    onOpenMap: (String) -> Unit,
    onExit: () -> Unit
) {
    BackHandler(onBack = onExit)

    var editing by remember { mutableStateOf<TowerSighting?>(null) }
    var deleting by remember { mutableStateOf<TowerSighting?>(null) }
    var clearing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RfColors.Background)
            .safeDrawingPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Tower Log (${sightings.size})",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = RfColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onExit) {
                Icon(Icons.Rounded.Close, contentDescription = "Close tower log", tint = RfColors.TextSecondary)
            }
        }
        if (sightings.isEmpty()) {
            Text(
                text = "Nothing logged yet. Tap Log Tower on the main screen or in Driving Mode when you see something new.",
                fontSize = 13.sp,
                color = RfColors.TextSecondary,
                modifier = Modifier.padding(vertical = 16.dp)
            )
            return@Column
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onSaveCsv,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RfColors.NsaCyan,
                    contentColor = RfColors.Background
                )
            ) {
                Text("Save CSV", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onShareCsv,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, RfColors.NsaCyan.copy(alpha = 0.45f))
            ) {
                Text("Share CSV", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RfColors.NsaCyan)
            }
        }
        Text(
            text = "The CSV holds the exact GPS spot for each entry" +
                if (privacyMode) ", even in Privacy Mode." else ".",
            fontSize = 11.sp,
            color = RfColors.TextMuted,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(sightings, key = { it.id }) { sighting ->
                SightingRow(
                    sighting = sighting,
                    marketVendor = marketVendors[sighting.id],
                    privacyMode = privacyMode,
                    showTowerIds = showTowerIds,
                    onCopyText = onCopyText,
                    onOpenMap = onOpenMap,
                    onEditNote = { editing = sighting },
                    onDelete = { deleting = sighting }
                )
                HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
            }
            item {
                TextButton(onClick = { clearing = true }) {
                    Text("Clear log", fontSize = 12.sp, color = RfColors.ErrorRed)
                }
            }
        }
    }

    editing?.let { sighting ->
        var note by remember(sighting.id) { mutableStateOf(sighting.note) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = RfColors.Surface,
            title = { Text("Note", color = RfColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("What did you see?") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetNote(sighting.id, note)
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
    deleting?.let { sighting ->
        ConfirmDelete(
            title = "Delete this entry?",
            onConfirm = { onDelete(sighting.id) },
            onDismiss = { deleting = null }
        )
    }
    if (clearing) {
        ConfirmDelete(
            title = "Delete all ${sightings.size} entries?",
            onConfirm = onClear,
            onDismiss = { clearing = false }
        )
    }
}

@Composable
private fun ConfirmDelete(title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RfColors.Surface,
        title = { Text(title, color = RfColors.TextPrimary) },
        text = { Text("This can't be undone. Save a CSV first if you want to keep a copy.") },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text("Delete", color = RfColors.ErrorRed) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SightingRow(
    sighting: TowerSighting,
    marketVendor: String?,
    privacyMode: Boolean,
    showTowerIds: Boolean,
    onCopyText: (label: String, value: String, toast: String) -> Unit,
    onOpenMap: (String) -> Unit,
    onEditNote: () -> Unit,
    onDelete: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = sighting.bands,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Column(horizontalAlignment = Alignment.End) {
                val signals = listOfNotNull(
                    sighting.lteRsrpDbm?.let { "LTE $it dBm" },
                    sighting.nrRsrpDbm?.let { "NR $it dBm" }
                ).ifEmpty { listOf(sighting.rsrpDbm?.let { "$it dBm" } ?: "-- dBm") }
                signals.forEach { signal ->
                    Text(
                        text = signal,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                }
            }
        }
        Text(
            text = listOfNotNull(
                sighting.network,
                sighting.carrier,
                if (privacyMode) sighting.towerIdLabel.takeIf { showTowerIds } else sighting.siteLabel
            ).joinToString(" • "),
            fontSize = 12.sp,
            color = RfColors.TextSecondary
        )
        if (marketVendor != null) {
            Text(text = "Market vendor: $marketVendor", fontSize = 12.sp, color = RfColors.TextSecondary)
        }
        Text(
            text = LOG_TIME_FORMAT.format(Instant.ofEpochMilli(sighting.timeMs).atZone(ZoneId.systemDefault())),
            fontSize = 12.sp,
            color = RfColors.TextMuted
        )
        val lat = sighting.latitude
        val lon = sighting.longitude
        val coordinates = if (lat != null && lon != null) TowerLookupHelper.formatCoordinates(lat, lon) else null
        Text(
            text = when {
                coordinates == null -> "No GPS fix for this one"
                privacyMode -> "GPS saved, hidden by Privacy Mode"
                else -> coordinates
            },
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextMuted
        )
        if (sighting.note.isNotEmpty() && !privacyMode) {
            Text(
                text = sighting.note,
                fontSize = 13.sp,
                color = RfColors.LteAmber,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        // These stay in Privacy Mode, since they don't show the location on screen.
        val mapsUrl = sighting.mapsUrl
        if (coordinates != null && mapsUrl != null) {
            FlowRow {
                TextButton(onClick = { onCopyText("Coordinates", coordinates, "Coordinates copied") }) {
                    Text("Copy coordinates", fontSize = 12.sp)
                }
                TextButton(onClick = { onCopyText("Google Maps link", mapsUrl, "Maps link copied") }) {
                    Text("Copy Maps link", fontSize = 12.sp)
                }
                TextButton(onClick = { onOpenMap(mapsUrl) }) {
                    Text("Open in Google Maps", fontSize = 12.sp)
                }
            }
        }
        Row {
            TextButton(onClick = onEditNote) {
                Text(if (sighting.note.isEmpty()) "Add note" else "Edit note", fontSize = 12.sp)
            }
            TextButton(onClick = onDelete) { Text("Delete", fontSize = 12.sp, color = RfColors.TextMuted) }
        }
    }
}
