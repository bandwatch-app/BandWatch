package com.bandwatch.signal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
    privacyMode: Boolean,
    onSaveCsv: () -> Unit,
    onShareCsv: () -> Unit,
    onSetNote: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onClear: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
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
                    privacyMode = privacyMode,
                    onOpenMap = onOpenExternalUrl,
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

@Composable
private fun SightingRow(
    sighting: TowerSighting,
    privacyMode: Boolean,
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
            Text(
                text = sighting.rsrpDbm?.let { "$it dBm" } ?: "-- dBm",
                fontSize = 15.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextSecondary
            )
        }
        Text(
            text = listOfNotNull(
                sighting.network,
                sighting.carrier,
                sighting.siteLabel.takeIf { !privacyMode }
            ).joinToString(" • "),
            fontSize = 12.sp,
            color = RfColors.TextSecondary
        )
        Text(
            text = LOG_TIME_FORMAT.format(Instant.ofEpochMilli(sighting.timeMs).atZone(ZoneId.systemDefault())),
            fontSize = 12.sp,
            color = RfColors.TextMuted
        )
        if (!privacyMode) {
            val lat = sighting.latitude
            val lon = sighting.longitude
            Text(
                text = if (lat != null && lon != null) {
                    TowerLookupHelper.formatCoordinates(lat, lon)
                } else {
                    "No GPS fix for this one"
                },
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted
            )
        }
        if (sighting.note.isNotEmpty() && !privacyMode) {
            Text(
                text = sighting.note,
                fontSize = 13.sp,
                color = RfColors.LteAmber,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Row {
            sighting.mapsUrl?.takeIf { !privacyMode }?.let { url ->
                TextButton(onClick = { onOpenMap(url) }) { Text("Map", fontSize = 12.sp) }
            }
            TextButton(onClick = onEditNote) {
                Text(if (sighting.note.isEmpty()) "Add note" else "Edit note", fontSize = 12.sp)
            }
            TextButton(onClick = onDelete) { Text("Delete", fontSize = 12.sp, color = RfColors.TextMuted) }
        }
    }
}
