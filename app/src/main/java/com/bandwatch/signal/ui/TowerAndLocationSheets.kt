package com.bandwatch.signal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.data.TowerNote
import com.bandwatch.signal.data.TowerSiteIdentity
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.util.GeoFix
import com.bandwatch.signal.util.TowerLookupHelper
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Compact flat AMOLED banner shown directly beneath the top status ribbon whenever the user
 * connects to a tower they have labeled (e.g. "Home Site"). Hidden in Privacy Mode.
 */
@Composable
internal fun ActiveTowerLabelBanner(
    note: TowerNote,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = RfColors.SaBright,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = note.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = RfColors.SaBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "· ${note.siteIdLabel}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted,
                    maxLines = 1
                )
            }
            if (note.note.isNotBlank()) {
                Text(
                    text = note.note,
                    fontSize = 11.sp,
                    color = RfColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(start = 20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.Edit,
            contentDescription = "Edit tower note",
            tint = RfColors.TextMuted,
            modifier = Modifier.size(15.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CopyLocationBottomSheet(
    onDismiss: () -> Unit,
    onCopyText: (String, String, String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenLocationSettings: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var geoFix by remember { mutableStateOf<GeoFix?>(TowerLookupHelper.getBestLastKnownGeoFix(context)) }
    var isRefreshing by remember { mutableStateOf(true) }

    fun refreshFix() {
        isRefreshing = true
        TowerLookupHelper.requestFreshGeoFix(context) { fix ->
            if (fix != null) {
                geoFix = fix
            }
            isRefreshing = false
        }
    }

    LaunchedEffect(Unit) {
        refreshFix()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = RfColors.Surface,
        contentColor = RfColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Copy Exact Location",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = RfColors.TextPrimary
                    )
                    Text(
                        text = "Direct GPS coordinates or Google Maps link",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                }
                IconButton(onClick = { refreshFix() }) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            color = RfColors.NsaCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh GPS fix",
                            tint = RfColors.NsaCyan
                        )
                    }
                }
            }

            val fix = geoFix
            if (fix == null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = RfColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RfColors.Hairline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isRefreshing) {
                                "Acquiring GPS fix..."
                            } else {
                                "No GPS fix available. Make sure system Location is turned ON."
                            },
                            fontSize = 12.sp,
                            color = RfColors.TextSecondary
                        )
                        if (!isRefreshing) {
                            OutlinedButton(
                                onClick = onOpenLocationSettings,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, RfColors.NsaCyan.copy(alpha = 0.5f))
                            ) {
                                Text("Open Location Settings", fontSize = 12.sp, color = RfColors.NsaCyan)
                            }
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = RfColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RfColors.Hairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = fix.coordinatesText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextPrimary
                        )
                        val meta = buildString {
                            fix.accuracyMeters?.let { append("±${it.roundToInt()} m") }
                            fix.provider?.takeIf { it.isNotBlank() }?.let {
                                if (isNotEmpty()) append(" • ")
                                append(it.uppercase(Locale.US))
                            }
                            if (isRefreshing) {
                                if (isNotEmpty()) append(" • ")
                                append("Refining fix...")
                            }
                        }
                        if (meta.isNotEmpty()) {
                            Text(
                                text = meta,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.TextMuted
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = fix.googleMapsUrl,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.NsaCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onCopyText(
                                "Coordinates",
                                fix.coordinatesText,
                                "Copied ${fix.coordinatesText}"
                            )
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RfColors.NsaCyan,
                            contentColor = RfColors.Background
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Copy Direct Coordinates",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onCopyText(
                                "Google Maps Link",
                                fix.googleMapsUrl,
                                "Copied Google Maps link"
                            )
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.SaEmerald.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RfColors.Background,
                            contentColor = RfColors.SaBright
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Place,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Copy Google Maps Link",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onOpenExternalUrl(fix.googleMapsUrl)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.Hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RfColors.Background,
                            contentColor = RfColors.TextSecondary
                        ),
                        contentPadding = PaddingValues(vertical = 10.dp)
                    ) {
                        Text(
                            text = "Open in Google Maps",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TowerNoteBottomSheet(
    activeSite: TowerSiteIdentity?,
    allNotes: Map<String, TowerNote>,
    onSave: (TowerSiteIdentity, String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingIdentity by remember(activeSite?.siteKey) { mutableStateOf(activeSite) }
    val existingForEditing = editingIdentity?.let { allNotes[it.siteKey] }

    var nameInput by remember(editingIdentity?.siteKey, existingForEditing?.updatedAtMs) {
        mutableStateOf(existingForEditing?.name.orEmpty())
    }
    var noteInput by remember(editingIdentity?.siteKey, existingForEditing?.updatedAtMs) {
        mutableStateOf(existingForEditing?.note.orEmpty())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = RfColors.Surface,
        contentColor = RfColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    text = "Tower Label & Notes",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = RfColors.TextPrimary
                )
                Text(
                    text = "Labels automatically appear whenever you connect to this site",
                    fontSize = 11.sp,
                    color = RfColors.TextSecondary
                )
            }

            val target = editingIdentity
            if (target == null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = RfColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RfColors.Hairline)
                ) {
                    Text(
                        text = "No active tower ID (eNB / gNB) detected yet. Wait for a cellular lock to label the current tower.",
                        fontSize = 12.sp,
                        color = RfColors.TextSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = RfColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RfColors.Hairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = target.siteIdLabel,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.NsaCyan
                            )
                            val carrierMeta = buildString {
                                append(target.carrierName)
                                target.plmn?.let { append(" • $it") }
                            }
                            Text(
                                text = carrierMeta,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.TextMuted
                            )
                        }

                        // Site Name input
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "SITE NAME",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.TextMuted
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = RfColors.Surface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, RfColors.Border)
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                                    if (nameInput.isEmpty()) {
                                        Text(
                                            text = "e.g. Home Site, Work Macro, I-10 Small Cell",
                                            fontSize = 12.sp,
                                            color = RfColors.TextMuted
                                        )
                                    }
                                    BasicTextField(
                                        value = nameInput,
                                        onValueChange = { nameInput = it },
                                        singleLine = true,
                                        cursorBrush = SolidColor(RfColors.SaBright),
                                        textStyle = TextStyle(
                                            color = RfColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        // Optional Notes input
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "NOTES (OPTIONAL)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.TextMuted
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = RfColors.Surface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, RfColors.Border)
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                                    if (noteInput.isEmpty()) {
                                        Text(
                                            text = "Antenna setup, bands, location notes...",
                                            fontSize = 12.sp,
                                            color = RfColors.TextMuted
                                        )
                                    }
                                    BasicTextField(
                                        value = noteInput,
                                        onValueChange = { noteInput = it },
                                        minLines = 2,
                                        maxLines = 4,
                                        cursorBrush = SolidColor(RfColors.SaBright),
                                        textStyle = TextStyle(
                                            color = RfColors.TextPrimary,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (existingForEditing != null) {
                                OutlinedButton(
                                    onClick = {
                                        onDelete(target.siteKey)
                                        nameInput = ""
                                        noteInput = ""
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, RfColors.ErrorRed.copy(alpha = 0.55f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = RfColors.ErrorRed
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Delete", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                            Button(
                                onClick = {
                                    onSave(target, nameInput, noteInput)
                                    onDismiss()
                                },
                                enabled = nameInput.isNotBlank() || noteInput.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RfColors.SaEmerald,
                                    contentColor = RfColors.Background
                                )
                            ) {
                                Text(
                                    text = if (existingForEditing != null) "Update Site Label" else "Save Site Label",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }

            // Saved Sites directory
            val sortedSaved = remember(allNotes) {
                allNotes.values.sortedByDescending { it.updatedAtMs }
            }
            if (sortedSaved.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "SAVED SITES (${sortedSaved.size})",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = RfColors.Background,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.Hairline)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            sortedSaved.forEachIndexed { idx, saved ->
                                val isCurrent = saved.siteKey == activeSite?.siteKey
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            editingIdentity = TowerSiteIdentity(
                                                siteKey = saved.siteKey,
                                                siteIdLabel = saved.siteIdLabel,
                                                plmn = saved.plmn,
                                                carrierName = saved.carrierName
                                            )
                                        }
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = saved.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isCurrent) RfColors.SaBright else RfColors.TextPrimary
                                            )
                                            if (isCurrent) {
                                                Text(
                                                    text = "ACTIVE",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = RfColors.SaBright
                                                )
                                            }
                                        }
                                        Text(
                                            text = buildString {
                                                append(saved.siteIdLabel)
                                                if (saved.carrierName.isNotBlank()) append(" • ${saved.carrierName}")
                                                saved.plmn?.let { append(" ($it)") }
                                            },
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = RfColors.TextMuted
                                        )
                                        if (saved.note.isNotBlank()) {
                                            Text(
                                                text = saved.note,
                                                fontSize = 10.sp,
                                                color = RfColors.TextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onDelete(saved.siteKey) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = "Delete ${saved.name}",
                                            tint = RfColors.TextMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (idx < sortedSaved.lastIndex) {
                                    HorizontalDivider(
                                        color = RfColors.Hairline.copy(alpha = 0.65f),
                                        thickness = 0.75.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
