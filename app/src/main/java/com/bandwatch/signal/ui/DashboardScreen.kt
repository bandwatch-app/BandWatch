package com.bandwatch.signal.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.BuildConfig
import com.bandwatch.signal.R
import com.bandwatch.signal.data.CountyBandHolding
import com.bandwatch.signal.data.CountyCarrierHoldings
import com.bandwatch.signal.data.FccSpectrumRepository
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.TowerNote
import com.bandwatch.signal.data.TowerNoteStore
import com.bandwatch.signal.data.TowerSiteIdentity
import com.bandwatch.signal.data.TxBandGroup
import com.bandwatch.signal.data.TxLeaseAttribution
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.NrSignal
import com.bandwatch.signal.model.SignalQuality
import com.bandwatch.signal.model.SimSlotInfo
import com.bandwatch.signal.model.StatusBarIconMode
import com.bandwatch.signal.rf.RfBandLookup
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.ui.theme.networkColor
import com.bandwatch.signal.util.ModemReport
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    snapshot: CellularSnapshot,
    settings: AppSettings,
    fccSpectrumState: FccSpectrumUiState,
    towerNotes: Map<String, TowerNote>,
    towerLogCount: Int,
    onLogTower: () -> Unit,
    onOpenDriveMode: () -> Unit,
    onOpenTowerLog: () -> Unit,
    onOpenSamsungNetworkInfo: (() -> Unit)?,
    onRequestPermissions: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onRefreshNow: () -> Unit,
    onSelectSim: (Int) -> Unit,
    onSelectAutoSim: () -> Unit,
    onToggleNotification: (Boolean) -> Unit,
    onChangeIconMode: (StatusBarIconMode) -> Unit,
    onChangeRefreshInterval: (Int) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onTogglePrivacyMode: (Boolean) -> Unit,
    onSaveTowerNote: (TowerSiteIdentity, String, String) -> Unit,
    onDeleteTowerNote: (String) -> Unit,
    onLoadFccSpectrum: () -> Unit,
    onSelectSpectrumCounty: (UsCountyEntry) -> Unit,
    onOpenCellMapper: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onCopyText: (String, String, String) -> Unit
) {
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showFccSpectrumSheet by rememberSaveable { mutableStateOf(false) }
    var showCopyLocationSheet by rememberSaveable { mutableStateOf(false) }
    var showTowerNoteSheet by rememberSaveable { mutableStateOf(false) }
    var expandedCarrierKey by rememberSaveable { mutableStateOf<String?>(null) }
    var neighborsExpanded by rememberSaveable { mutableStateOf(false) }

    val orderedCarriers = buildDisplayOrderedCells(snapshot)
    val isNsa = snapshot.mode.is5G && !snapshot.mode.isStandalone
    val activeSite = remember(snapshot) { TowerNoteStore.resolveActiveSite(snapshot) }
    val activeTowerNote = activeSite?.let { towerNotes[it.siteKey] }

    Scaffold(
        containerColor = RfColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RfColors.Background,
                    titleContentColor = RfColors.TextPrimary
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bandwatch_mark),
                            contentDescription = null,
                            tint = networkColor(snapshot.networkOwner) ?: modeAccentColor(snapshot.mode),
                            modifier = Modifier.size(23.dp)
                        )
                        Text(
                            text = "BandWatch",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = RfColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { onToggleNotification(!settings.notificationEnabled) }) {
                        if (settings.notificationEnabled) {
                            Icon(
                                imageVector = Icons.Rounded.Notifications,
                                contentDescription = "Toggle status bar monitor",
                                tint = RfColors.SaBright
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_notifications_off),
                                contentDescription = "Toggle status bar monitor",
                                tint = RfColors.TextMuted
                            )
                        }
                    }
                    IconButton(onClick = onRefreshNow) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh cellular data",
                            tint = RfColors.TextSecondary
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = RfColors.TextSecondary
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)
        ) {
            if (!snapshot.hasRequiredPermissions) {
                item {
                    PermissionRequiredBanner(onGrantClick = onRequestPermissions)
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            if (snapshot.hasRequiredPermissions && !snapshot.locationServicesEnabled) {
                item {
                    LocationDisabledBanner(onOpenLocationSettings = onOpenLocationSettings)
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            if (snapshot.simSlots.size > 1) {
                item {
                    MinimalSimStrip(
                        slots = snapshot.simSlots,
                        activeSubId = snapshot.activeSubId,
                        isAutoSimMode = snapshot.isAutoSimMode,
                        onSelectAutoSim = onSelectAutoSim,
                        onSelectSim = onSelectSim
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            // Sleek single-line Mode + AT&T Site + CA Ribbon
            item {
                StatusModeRibbon(snapshot = snapshot)
                HorizontalDivider(
                    color = networkColor(snapshot.networkOwner)?.copy(alpha = 0.6f) ?: RfColors.Hairline,
                    thickness = 1.dp,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            // Saved Tower Label & Note banner (e.g. "Home Site") — hidden in Privacy Mode
            if (!settings.privacyMode && activeTowerNote != null) {
                item(key = "active_tower_label") {
                    ActiveTowerLabelBanner(
                        note = activeTowerNote,
                        onClick = { showTowerNoteSheet = true }
                    )
                    HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
                }
            }

            // Unified Minimalist Carrier Blocks (one clean block per active band, zero duplication)
            if (orderedCarriers.isEmpty()) {
                item {
                    EmptySignalSection(snapshot = snapshot)
                }
            } else {
                orderedCarriers.forEachIndexed { idx, cell ->
                    val carrierKey = "${cell.tech.name}_${cell.bandSummary}_${cell.pci}_${cell.channelNumber}"
                    item(key = "carrier_${idx}_$carrierKey") {
                        MinimalCarrierSection(
                            cell = cell,
                            roleTag = carrierRoleTag(cell, snapshot, isNsa),
                            snapshot = snapshot,
                            privacyMode = settings.privacyMode,
                            isFirstSection = idx == 0,
                            expanded = expandedCarrierKey == carrierKey,
                            onToggleExpand = {
                                expandedCarrierKey = if (expandedCarrierKey == carrierKey) null else carrierKey
                            }
                        )
                        HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
                    }
                }

                // If 5G NSA is active but the device modem hides the secondary NR band, show a crisp 1-line note
                if (snapshot.modemHidNrCellInNsa) {
                    item(key = "hidden_nr_leg") {
                        HiddenNrMinimalSection(snapshot.hiddenNrSignal)
                        HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
                    }
                }
            }

            // Minimalist Neighbor Cells Footer
            if (snapshot.hasRequiredPermissions) {
                item {
                    MinimalNeighborsSection(
                        neighbors = snapshot.neighborCells,
                        privacyMode = settings.privacyMode,
                        expanded = neighborsExpanded,
                        onToggleExpand = { neighborsExpanded = !neighborsExpanded }
                    )
                }
            }

            // Minimalist RF Lookup Tools Grid (County Spectrum, CellMapper, Copy GPS, Tower Note)
            if (snapshot.hasRequiredPermissions) {
                item(key = "rf_tools_bar") {
                    HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
                    RfLookupToolsRow(
                        towerLogCount = towerLogCount,
                        onLogTower = onLogTower,
                        onOpenDriveMode = onOpenDriveMode,
                        onOpenTowerLog = onOpenTowerLog,
                        onOpenSamsungNetworkInfo = onOpenSamsungNetworkInfo,
                        activeTowerLabel = if (settings.privacyMode) null else activeTowerNote?.name,
                        onOpenCountySpectrum = {
                            showFccSpectrumSheet = true
                            onLoadFccSpectrum()
                        },
                        onOpenCellMapper = onOpenCellMapper,
                        onOpenCopyLocation = {
                            showCopyLocationSheet = true
                        },
                        onOpenTowerNote = {
                            showTowerNoteSheet = true
                        }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            settings = settings,
            carrierWidthsSummary = snapshot.carrierWidthsSummary,
            onCopyModemReport = {
                onCopyText("BandWatch modem report", ModemReport.forThisPhone(snapshot), "Modem report copied")
            },
            onDismiss = { showSettingsSheet = false },
            onToggleNotification = onToggleNotification,
            onChangeIconMode = onChangeIconMode,
            onChangeRefreshInterval = onChangeRefreshInterval,
            onToggleKeepScreenOn = onToggleKeepScreenOn,
            onTogglePrivacyMode = onTogglePrivacyMode
        )
    }

    if (showFccSpectrumSheet) {
        FccSpectrumBottomSheet(
            state = fccSpectrumState,
            snapshot = snapshot,
            onDismiss = { showFccSpectrumSheet = false },
            onRefresh = onLoadFccSpectrum,
            onSelectCounty = onSelectSpectrumCounty,
            onOpenExternalUrl = onOpenExternalUrl,
            onCopyText = onCopyText
        )
    }

    if (showCopyLocationSheet) {
        CopyLocationBottomSheet(
            onDismiss = { showCopyLocationSheet = false },
            onCopyText = onCopyText,
            onOpenExternalUrl = onOpenExternalUrl,
            onOpenLocationSettings = onOpenLocationSettings
        )
    }

    if (showTowerNoteSheet) {
        TowerNoteBottomSheet(
            activeSite = activeSite,
            allNotes = towerNotes,
            onSave = onSaveTowerNote,
            onDelete = onDeleteTowerNote,
            onDismiss = { showTowerNoteSheet = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusModeRibbon(snapshot: CellularSnapshot) {
    val accent = modeAccentColor(snapshot.mode)

    val statusText = buildAnnotatedString {
        withStyle(
            SpanStyle(
                color = accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp
            )
        ) {
            append(snapshot.mode.badge)
        }
        snapshot.siteTypeBadge?.let { siteBadge ->
            withStyle(SpanStyle(color = RfColors.TextMuted, fontSize = 12.sp)) {
                append("  ·  ")
            }
            withStyle(
                SpanStyle(
                    color = RfColors.LegacyPurple,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            ) {
                append(siteBadge)
            }
        }
        snapshot.caBadgeLabel?.let { caLabel ->
            withStyle(SpanStyle(color = RfColors.TextMuted, fontSize = 12.sp)) {
                append("  ·  ")
            }
            withStyle(
                SpanStyle(
                    color = RfColors.TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            ) {
                append(caLabel)
            }
        }
    }

    val carrierText = buildString {
        append(snapshot.operatorName)
        snapshot.plmn?.let { append(" • $it") }
        if (snapshot.isRoaming) append(" • ROAM")
    }

    // The carrier sits at the end of the line, and drops to its own line when both don't fit.
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = statusText,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 12.dp)
        )
        if (snapshot.isWifiCalling) {
            Text(
                text = "Wi-Fi Calling (IWLAN)",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.SaBright,
                maxLines = 1,
                modifier = Modifier.padding(end = 12.dp)
            )
        }
        if (snapshot.hasRequiredPermissions) {
            Text(
                text = carrierText,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = networkColor(snapshot.networkOwner) ?: RfColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MinimalCarrierSection(
    cell: CellSnapshot,
    roleTag: String,
    snapshot: CellularSnapshot,
    privacyMode: Boolean,
    isFirstSection: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val techAccent = techAccentColor(cell.tech)
    val rsrp = cell.primarySignalDbm
    val rsrpQuality = RfBandLookup.rateRsrp(rsrp)
    val rsrpColor = qualityColor(rsrpQuality)
    val barCount = RfBandLookup.rsrpBars(rsrp, fallbackLevel = cell.signalLevel)
    val fraction = RfBandLookup.rsrpFraction(rsrp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .padding(vertical = 14.dp)
    ) {
        // Row 1: Huge Band + Spectrum on left | Calibrated Bars + Big RSRP on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = cell.bandSummary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append(roleTag)
                            cell.band?.duplex?.label?.takeIf { it.isNotBlank() }?.let { append(" • $it") }
                        },
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = techAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val specLine = buildString {
                        cell.band?.commonName?.let { append(it) }
                        cell.bandwidthMhzFormatted?.let {
                            if (isNotEmpty()) append(" • ")
                            append(it)
                        }
                    }.ifBlank { cell.tech.shortLabel }
                    Text(
                        text = specLine,
                        fontSize = 12.sp,
                        color = RfColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SignalBarsIndicator(
                    level = barCount,
                    color = rsrpColor
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = rsrp?.toString() ?: "--",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (rsrp != null) rsrpColor else RfColors.TextMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "dBm",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Row 2: Signature razor-thin full-width gradient signal gauge
        GradientSignalBar(fraction = fraction)

        Spacer(modifier = Modifier.height(10.dp))

        // Row 3: Clean inline RF channel specs (PCI omitted in Privacy Mode)
        val rfPairs = buildList {
            RfBandLookup.formatFrequencyMhz(cell.frequencyMhz)?.let { add("DL" to it) }
            cell.channelNumber?.let { add(cell.channelLabel to it.toString()) }
            if (!privacyMode) {
                cell.pci?.let { add("PCI" to it.toString()) }
            }
        }
        if (rfPairs.isNotEmpty()) {
            InlineTelemetryLine(pairs = rfPairs)
        }
        if (isFirstSection) {
            snapshot.aggregatedWidths?.let { InlineTelemetryLine(pairs = listOf(it)) }
        }

        // Row 4: Tower identity + TAC + TA distance (completely omitted in Privacy Mode)
        val towerPairs = if (privacyMode) {
            emptyList()
        } else {
            buildList {
                if (cell.tech == NetworkTech.LTE && cell.enbId != null && cell.sectorId != null) {
                    add("eNB" to "${cell.enbId}/${cell.sectorId}")
                } else if (cell.tech == NetworkTech.NR && cell.gnbId24 != null) {
                    add("gNB" to cell.gnbId24.toString())
                }
                cell.tac?.let { add("TAC" to it.toString()) }
                RfBandLookup.formatTimingAdvance(cell.timingAdvance)?.let { add("" to it) }
                if (cell.tech == NetworkTech.LTE && cell.timingAdvance == null) {
                    cell.cellId?.let { add("GCI" to String.format("%08X", it)) }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (towerPairs.isNotEmpty()) 4.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (towerPairs.isNotEmpty()) {
                Box(modifier = Modifier.weight(1f)) {
                    InlineTelemetryLine(pairs = towerPairs)
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (expanded) "Less" else "RSRQ/SINR",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Toggle carrier signal details",
                    tint = RfColors.TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // Inline Tap-to-Expand Drill-Down Drawer (RSRQ, SINR, ASU, RSSI, CQI, Radio/Override)
        AnimatedVisibility(visible = expanded) {
            CarrierDrillDownDrawer(
                cell = cell,
                snapshot = snapshot,
                privacyMode = privacyMode,
                showRadioFooter = isFirstSection
            )
        }
    }
}

@Composable
private fun CarrierDrillDownDrawer(
    cell: CellSnapshot,
    snapshot: CellularSnapshot,
    privacyMode: Boolean,
    showRadioFooter: Boolean
) {
    val isNr = cell.tech == NetworkTech.NR
    val rsrqQ = RfBandLookup.rateRsrq(cell.rsrqDb)
    val sinrQ = RfBandLookup.rateSinr(cell.sinrDb)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        color = RfColors.Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CompactQualityGauge(
                    label = if (isNr) "SS-RSRQ" else "RSRQ",
                    valueText = cell.rsrqDb?.let { "$it dB" } ?: "—",
                    fraction = RfBandLookup.rsrqFraction(cell.rsrqDb),
                    quality = rsrqQ,
                    modifier = Modifier.weight(1f)
                )
                CompactQualityGauge(
                    label = if (isNr) "SS-SINR" else "SINR",
                    valueText = cell.sinrDb?.let { "$it dB" } ?: "—",
                    fraction = RfBandLookup.sinrFraction(cell.sinrDb),
                    quality = sinrQ,
                    modifier = Modifier.weight(1f)
                )
            }

            val extraPairs = buildList {
                RfBandLookup.rsrpToAsu(cell.primarySignalDbm)?.let { add("ASU" to it.toString()) }
                cell.rssiDbm?.let { add("RSSI" to "$it dBm") }
                cell.cqi?.let { add("CQI" to it.toString()) }
                if (!privacyMode) {
                    cell.cellId?.let { id ->
                        if (cell.tech == NetworkTech.LTE) {
                            add("ECI" to id.toString())
                            add("GCI" to String.format("%08X", id))
                        } else if (cell.tech == NetworkTech.NR) {
                            add("NCI" to id.toString())
                        }
                    }
                }
            }
            if (extraPairs.isNotEmpty()) {
                InlineTelemetryLine(pairs = extraPairs)
            }

            if (showRadioFooter) {
                HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
                val displaySiteDetail = if (privacyMode) {
                    snapshot.siteTypeDetail?.substringBefore(" (")
                } else {
                    snapshot.siteTypeDetail
                }
                displaySiteDetail?.let { detail ->
                    Text(
                        text = detail,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.LegacyPurple
                    )
                }
                Text(
                    text = "Radio: ${snapshot.dataNetworkTypeName} • Override: ${snapshot.overrideNetworkTypeName}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun CompactQualityGauge(
    label: String,
    valueText: String,
    fraction: Float,
    quality: SignalQuality,
    modifier: Modifier = Modifier
) {
    val barColor = qualityColor(quality)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted
            )
            Text(
                text = valueText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (valueText == "—") RfColors.TextMuted else barColor
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(RfColors.SurfaceElevated)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@Composable
private fun GradientSignalBar(fraction: Float) {
    val gradient = remember {
        Brush.horizontalGradient(
            colors = listOf(
                RfColors.Poor,
                RfColors.Fair,
                RfColors.Good,
                RfColors.Excellent
            )
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.5.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(RfColors.SurfaceElevated)
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(gradient)
            )
        }
    }
}

@Composable
private fun InlineTelemetryLine(pairs: List<Pair<String, String>>) {
    val styled = buildAnnotatedString {
        pairs.forEachIndexed { idx, (label, value) ->
            if (idx > 0) {
                withStyle(SpanStyle(color = RfColors.Hairline)) {
                    append("  •  ")
                }
            }
            if (label.isNotEmpty()) {
                withStyle(SpanStyle(color = RfColors.TextMuted)) {
                    append("$label ")
                }
            }
            withStyle(SpanStyle(color = RfColors.TextPrimary, fontWeight = FontWeight.Medium)) {
                append(value)
            }
        }
    }
    Text(
        text = styled,
        fontSize = 12.sp,
        fontFamily = FontFamily.Monospace,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        lineHeight = 17.sp
    )
}

@Composable
private fun HiddenNrMinimalSection(signal: NrSignal?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "5G NR",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.NsaCyan
            )
            Text(
                text = "NSA ACTIVE",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            signal?.rsrpDbm?.let { rsrp ->
                Text(
                    text = "$rsrp dBm",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = qualityColor(RfBandLookup.rateRsrp(rsrp))
                )
                val quality = listOfNotNull(
                    signal.sinrDb?.let { "SINR $it dB" },
                    signal.rsrqDb?.let { "RSRQ $it dB" }
                )
                if (quality.isNotEmpty()) {
                    Text(
                        text = quality.joinToString(" · "),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                }
            }
            Text(
                text = "Band hidden by phone",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted
            )
        }
    }
}

@Composable
private fun EmptySignalSection(snapshot: CellularSnapshot) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = snapshot.mode.title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = RfColors.TextPrimary
        )
        Text(
            text = snapshot.modeReason,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextSecondary
        )
    }
}

@Composable
private fun MinimalNeighborsSection(
    neighbors: List<CellSnapshot>,
    privacyMode: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val label = if (neighbors.size == 1) "1 Neighbor Cell" else "${neighbors.size} Neighbor Cells"
    val topNeighbor = neighbors.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = neighbors.isNotEmpty(), onClick = onToggleExpand)
            .padding(vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = if (neighbors.isEmpty()) RfColors.TextMuted else RfColors.TextSecondary
            )

            if (topNeighbor != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!expanded) {
                        val preview = buildString {
                            append(topNeighbor.bandSummary)
                            if (!privacyMode) {
                                topNeighbor.pci?.let { append(" PCI $it") }
                            }
                            topNeighbor.primarySignalDbm?.let { append(" ($it dBm)") }
                        }
                        Text(
                            text = preview,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Toggle neighbors",
                        tint = RfColors.TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded && neighbors.isNotEmpty()) {
            Column(modifier = Modifier.padding(top = 10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("BAND", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RfColors.TextMuted, modifier = Modifier.weight(1.1f))
                    if (!privacyMode) {
                        Text("PCI", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RfColors.TextMuted, modifier = Modifier.weight(0.9f))
                    }
                    Text("CHAN / FREQ", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RfColors.TextMuted, modifier = Modifier.weight(1.8f))
                    Text("RSRP", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RfColors.TextMuted, modifier = Modifier.weight(1f))
                    Text("RSRQ", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RfColors.TextMuted, modifier = Modifier.weight(0.8f))
                }
                HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)

                neighbors.take(15).forEachIndexed { index, cell ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cell.bandSummary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = techAccentColor(cell.tech),
                            modifier = Modifier.weight(1.1f)
                        )
                        if (!privacyMode) {
                            Text(
                                text = cell.pci?.toString() ?: "—",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.TextPrimary,
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                        val chFreq = buildString {
                            cell.channelNumber?.let { append(it) }
                            RfBandLookup.formatFrequencyMhz(cell.frequencyMhz)?.let {
                                if (isNotEmpty()) append(" • ")
                                append(it.replace(" MHz", "M"))
                            }
                        }.ifBlank { "—" }
                        Text(
                            text = chFreq,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1.8f)
                        )
                        val rsrpQ = RfBandLookup.rateRsrp(cell.rsrpDbm)
                        Text(
                            text = cell.primarySignalDbm?.let { "$it" } ?: "—",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = if (cell.primarySignalDbm != null) qualityColor(rsrpQ) else RfColors.TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = cell.rsrqDb?.let { "$it" } ?: "—",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextSecondary,
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    if (index < neighbors.take(15).lastIndex) {
                        HorizontalDivider(color = RfColors.Hairline.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalSimStrip(
    slots: List<SimSlotInfo>,
    activeSubId: Int,
    isAutoSimMode: Boolean,
    onSelectAutoSim: () -> Unit,
    onSelectSim: (Int) -> Unit
) {
    val activeSlot = slots.firstOrNull { it.subscriptionId == activeSubId }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = isAutoSimMode,
            onClick = onSelectAutoSim,
            label = {
                val suffix = if (isAutoSimMode && activeSlot != null) ": ${activeSlot.displayName}" else ""
                Text(
                    text = "Auto$suffix",
                    fontSize = 11.sp,
                    fontWeight = if (isAutoSimMode) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = FontFamily.Monospace
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                containerColor = RfColors.Surface,
                labelColor = RfColors.TextSecondary,
                selectedContainerColor = RfColors.SaEmerald.copy(alpha = 0.16f),
                selectedLabelColor = RfColors.SaBright
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = isAutoSimMode,
                borderColor = RfColors.Hairline,
                selectedBorderColor = RfColors.SaEmerald.copy(alpha = 0.6f)
            )
        )

        slots.forEach { slot ->
            val selected = !isAutoSimMode && slot.subscriptionId == activeSubId
            FilterChip(
                selected = selected,
                onClick = { onSelectSim(slot.subscriptionId) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_sim_card),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                },
                label = {
                    val dataTag = if (slot.isDefaultData) " • Data" else ""
                    Text(
                        text = "${slot.displayName}$dataTag",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = RfColors.Surface,
                    labelColor = RfColors.TextSecondary,
                    iconColor = RfColors.TextSecondary,
                    selectedContainerColor = RfColors.NsaCyan.copy(alpha = 0.16f),
                    selectedLabelColor = RfColors.NsaCyan,
                    selectedLeadingIconColor = RfColors.NsaCyan
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = RfColors.Hairline,
                    selectedBorderColor = RfColors.NsaCyan.copy(alpha = 0.6f)
                )
            )
        }
    }
}

@Composable
private fun PermissionRequiredBanner(onGrantClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, RfColors.LteAmber.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = RfColors.LteAmber,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Permissions Required",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = RfColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "Grant Precise Location and Phone State so Android exposes LTE/5G bands, channels, and SA/NSA mode.",
                    fontSize = 12.sp,
                    color = RfColors.TextSecondary,
                    lineHeight = 16.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onGrantClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RfColors.NsaCyan,
                        contentColor = Color(0xFF04141F)
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Grant Permissions", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LocationDisabledBanner(onOpenLocationSettings: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, RfColors.ErrorRed.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = RfColors.ErrorRed,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "System Location is Off",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = RfColors.TextPrimary
                )
                Text(
                    text = "Enable Location so Android reports cell bands.",
                    fontSize = 11.sp,
                    color = RfColors.TextSecondary
                )
            }
            Button(
                onClick = onOpenLocationSettings,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RfColors.ErrorRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

internal fun buildDisplayOrderedCells(snapshot: CellularSnapshot): List<CellSnapshot> {
    val cells = snapshot.activeServingCells
    if (cells.size <= 1) return cells
    val nrCells = cells.filter { it.tech == NetworkTech.NR }
    val nonNrCells = cells.filter { it.tech != NetworkTech.NR }
    return nrCells + nonNrCells
}

internal fun carrierRoleTag(
    cell: CellSnapshot,
    snapshot: CellularSnapshot,
    isNsa: Boolean
): String = when {
    cell.tech == NetworkTech.NR && isNsa -> "5G NR"
    cell.tech == NetworkTech.NR && cell == snapshot.primaryCell -> "5G SA"
    cell.tech == NetworkTech.NR -> "5G CA"
    cell == snapshot.primaryCell && isNsa -> "4G ANCHOR"
    cell == snapshot.primaryCell -> "4G LTE"
    else -> "4G CA"
}

@Composable
private fun SignalBarsIndicator(level: Int, color: Color) {
    val clamped = level.coerceIn(0, 4)
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        modifier = Modifier.padding(bottom = 3.dp)
    ) {
        val heights = listOf(5.dp, 9.dp, 13.dp, 17.dp)
        heights.forEachIndexed { idx, h ->
            val filled = clamped > idx
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(h)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (filled) color else RfColors.SurfaceElevated)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsBottomSheet(
    settings: AppSettings,
    carrierWidthsSummary: String?,
    onCopyModemReport: () -> Unit,
    onDismiss: () -> Unit,
    onToggleNotification: (Boolean) -> Unit,
    onChangeIconMode: (StatusBarIconMode) -> Unit,
    onChangeRefreshInterval: (Int) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onTogglePrivacyMode: (Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = "Settings",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = RfColors.TextPrimary
            )

            // Privacy Mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Privacy Mode (Forum Screenshots)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RfColors.TextPrimary
                    )
                    Text(
                        text = "Hides PCI, TAC, eNB/gNB, Cell ID/GCI/NCI, Timing Advance distance, and neighbor PCIs",
                        fontSize = 12.sp,
                        color = RfColors.TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = settings.privacyMode,
                    onCheckedChange = onTogglePrivacyMode,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF140B26),
                        checkedTrackColor = RfColors.LegacyPurple
                    )
                )
            }

            // Status bar notification
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Persistent Status Bar Notification",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RfColors.TextPrimary
                    )
                    Text(
                        text = "Keeps live band, SA/NSA mode, and dBm visible while using other apps",
                        fontSize = 12.sp,
                        color = RfColors.TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = settings.notificationEnabled,
                    onCheckedChange = onToggleNotification,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF031A12),
                        checkedTrackColor = RfColors.SaEmerald
                    )
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Status Bar Small Icon",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RfColors.TextPrimary
                )
                StatusBarIconMode.entries.chunked(2).forEach { rowModes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowModes.forEach { mode ->
                            val selected = settings.statusBarIconMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = { onChangeIconMode(mode) },
                                label = {
                                    Text(
                                        text = mode.label,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = RfColors.SurfaceElevated,
                                    labelColor = RfColors.TextSecondary,
                                    selectedContainerColor = RfColors.NsaCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = RfColors.NsaCyan
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Text(
                    text = settings.statusBarIconMode.description,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Modem Poll Interval",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RfColors.TextPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 2, 5, 10).forEach { sec ->
                        val selected = settings.refreshIntervalSeconds == sec
                        FilterChip(
                            selected = selected,
                            onClick = { onChangeRefreshInterval(sec) },
                            label = {
                                Text(
                                    text = "${sec}s",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = RfColors.SurfaceElevated,
                                labelColor = RfColors.TextSecondary,
                                selectedContainerColor = RfColors.SaEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = RfColors.SaBright
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Keep Screen On",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RfColors.TextPrimary
                    )
                    Text(
                        text = "Prevents screen timeout while BandWatch is in the foreground",
                        fontSize = 12.sp,
                        color = RfColors.TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = settings.keepScreenOn,
                    onCheckedChange = onToggleKeepScreenOn,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF04141F),
                        checkedTrackColor = RfColors.NsaCyan
                    )
                )
            }

            HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)

            // About & Build Info
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "About BandWatch",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = RfColors.TextPrimary
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = RfColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RfColors.Hairline)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AboutInfoRow("Version", BuildConfig.VERSION_NAME)
                        AboutInfoRow("Build Number", BuildConfig.VERSION_CODE.toString())
                        AboutInfoRow("Package", BuildConfig.APPLICATION_ID)
                        AboutInfoRow("Android OS", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Live cellular RF telemetry runs strictly on-device. Network access is only used on-demand when you open County Spectrum (FCC public APIs).",
                            fontSize = 11.sp,
                            color = RfColors.TextMuted,
                            lineHeight = 15.sp
                        )
                        if (carrierWidthsSummary != null) {
                            Text(
                                text = "Android reports $carrierWidthsSummary. This is often just the LTE anchor, not your full bandwidth.",
                                fontSize = 10.sp,
                                color = RfColors.TextMuted,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onCopyModemReport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Copy modem report", fontSize = 12.sp, color = RfColors.TextPrimary)
                }
                Text(
                    text = "For testers. Lists your phone, carrier, bands and signal. No location, tower or cell IDs.",
                    fontSize = 11.sp,
                    color = RfColors.TextMuted,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun RfLookupToolsRow(
    towerLogCount: Int,
    onLogTower: () -> Unit,
    onOpenDriveMode: () -> Unit,
    onOpenTowerLog: () -> Unit,
    onOpenSamsungNetworkInfo: (() -> Unit)?,
    activeTowerLabel: String?,
    onOpenCountySpectrum: () -> Unit,
    onOpenCellMapper: () -> Unit,
    onOpenCopyLocation: () -> Unit,
    onOpenTowerNote: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onOpenCountySpectrum,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, RfColors.NsaCyan.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = RfColors.Surface,
                    contentColor = RfColors.NsaCyan
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_bandwatch_mark),
                    contentDescription = null,
                    tint = RfColors.NsaCyan,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "County Spectrum",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onOpenCellMapper,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, RfColors.SaEmerald.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = RfColors.Surface,
                    contentColor = RfColors.SaBright
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Place,
                    contentDescription = null,
                    tint = RfColors.SaBright,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "CellMapper",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onOpenCopyLocation,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, RfColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = RfColors.Surface,
                    contentColor = RfColors.TextPrimary
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = RfColors.NsaCyan,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Copy GPS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val hasLabel = !activeTowerLabel.isNullOrBlank()
            OutlinedButton(
                onClick = onOpenTowerNote,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (hasLabel) RfColors.LteAmber.copy(alpha = 0.55f) else RfColors.Border
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = RfColors.Surface,
                    contentColor = if (hasLabel) RfColors.LteAmber else RfColors.TextPrimary
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = if (hasLabel) Icons.Rounded.Star else Icons.Rounded.Edit,
                    contentDescription = null,
                    tint = if (hasLabel) RfColors.LteAmber else RfColors.TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = activeTowerLabel ?: "Tower Note",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TextToolButton("Driving Mode", RfColors.TextPrimary, onOpenDriveMode, Modifier.weight(1f))
            TextToolButton("Tower Log ($towerLogCount)", RfColors.TextPrimary, onOpenTowerLog, Modifier.weight(1f))
        }

        if (onOpenSamsungNetworkInfo != null) {
            TextToolButton(
                "Samsung Band Combos (*#0011#)",
                RfColors.TextPrimary,
                onOpenSamsungNetworkInfo,
                Modifier.fillMaxWidth()
            )
        }

        Button(
            onClick = onLogTower,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = RfColors.LteAmber,
                contentColor = RfColors.Background
            ),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Log Tower", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TextToolButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = RfColors.Surface, contentColor = color),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FccSpectrumBottomSheet(
    state: FccSpectrumUiState,
    snapshot: CellularSnapshot,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSelectCounty: (UsCountyEntry) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onCopyText: (String, String, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "County Spectrum",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = RfColors.TextPrimary
                    )
                    val subtitle = buildString {
                        append(snapshot.operatorName)
                        snapshot.plmn?.let { append(" • $it") }
                    }
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh FCC county spectrum",
                        tint = RfColors.NsaCyan
                    )
                }
            }

            when (state) {
                FccSpectrumUiState.Idle, FccSpectrumUiState.Loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = RfColors.NsaCyan,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Resolving county FIPS & FCC ULS holdings...",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextSecondary
                        )
                    }
                }

                is FccSpectrumUiState.Error -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = RfColors.Background,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RfColors.ErrorRed.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = state.message,
                                fontSize = 12.sp,
                                color = RfColors.TextPrimary
                            )
                            OutlinedButton(
                                onClick = onRefresh,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, RfColors.NsaCyan.copy(alpha = 0.5f))
                            ) {
                                Text("Retry", fontSize = 12.sp, color = RfColors.NsaCyan)
                            }
                        }
                    }
                }

                is FccSpectrumUiState.Loaded -> {
                    val txDataset = state.txDataset
                    val isSelectedTexas = txDataset != null &&
                        (state.initialTxFips != null || (state.county == null && state.carriers.isEmpty()))
                    var browseTexasOverride by remember(state.queriedAtMs) { mutableStateOf(false) }

                    if (txDataset != null && (isSelectedTexas || browseTexasOverride)) {
                        if (!isSelectedTexas) {
                            Surface(
                                color = RfColors.Background,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, RfColors.Hairline),
                                modifier = Modifier.clickable { browseTexasOverride = false }
                            ) {
                                Text(
                                    text = "← Back to ${state.county?.displayTitle ?: "Current County"}",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = RfColors.NsaCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        TxCountySpectrumContent(
                            dataset = txDataset,
                            initialTxFips = state.initialTxFips,
                            gpsCounty = state.gpsCounty,
                            usCountyIndex = state.usCountyIndex,
                            onSelectUsCounty = { entry ->
                                browseTexasOverride = false
                                onSelectCounty(entry)
                            },
                            onCopyText = onCopyText
                        )
                    } else {
                        // Nationwide U.S. County Search Bar (works across all 3,247 U.S. counties)
                        UsCountySearchBar(
                            usCountyIndex = state.usCountyIndex,
                            txDataset = txDataset,
                            bandGroup = TxBandGroup.ALL,
                            leaseAttribution = TxLeaseAttribution.OPERATOR,
                            trailingActionLabel = if (txDataset != null) "TX Map" else null,
                            trailingActionActive = false,
                            onTrailingActionClick = if (txDataset != null) {
                                { browseTexasOverride = true }
                            } else {
                                null
                            },
                            onSelectCounty = onSelectCounty
                        )

                        // Non-Texas U.S. county card
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = RfColors.Background,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, RfColors.Hairline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.county?.countyFips == state.gpsCounty?.countyFips) {
                                            "CURRENT COUNTY"
                                        } else {
                                            "SELECTED U.S. COUNTY"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = RfColors.TextMuted
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = state.county?.displayTitle ?: "County unavailable",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RfColors.TextPrimary
                                    )
                                    val metaLine = buildString {
                                        state.county?.countyFips?.let { append("FIPS $it") }
                                        state.datasetUpdatedDate?.let {
                                            if (isNotEmpty()) append(" • ")
                                            append("FCC ULS $it")
                                        } ?: state.county?.source?.let {
                                            if (isNotEmpty()) append(" • ")
                                            append(it)
                                        }
                                    }
                                    if (metaLine.isNotEmpty()) {
                                        Text(
                                            text = metaLine,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = RfColors.TextSecondary
                                        )
                                    }
                                }

                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    state.county?.let { county ->
                                        val copyPayload = buildString {
                                            append(county.displayTitle)
                                            county.countyFips?.let { append(" (FIPS $it)") }
                                        }
                                        Surface(
                                            color = RfColors.Surface,
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, RfColors.Hairline),
                                            modifier = Modifier.clickable {
                                                onCopyText(
                                                    "County",
                                                    copyPayload,
                                                    "Copied $copyPayload"
                                                )
                                            }
                                        ) {
                                            Text(
                                                text = "Copy",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = FontFamily.Monospace,
                                                color = RfColors.NsaCyan,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                    val gpsFips = state.gpsCounty?.countyFips
                                    if (gpsFips != null && gpsFips != state.county?.countyFips) {
                                        val gpsLabel = state.gpsCounty.countyName.removeSuffix(" County").ifBlank { "GPS" }
                                        Surface(
                                            color = RfColors.NsaCyan.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, RfColors.NsaCyan.copy(alpha = 0.45f)),
                                            modifier = Modifier.clickable {
                                                onSelectCounty(
                                                    UsCountyEntry(
                                                        fips = gpsFips,
                                                        name = state.gpsCounty.countyName,
                                                        stateCode = state.gpsCounty.stateCode
                                                    )
                                                )
                                            }
                                        ) {
                                            Text(
                                                text = "GPS: $gpsLabel",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = FontFamily.Monospace,
                                                color = RfColors.NsaCyan,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (state.carriers.isNotEmpty()) {
                            var selectedCarrierKey by remember(state.queriedAtMs) {
                                mutableStateOf(
                                    state.carriers.firstOrNull { it.carrierKey == state.activeCarrierKey }?.carrierKey
                                        ?: state.carriers.first().carrierKey
                                )
                            }
                            val selectedCarrier: CountyCarrierHoldings =
                                state.carriers.firstOrNull { it.carrierKey == selectedCarrierKey }
                                    ?: state.carriers.first()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                state.carriers.forEach { carrier ->
                                    val isSelected = carrier.carrierKey == selectedCarrier.carrierKey
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { selectedCarrierKey = carrier.carrierKey },
                                        label = {
                                            Text(
                                                text = carrier.carrierDisplayName,
                                                fontSize = 11.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = RfColors.Background,
                                            labelColor = RfColors.TextSecondary,
                                            selectedContainerColor = RfColors.NsaCyan.copy(alpha = 0.16f),
                                            selectedLabelColor = RfColors.NsaCyan
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                            borderColor = RfColors.Hairline,
                                            selectedBorderColor = RfColors.NsaCyan.copy(alpha = 0.6f)
                                        )
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "${selectedCarrier.carrierDisplayName.uppercase(Locale.US)} LICENSED SPECTRUM",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = RfColors.TextSecondary
                                )
                                val totalSummary = buildString {
                                    if (selectedCarrier.sub6Mhz > 0.0) {
                                        append("Sub-6: ${formatWholeOrOneDecimal(selectedCarrier.sub6Mhz)} MHz")
                                    }
                                    if (selectedCarrier.mmWaveMhz > 0.0) {
                                        if (isNotEmpty()) append(" • ")
                                        append("mmW: ${formatWholeOrOneDecimal(selectedCarrier.mmWaveMhz)} MHz")
                                    }
                                }
                                if (totalSummary.isNotEmpty()) {
                                    Text(
                                        text = totalSummary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = RfColors.NsaCyan
                                    )
                                }
                                Text(
                                    text = "Rows show downlink / TDD MHz. Tap any band for DL + UL details.",
                                    fontSize = 10.sp,
                                    color = RfColors.TextMuted
                                )
                            }

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = RfColors.Background,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, RfColors.Hairline)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                    selectedCarrier.bands.forEachIndexed { idx, holding ->
                                        CountyBandHoldingRow(holding = holding)
                                        if (idx < selectedCarrier.bands.lastIndex) {
                                            HorizontalDivider(
                                                color = RfColors.Hairline.copy(alpha = 0.65f),
                                                thickness = 0.75.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        state.statusNote?.let { note ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = RfColors.Background,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, RfColors.Hairline)
                            ) {
                                Text(
                                    text = note,
                                    fontSize = 11.sp,
                                    color = RfColors.TextSecondary,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    // 3. External County Depth Chart Links
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "EXTERNAL COUNTY DEPTH CHARTS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpectrumLinkChip(
                                title = "FCC ULS",
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenExternalUrl(FccSpectrumRepository.FCC_ULS_SEARCH_URL) }
                            )
                            SpectrumLinkChip(
                                title = "Spectrum-Tracker",
                                modifier = Modifier.weight(1.3f),
                                onClick = { onOpenExternalUrl(FccSpectrumRepository.SPECTRUM_TRACKER_URL) }
                            )
                            SpectrumLinkChip(
                                title = "Forward Path",
                                modifier = Modifier.weight(1.1f),
                                onClick = { onOpenExternalUrl(FccSpectrumRepository.FORWARD_PATH_URL) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CountyBandHoldingRow(holding: CountyBandHolding) {
    var expanded by remember(holding.bandKey, holding.mhzLabel) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = holding.bandLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextPrimary
                )
                val meta = buildString {
                    if (holding.duplex.isNotBlank()) append(holding.duplex)
                    if (holding.markets.isNotEmpty()) {
                        if (isNotEmpty()) append(" • ")
                        append(holding.markets.joinToString(", "))
                    }
                    if (holding.callsigns.isNotEmpty()) {
                        if (isNotEmpty()) append(" • ")
                        append(holding.callsigns.take(2).joinToString(", "))
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = holding.downlinkMhzLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.SaBright
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Hide duplex details" else "Show duplex details",
                    tint = RfColors.TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                color = RfColors.Surface,
                shape = RoundedCornerShape(7.dp),
                border = BorderStroke(1.dp, RfColors.Hairline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    holding.duplexDetailLabel?.let { detail ->
                        Text(
                            text = detail,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = RfColors.NsaCyan
                        )
                    }
                    if (holding.markets.isNotEmpty()) {
                        Text(
                            text = "Markets: ${holding.markets.joinToString(", ")}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextSecondary
                        )
                    }
                    if (holding.callsigns.isNotEmpty()) {
                        Text(
                            text = "Callsigns: ${holding.callsigns.joinToString(", ")}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}

private fun formatWholeOrOneDecimal(v: Double): String {
    return if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
}

@Composable
private fun SpectrumLinkChip(
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = RfColors.Background,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.NsaCyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = RfColors.TextSecondary
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextPrimary
        )
    }
}

internal fun modeAccentColor(mode: ConnectionMode): Color = when (mode) {
    ConnectionMode.NR_SA, ConnectionMode.NR_SA_PLUS -> RfColors.SaEmerald
    ConnectionMode.NR_NSA, ConnectionMode.NR_NSA_PLUS -> RfColors.NsaCyan
    ConnectionMode.LTE, ConnectionMode.LTE_ADV -> RfColors.LteAmber
    ConnectionMode.UMTS_3G, ConnectionMode.GSM_2G -> RfColors.LegacyPurple
    ConnectionMode.NO_SERVICE -> RfColors.ErrorRed
    ConnectionMode.UNKNOWN -> RfColors.TextSecondary
}

private fun techAccentColor(tech: NetworkTech): Color = when (tech) {
    NetworkTech.NR -> RfColors.SaBright
    NetworkTech.LTE -> RfColors.LteAmber
    NetworkTech.WCDMA, NetworkTech.GSM -> RfColors.LegacyPurple
    NetworkTech.UNKNOWN -> RfColors.TextSecondary
}

internal fun qualityColor(quality: SignalQuality): Color = when (quality) {
    SignalQuality.EXCELLENT -> RfColors.Excellent
    SignalQuality.GOOD -> RfColors.Good
    SignalQuality.FAIR -> RfColors.Fair
    SignalQuality.POOR -> RfColors.Poor
    SignalQuality.UNKNOWN -> RfColors.TextMuted
}
