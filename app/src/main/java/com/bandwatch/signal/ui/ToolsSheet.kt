package com.bandwatch.signal.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.R
import com.bandwatch.signal.data.TrafficProgress
import com.bandwatch.signal.shizuku.SamsungMenu
import com.bandwatch.signal.ui.theme.RfColors

/**
 * Borderless 4-column quick-action strip on pure AMOLED black for core RF lookups.
 * Stays visible in Privacy Mode with a generic "Tower Note" label.
 */
@Composable
internal fun MinimalQuickActionsRow(
    hasActiveTowerNote: Boolean,
    onOpenCountySpectrum: () -> Unit,
    onOpenCellMapper: () -> Unit,
    onOpenCopyLocation: () -> Unit,
    onOpenTowerNote: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        QuickActionItem(
            label = "Spectrum",
            tint = RfColors.NsaCyan,
            onClick = onOpenCountySpectrum,
            modifier = Modifier.weight(1f),
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_bandwatch_mark),
                    contentDescription = null,
                    tint = RfColors.NsaCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        QuickActionItem(
            label = "CellMapper",
            tint = RfColors.SaBright,
            onClick = onOpenCellMapper,
            modifier = Modifier.weight(1f),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Place,
                    contentDescription = null,
                    tint = RfColors.SaBright,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        QuickActionItem(
            label = "Copy GPS",
            tint = RfColors.TextSecondary,
            onClick = onOpenCopyLocation,
            modifier = Modifier.weight(1f),
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_my_location),
                    contentDescription = null,
                    tint = RfColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        QuickActionItem(
            label = "Tower Note",
            tint = if (hasActiveTowerNote) RfColors.LteAmber else RfColors.TextSecondary,
            onClick = onOpenTowerNote,
            modifier = Modifier.weight(1f),
            icon = {
                Icon(
                    imageVector = if (hasActiveTowerNote) Icons.Rounded.Star else Icons.Rounded.Edit,
                    contentDescription = null,
                    tint = if (hasActiveTowerNote) RfColors.LteAmber else RfColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
    }
}

@Composable
private fun QuickActionItem(
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        icon()
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Grounded pure-AMOLED footer combining the 4 borderless quick actions with the slim 3-button dock.
 * Keeps all core controls one tap away while leaving the upper canvas purely for live RF telemetry.
 */
@Composable
internal fun MinimalBottomDock(
    hasActiveTowerNote: Boolean,
    traffic: TrafficProgress?,
    onOpenCountySpectrum: () -> Unit,
    onOpenCellMapper: () -> Unit,
    onOpenCopyLocation: () -> Unit,
    onOpenTowerNote: () -> Unit,
    onLogTower: () -> Unit,
    onToggleTraffic: () -> Unit,
    onOpenTools: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Background
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
            Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                MinimalQuickActionsRow(
                    hasActiveTowerNote = hasActiveTowerNote,
                    onOpenCountySpectrum = onOpenCountySpectrum,
                    onOpenCellMapper = onOpenCellMapper,
                    onOpenCopyLocation = onOpenCopyLocation,
                    onOpenTowerNote = onOpenTowerNote
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (traffic != null) {
                    OutlinedButton(
                        onClick = onToggleTraffic,
                        modifier = Modifier
                            .weight(1.8f)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.LteAmber.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RfColors.LteAmber.copy(alpha = 0.12f),
                            contentColor = RfColors.LteAmber
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = "Stop · ${traffic.megabytes} MB · ${traffic.mbps} Mbps",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onLogTower,
                        modifier = Modifier
                            .weight(0.72f)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RfColors.LteAmber,
                            contentColor = RfColors.Background
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Log",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenTools,
                        modifier = Modifier
                            .width(44.dp)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.Hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RfColors.Surface,
                            contentColor = RfColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tools),
                            contentDescription = "Tools",
                            tint = RfColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = onLogTower,
                        modifier = Modifier
                            .weight(1.18f)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RfColors.LteAmber,
                            contentColor = RfColors.Background
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Log Tower",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onToggleTraffic,
                        modifier = Modifier
                            .weight(0.95f)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.Hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RfColors.Surface,
                            contentColor = RfColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bolt),
                            contentDescription = null,
                            tint = RfColors.NsaCyan,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Wake 5G",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenTools,
                        modifier = Modifier
                            .weight(0.87f)
                            .height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.Hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RfColors.Surface,
                            contentColor = RfColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tools),
                            contentDescription = null,
                            tint = RfColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Tools",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolsBottomSheet(
    towerLogCount: Int,
    onOpenDriveMode: () -> Unit,
    onOpenTowerLog: () -> Unit,
    onOpenMiniWindow: (() -> Unit)?,
    onOpenSamsungMenu: ((SamsungMenu) -> Unit)?,
    onOpenQos: (() -> Unit)?,
    showBandSelection: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = RfColors.Surface,
        contentColor = RfColors.TextPrimary
    ) {
        ToolsSheetContent(
            towerLogCount = towerLogCount,
            onOpenDriveMode = onOpenDriveMode,
            onOpenTowerLog = onOpenTowerLog,
            onOpenMiniWindow = onOpenMiniWindow,
            onOpenSamsungMenu = onOpenSamsungMenu,
            onOpenQos = onOpenQos,
            showBandSelection = showBandSelection,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun ToolsSheetContent(
    towerLogCount: Int,
    onOpenDriveMode: () -> Unit,
    onOpenTowerLog: () -> Unit,
    onOpenMiniWindow: (() -> Unit)?,
    onOpenSamsungMenu: ((SamsungMenu) -> Unit)?,
    onOpenQos: (() -> Unit)?,
    showBandSelection: Boolean,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
            Text(
                text = "Tools",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = RfColors.TextPrimary,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            ToolsSectionHeader("FIELD & LOGGING")

            ToolSheetRow(
                iconRes = R.drawable.ic_directions_car,
                iconTint = RfColors.SaBright,
                title = "Driving Mode",
                subtitle = "Large signal readout & one-tap tower logging",
                onClick = {
                    onDismiss()
                    onOpenDriveMode()
                }
            )

            ToolSheetRow(
                iconRes = R.drawable.ic_list,
                iconTint = RfColors.LteAmber,
                title = "Tower Log ($towerLogCount)",
                subtitle = "Saved sightings, notes, map links & CSV export",
                onClick = {
                    onDismiss()
                    onOpenTowerLog()
                }
            )

            if (onOpenMiniWindow != null) {
                ToolSheetRow(
                    iconRes = R.drawable.ic_pip,
                    iconTint = RfColors.NsaCyan,
                    title = "Mini Window",
                    subtitle = "Floating picture-in-picture overlay above other apps",
                    onClick = {
                        onDismiss()
                        onOpenMiniWindow()
                    }
                )
            }

            if (onOpenQos != null) {
                ToolSheetRow(
                    iconRes = R.drawable.ic_tune,
                    iconTint = RfColors.NsaCyan,
                    title = "SIM QoS",
                    subtitle = "QCI and 5QI by SIM",
                    onClick = {
                        onDismiss()
                        onOpenQos()
                    }
                )
            }

            if (onOpenSamsungMenu != null) {
                HorizontalDivider(
                    color = RfColors.Hairline,
                    thickness = 1.dp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                ToolsSectionHeader("SAMSUNG SERVICE MENUS")

                ToolSheetRow(
                    iconRes = R.drawable.ic_tune,
                    iconTint = RfColors.TextPrimary,
                    title = "Band Combos *#0011#",
                    subtitle = "Live carrier aggregation & Samsung modem view",
                    onClick = {
                        onDismiss()
                        onOpenSamsungMenu(SamsungMenu.NETWORK_INFO)
                    }
                )

                if (showBandSelection) {
                    ToolSheetRow(
                        iconRes = R.drawable.ic_tune,
                        iconTint = RfColors.LegacyPurple,
                        title = "Band Select *#2263#",
                        subtitle = "Lock or unlock LTE and 5G bands",
                        onClick = {
                            onDismiss()
                            onOpenSamsungMenu(SamsungMenu.BAND_SELECTION)
                        }
                    )
                }
            }
    }
}

@Composable
private fun ToolsSectionHeader(label: String) {
    Text(
        text = label,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        color = RfColors.TextMuted,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
internal fun ToolSheetRow(
    @DrawableRes iconRes: Int,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(RfColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = RfColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = RfColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
