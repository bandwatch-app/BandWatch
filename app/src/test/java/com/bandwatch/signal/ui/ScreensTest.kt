package com.bandwatch.signal.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.dp
import com.bandwatch.signal.data.CountyAreaInfo
import com.bandwatch.signal.data.FccSpectrumRepository
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.StateSpectrum
import com.bandwatch.signal.data.TowerNote
import com.bandwatch.signal.data.TowerNoteStore
import com.bandwatch.signal.data.TowerSighting
import com.bandwatch.signal.data.TrafficProgress
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.BearerQos
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.ModemQosContext
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.RadioChannel
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.model.SimSlotInfo
import com.bandwatch.signal.model.WifiSnapshot
import com.bandwatch.signal.model.withConnectionWidth
import com.bandwatch.signal.model.withRadioDetails
import com.bandwatch.signal.rf.DataSession
import com.bandwatch.signal.root.RootRadioStatus
import com.bandwatch.signal.shizuku.SamsungMenu
import com.bandwatch.signal.shizuku.ShizukuStatus
import com.bandwatch.signal.ui.theme.BandWatchTheme
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.util.TowerLookupHelper
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the main screens and saves them to app/build/screens, so layout changes can be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScreensTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val lte = CellSnapshot(
        tech = NetworkTech.LTE,
        role = CellConnectionRole.PRIMARY_SERVING,
        isRegistered = true,
        band = BandInfo(2, "B2", "1900 PCS", DuplexMode.FDD, 1980.0),
        channelNumber = 1100,
        frequencyMhz = 1980.0,
        pci = 185,
        cellId = 25_600_008,
        enbId = 100_000,
        sectorId = 8,
        tac = 4000,
        rsrpDbm = -101
    )
    private val nr = CellSnapshot(
        tech = NetworkTech.NR,
        role = CellConnectionRole.SECONDARY_SERVING,
        isRegistered = false,
        band = BandInfo(77, "n77", "3.7 GHz C-Band", DuplexMode.TDD, 3840.0),
        channelNumber = 656_000,
        frequencyMhz = 3840.0,
        pci = 412,
        rsrpDbm = -109
    )
    private val sampleWifi = WifiSnapshot(
        ssid = "HomeWiFi",
        bssid = "aa:bb:cc:dd:ee:ff",
        rssiDbm = -51,
        frequencyMhz = 5260,
        channel = 52,
        channelWidthMhz = 80,
        channelWidthLabel = "80 MHz",
        standardLabel = "Wi-Fi 6",
        phyLabel = "ax",
        linkSpeedMbps = 864,
        txLinkSpeedMbps = 864,
        rxLinkSpeedMbps = 864,
        ipAddress = "192.168.1.42",
        gatewayAddress = "192.168.1.1",
        securityLabel = "WPA3"
    )
    private val hiddenNr = CellularSnapshot(
        operatorName = "Example Wireless",
        plmn = "001-01",
        mode = ConnectionMode.NR_NSA_PLUS,
        primaryCell = lte,
        modemHidNrCellInNsa = true,
        hasRequiredPermissions = true
    )
    private val visibleNr = hiddenNr.copy(secondaryCells = listOf(nr), modemHidNrCellInNsa = false)
    private val sighting = TowerSighting.from(visibleNr, 1_700_000_000_000L)
        .copy(latitude = 40.0, longitude = -100.0, note = "New radio on top")

    private fun show(name: String, content: @Composable () -> Unit) {
        compose.setContent { BandWatchTheme(content) }
        save(name)
    }

    private fun save(name: String) {
        compose.waitForIdle()
        val dir = File("build/screens").apply { mkdirs() }
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Composable
    private fun Dashboard(
        snapshot: CellularSnapshot,
        settings: AppSettings = AppSettings(),
        towerNotes: Map<String, TowerNote> = emptyMap(),
        traffic: TrafficProgress? = null,
        onToggleTraffic: () -> Unit = {},
        onTogglePrivacyMode: (Boolean) -> Unit = {},
        onShowRecentCarriers: (Boolean) -> Unit = {},
        simRadioDetails: Map<Int, RadioDetails> = emptyMap(),
        rootStatus: RootRadioStatus = RootRadioStatus.OFF,
        shizukuStatus: ShizukuStatus? = ShizukuStatus.CONNECTED.takeIf { simRadioDetails.isNotEmpty() },
        onSamsung: (SamsungMenu) -> Unit = {}
    ) {
        DashboardScreen(
            snapshot = snapshot,
            marketVendor = "Nokia → Ericsson",
            settings = settings,
            fccSpectrumState = FccSpectrumUiState.Idle,
            towerNotes = towerNotes,
            towerLogCount = 3,
            traffic = traffic,
            onToggleTraffic = onToggleTraffic,
            onLogTower = {},
            onOpenDriveMode = {},
            onOpenTowerLog = {},
            onOpenMiniWindow = {},
            onOpenSamsungMenu = onSamsung,
            onRequestPermissions = {},
            onOpenLocationSettings = {},
            onRefreshNow = {},
            onSelectSim = {},
            onSelectAutoSim = {},
            onToggleNotification = {},
            onChangeIconMode = {},
            onChangeRefreshInterval = {},
            onToggleKeepScreenOn = {},
            onTogglePrivacyMode = onTogglePrivacyMode,
            onToggleTowerIdsInPrivacyMode = {},
            shizukuStatus = shizukuStatus,
            simRadioDetails = simRadioDetails,
            rootRadioStatus = rootStatus,
            onShowRecentCarriers = onShowRecentCarriers,
            onToggleShizuku = {},
            onAllowShizuku = {},
            onSaveTowerNote = { _, _, _ -> },
            onDeleteTowerNote = {},
            onLoadFccSpectrum = {},
            onSelectSpectrumCounty = {},
            onOpenCellMapper = {},
            onOpenExternalUrl = {},
            onCopyText = { _, _, _ -> }
        )
    }

    @Test
    fun rootQosShowsOnlyReportedAmbrAndNeverAsksForAPort() {
        show("root_qos_entry") {
            Dashboard(
                snapshot = cricket.copy(
                    simSlots = listOf(
                        SimSlotInfo(42, 0, "One", "Carrier one", isDefaultData = false),
                        SimSlotInfo(7, 1, "Two", "Carrier two", isDefaultData = true)
                    )
                ),
                rootStatus = RootRadioStatus.CONNECTED,
                settings = AppSettings(rootReadingsEnabled = true),
                simRadioDetails = mapOf(
                    42 to RadioDetails(modemQos = listOf(ModemQosContext(1, false, 8, 100_000, null))),
                    7 to RadioDetails(modemQos = listOf(ModemQosContext(1, true, 9, null, null)))
                )
            )
        }
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("SIM QoS").performClick()
        compose.onNodeWithText("APN AMBR · DL 100000 kbps").assertIsDisplayed()
        compose.onNodeWithText("Context 1 · 5QI 9").assertIsDisplayed()
        compose.onNodeWithText("Session AMBR", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Modem AT port").assertDoesNotExist()
    }

    @Test
    fun toolsHidesQosWithoutShizukuOrRoot() {
        show("tools_without_qos") { Dashboard(snapshot = cricket) }
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Driving Mode").assertIsDisplayed()
        compose.onNodeWithText("SIM QoS").assertDoesNotExist()
    }

    @Test
    fun toolsHidesWhatShizukuCannotGiveRightNow() {
        var status by mutableStateOf(ShizukuStatus.NOT_RUNNING)
        show("tools_shizuku_not_running") {
            Dashboard(
                snapshot = cricket,
                settings = AppSettings(shizukuEnabled = true),
                // Connected, but this phone reports no QCI, like the Samsungs tested so far.
                simRadioDetails = if (status == ShizukuStatus.CONNECTED) {
                    mapOf(7 to RadioDetails(channels = listOf(RadioChannel(NetworkTech.LTE, true, 2, 20_000, 1100))))
                } else {
                    emptyMap()
                },
                shizukuStatus = status
            )
        }
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Driving Mode").assertIsDisplayed()
        compose.onNodeWithText("SIM QoS").assertDoesNotExist()
        compose.onNodeWithText("Band Select *#2263#").assertDoesNotExist()
        compose.onNodeWithText("Shizuku", substring = true).assertDoesNotExist()
        status = ShizukuStatus.CONNECTED
        compose.onNodeWithText("Band Select *#2263#").assertIsDisplayed()
        compose.onNodeWithText("SIM QoS").assertDoesNotExist()
    }

    @Test
    fun labsSaysWhatNeedsShizukuOrRoot() {
        val bandsOnly = listOf(RadioDetails(channels = listOf(RadioChannel(NetworkTech.LTE, true, 2, 20_000, 1100))))
        val samsung = labsFeatures(bandsOnly, ShizukuStatus.CONNECTED, RootRadioStatus.OFF, hasSamsungMenus = true)
        assertEquals(
            listOf("Always on", "Working now", "Not reported by this phone so far", "Not connected", "Ready"),
            samsung.map { it.status }
        )
        val rooted = labsFeatures(
            listOf(RadioDetails(modemQos = listOf(ModemQosContext(1, false, 8, 100_000, null)))),
            null, RootRadioStatus.CONNECTED, hasSamsungMenus = false
        )
        assertEquals(listOf(true, false, true, true), rooted.map { it.works })
        show("labs") {
            Surface(color = RfColors.Surface, contentColor = RfColors.TextPrimary) {
                LabsContent(
                    AppSettings(shizukuEnabled = true), samsung, ShizukuStatus.CONNECTED, {}, {}, {},
                    RootRadioStatus.OFF, {}
                )
            }
        }
        compose.onNodeWithText("QCI / 5QI for each SIM").assertIsDisplayed()
        compose.onNodeWithText("Read more using root").assertIsDisplayed()
    }

    @Test
    fun settingsOpensLabs() {
        show("settings_labs") { Dashboard(snapshot = cricket) }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Read more", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Labs (experimental)").performClick()
        compose.onNodeWithText("Read more using root").assertExists()
    }

    @Test
    fun toolsShowsQosUnderTheCorrectSimSlot() {
        show("dashboard_qos_entry") {
            Dashboard(
                snapshot = cricket.copy(
                    simSlots = listOf(
                        SimSlotInfo(42, 0, "One", "Carrier one", isDefaultData = false),
                        SimSlotInfo(7, 1, "Two", "Carrier two", isDefaultData = true)
                    ),
                    activeSubId = 7
                ),
                settings = AppSettings(shizukuEnabled = true),
                simRadioDetails = mapOf(
                    7 to RadioDetails(bearers = listOf(BearerQos(false, 9, true))),
                    42 to RadioDetails(bearers = listOf(BearerQos(false, 8, false)))
                )
            )
        }
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("SIM QoS").performClick()
        compose.onNodeWithText("Mobile data · QCI 8").assertIsDisplayed()
        compose.onNodeWithText("Mobile data · 5QI 9").assertIsDisplayed()
        val secondSimTop = bounds("SIM 2 · Data").single().top
        assertTrue(bounds("Mobile data · QCI 8").single().bottom < secondSimTop)
        assertTrue(bounds("Mobile data · 5QI 9").single().top > secondSimTop)
    }

    private val cricket = hiddenNr.copy(
        operatorName = "AT&T",
        phoneCarrierName = "cricket",
        plmn = "310-410",
        carrierBandwidthsKhz = listOf(10_000, 20_000, 10_000, 10_000, 15_000)
    )

    private fun bounds(text: String) =
        compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }

    @Test
    fun dashboardKeepsNsaCompact() {
        show("dashboard_nsa") {
            Dashboard(
                snapshot = cricket.copy(
                    secondaryCells = listOf(nr),
                    modemHidNrCellInNsa = false,
                    simSlots = listOf(
                        SimSlotInfo(1, 0, "Visible", "Visible", isDefaultData = false),
                        SimSlotInfo(2, 1, "Cricket", "cricket", isDefaultData = true)
                    ),
                    activeSubId = 2
                ),
                settings = AppSettings(privacyMode = true)
            )
        }
        compose.onNodeWithText("eNB", substring = true).assertDoesNotExist()
        // The carrier shares the mode's line, and the details toggle shares each band's last line.
        assertEquals(bounds("5G NSA").single().center.y, bounds("cricket • AT&T 310-410").single().center.y, 6f)
        val toggles = bounds("RSRQ/SINR")
        // The widths are the 4G carriers', so they go on the 4G band and not on n77, which is listed first.
        val lines = bounds("DL 3840.0 MHz · NR-ARFCN 656000") + bounds("5xCA 10+20+10+10+15 MHz")
        assertEquals(2, toggles.size)
        assertEquals(2, lines.size)
        toggles.zip(lines).forEach { (toggle, line) -> assertEquals(line.center.y, toggle.center.y, 8f) }
        compose.onNodeWithText("Log Tower").assertIsDisplayed()
        compose.onNodeWithText("0 Neighbor Cells").assertDoesNotExist()
    }

    @Test
    fun dashboardShowsLiveWifiAndRespectsPrivacyMode() {
        val verizonB66 = lte.copy(
            band = BandInfo(66, "B66", "AWS-3", DuplexMode.FDD, 2127.5),
            channelNumber = 66611,
            frequencyMhz = 2127.5,
            bandwidthKhz = 15_000,
            pci = 101,
            enbId = 200_000,
            sectorId = 12,
            tac = 12345,
            rsrpDbm = -93
        )
        val homeSnap = CellularSnapshot(
            operatorName = "Verizon",
            phoneCarrierName = "Visible",
            plmn = "311-480",
            mode = ConnectionMode.NR_NSA,
            primaryCell = verizonB66,
            modemHidNrCellInNsa = true,
            hasRequiredPermissions = true,
            simSlots = listOf(
                SimSlotInfo(1, 0, "Visible", "Visible", isDefaultData = true),
                SimSlotInfo(2, 1, "Cricket", "Cricket", isDefaultData = false)
            ),
            activeSubId = 1,
            wifi = sampleWifi
        ).withRadioDetails(
            RadioDetails(listOf(RadioChannel(NetworkTech.LTE, true, 66, 15_000, 66611)))
        )
        val site = TowerNoteStore.resolveActiveSite(homeSnap)!!
        val homeNote = TowerNote(
            siteKey = site.siteKey,
            siteIdLabel = site.siteIdLabel,
            plmn = site.plmn,
            carrierName = site.carrierName,
            name = "Home Site",
            note = "C-Band + mmWave sector",
            updatedAtMs = 1L
        )
        var privacy by mutableStateOf(false)
        show("dashboard_wifi") {
            Dashboard(
                snapshot = homeSnap,
                settings = AppSettings(privacyMode = privacy),
                towerNotes = mapOf(homeNote.siteKey to homeNote)
            )
        }
        compose.onNodeWithText("Wi-Fi 6").assertIsDisplayed()
        compose.onNodeWithText("5 GHz · 80 MHz").assertIsDisplayed()
        compose.onNodeWithText("HomeWiFi · 864 Mbps (ax)").assertIsDisplayed()
        compose.onNodeWithText("-51").assertIsDisplayed()
        compose.onNodeWithText("Ch 52 · 5260 MHz · IP 192.168.1.42").assertIsDisplayed()

        // Expand Wi-Fi details drawer
        compose.onNodeWithText("Details").performClick()
        save("dashboard_wifi_expanded")
        compose.onNodeWithText("TX 864 Mbps · RX 864 Mbps · PHY 802.11ax").assertIsDisplayed()
        compose.onNodeWithText("BSSID aa:bb:cc:dd:ee:ff").assertIsDisplayed()

        // Privacy Mode hides SSID, IP, gateway, and BSSID while keeping band, speed, channel, and RSSI
        privacy = true
        save("dashboard_wifi_private")
        compose.onNodeWithText("HomeWiFi", substring = true).assertDoesNotExist()
        compose.onNodeWithText("192.168.1.42", substring = true).assertDoesNotExist()
        compose.onNodeWithText("aa:bb:cc:dd:ee:ff", substring = true).assertDoesNotExist()
        compose.onNodeWithText("864 Mbps (ax)").assertIsDisplayed()
        compose.onNodeWithText("Ch 52 · 5260 MHz · WPA3").assertIsDisplayed()
    }

    @Test
    fun dashboardCanKeepTowerIdsInPrivacyMode() {
        show("dashboard_tower_id") {
            Dashboard(cricket, settings = AppSettings(privacyMode = true, towerIdsInPrivacyMode = true))
        }
        assertEquals(1, bounds("eNB 100000/8").size)
        compose.onNodeWithText("TAC", substring = true).assertDoesNotExist()
    }

    @Test
    fun bandCombosDialsEverythingButTheLastKey() {
        val intent = TowerLookupHelper.samsungMenuDialerIntent(SamsungMenu.NETWORK_INFO)
        assertEquals(Intent.ACTION_DIAL, intent.action)
        assertEquals("*#0011", intent.data?.schemeSpecificPart)
    }

    @Test
    fun shizukuAddsBandSelectionInToolsSheet() {
        val opened = mutableListOf<SamsungMenu>()
        show("dash_shizuku_menus") { 
            Dashboard(
                cricket,
                settings = AppSettings(shizukuEnabled = true),
                shizukuStatus = ShizukuStatus.CONNECTED
            ) { opened += it }
        }
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Band Combos *#0011#").performClick()
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Band Select *#2263#").performClick()
        assertEquals(listOf(SamsungMenu.NETWORK_INFO, SamsungMenu.BAND_SELECTION), opened)
    }

    @Test
    fun toolsSheetPreviewRendersCleanly() {
        show("tools_sheet") {
            Surface(color = RfColors.Surface, contentColor = RfColors.TextPrimary) {
                Box(modifier = Modifier.padding(top = 16.dp)) {
                    ToolsSheetContent(
                        towerLogCount = 3,
                        onOpenDriveMode = {},
                        onOpenTowerLog = {},
                        onOpenMiniWindow = {},
                        onOpenSamsungMenu = {},
                        onOpenQos = {},
                        showBandSelection = true,
                        onDismiss = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Driving Mode").assertIsDisplayed()
        compose.onNodeWithText("Tower Log (3)").assertIsDisplayed()
        compose.onNodeWithText("Mini Window").assertIsDisplayed()
        compose.onNodeWithText("Band Combos *#0011#").assertIsDisplayed()
        compose.onNodeWithText("Band Select *#2263#").assertIsDisplayed()
    }

    private val pixelNsa = cricket.copy(primaryCell = lte.copy(sinrDb = 9)).withRadioDetails(
        RadioDetails(
            channels = listOf(
                RadioChannel(NetworkTech.LTE, true, 2, 20_000, 1100),
                RadioChannel(NetworkTech.NR, false, 77, 40_000, 632_064),
                RadioChannel(NetworkTech.NR, false, 77, 80_000, 662_666)
            ),
            bearers = listOf(BearerQos(false, 8, false), BearerQos(true, 5, false))
        )
    )

    @Test
    fun shizukuNamesEveryCarrier() {
        show("dash_shizuku") { Dashboard(pixelNsa) }
        listOf("1900 PCS • 20 MHz", "140 MHz total", "QCI 8 • IMS 5").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText("Band hidden by phone").assertDoesNotExist()
        compose.onNodeWithText("5xCA", substring = true).assertDoesNotExist()
    }

    @Test
    fun totalSaysWhenItLeavesOut5g() {
        val combo = cricket.withRadioDetails(
            RadioDetails(listOf(2, 66, 30).map { RadioChannel(NetworkTech.LTE, it == 2, it, 10_000, null) })
        )
        show("dash_shizuku_4g_total") { Dashboard(combo) }
        compose.onNodeWithText("30 MHz on 4G").assertIsDisplayed()
        compose.onNodeWithText("30 MHz total").assertDoesNotExist()
    }

    @Test
    fun droppedCarriersCanBeHidden() {
        val nsa = cricket.withRadioDetails(
            RadioDetails(
                listOf(
                    RadioChannel(NetworkTech.LTE, true, 2, 20_000, 1100),
                    RadioChannel(NetworkTech.NR, false, null, null, null)
                )
            )
        ).copy(recentChannels = listOf(66, 30, 14).map { RadioChannel(NetworkTech.LTE, false, it, 10_000, null) })
        var settings by mutableStateOf(AppSettings())
        show("dash_shizuku_recent") {
            Dashboard(nsa, settings = settings, onShowRecentCarriers = { settings = settings.copy(showRecentCarriers = it) })
        }
        compose.onNodeWithText("B30").assertIsDisplayed()
        // Those widths belong to 4G carriers that are listed one by one.
        compose.onNodeWithText("5xCA", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Recent on this cell (3)").performClick()
        compose.onNodeWithText("B30").assertDoesNotExist()
        compose.onNodeWithText("Show").assertIsDisplayed()
    }

    @Test
    fun comboWithoutWidthsStillNamesItsBands() {
        val combo = cricket.copy(
            mode = ConnectionMode.LTE_ADV,
            primaryCell = lte.copy(bandwidthKhz = 20_000),
            modemHidNrCellInNsa = false,
            hiddenNrSignal = null,
            carrierBandwidthsKhz = emptyList()
        ).withRadioDetails(
            RadioDetails(listOf(2, 66, 30, 14).map { RadioChannel(NetworkTech.LTE, it == 2, it, null, null) })
        )
        show("dash_shizuku_combo") { Dashboard(combo) }
        listOf("B66", "B30", "B14").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("total", substring = true).assertDoesNotExist()
        assertEquals(3, bounds("--").size)
    }

    @Test
    fun shizukuFillsTheMiniWindow() {
        show("dash_shizuku_pip") {
            Box(Modifier.size(200.dp, 160.dp)) { PipScreen(pixelNsa, showTowerIds = true) }
        }
        listOf("n77", "40+80 MHz", "20 MHz • SINR 9", "eNB 100000 • QCI 8").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun shizukuSettingSaysWhatToDo() {
        var allowed = 0
        show("dash_shizuku_setting") {
            Column {
                ShizukuSetting(true, ShizukuStatus.NEEDS_PERMISSION, {}, { allowed++ }, {})
                ShizukuSetting(true, ShizukuStatus.NOT_RUNNING, {}, {}, {})
                ShizukuSetting(true, ShizukuStatus.CONNECTED, {}, {}, {})
            }
        }
        compose.onNodeWithText("Allow BandWatch").performClick()
        assertEquals(1, allowed)
        compose.onNodeWithText("Set up Shizuku").assertIsDisplayed()
        compose.onNodeWithText("Connected").assertIsDisplayed()
    }

    @Test
    fun miniWindowShowsBothBands() {
        val anchor = lte.withConnectionWidth(listOf(15_000))
        show("dash_pip") {
            Box(Modifier.size(200.dp, 160.dp)) {
                PipScreen(
                    cricket.copy(
                        primaryCell = anchor.copy(sinrDb = 9),
                        secondaryCells = listOf(nr.copy(sinrDb = 12)),
                        modemHidNrCellInNsa = false,
                        carrierBandwidthsKhz = listOf(15_000)
                    ),
                    showTowerIds = true
                )
            }
        }
        listOf("n77", "-109", "3.84 GHz • SINR 12", "B2", "-101", "15 MHz wide • SINR 9", "eNB 100000").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun miniWindowFitsAHidden5gBand() {
        show("dash_pip_hidden") {
            Box(Modifier.size(200.dp, 160.dp)) { PipScreen(cricket, showTowerIds = false) }
        }
        compose.onNodeWithText("Band hidden by phone").assertIsDisplayed()
        compose.onNodeWithText("5xCA 10+20+10+10+15 MHz").assertIsDisplayed()
        compose.onNodeWithText("eNB", substring = true).assertDoesNotExist()
    }

    @Test
    fun anchorWidthComesFromTheConnection() {
        assertEquals(15_000, lte.withConnectionWidth(listOf(15_000)).bandwidthKhz)
        assertEquals(20_000, lte.copy(bandwidthKhz = 20_000).withConnectionWidth(listOf(15_000)).bandwidthKhz)
        assertEquals(null, lte.withConnectionWidth(listOf(15_000, 20_000)).bandwidthKhz)
        assertEquals(null, lte.withConnectionWidth(listOf(100_000)).bandwidthKhz)
        assertEquals(null, nr.withConnectionWidth(listOf(15_000)).bandwidthKhz)
        show("dash_anchor_width") {
            Dashboard(
                cricket.copy(
                    primaryCell = lte.withConnectionWidth(listOf(15_000)),
                    secondaryCells = listOf(nr),
                    modemHidNrCellInNsa = false,
                    carrierBandwidthsKhz = listOf(15_000)
                )
            )
        }
        compose.onNodeWithText("1900 PCS • 15 MHz").assertIsDisplayed()
    }

    @Test
    fun eyeButtonTogglesPrivacyMode() {
        val settings = mutableStateOf(AppSettings())
        show("dashboard_eye") {
            Dashboard(
                cricket,
                settings = settings.value,
                onTogglePrivacyMode = { settings.value = settings.value.copy(privacyMode = it) }
            )
        }
        compose.onNodeWithText("eNB", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Turn on Privacy Mode").performClick()
        compose.onNodeWithText("eNB", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Turn off Privacy Mode").performClick()
        compose.onNodeWithText("eNB", substring = true).assertIsDisplayed()
    }

    @Test
    fun dashboardShowsAMissingDataSessionAndTraffic() {
        var stops = 0
        show("dashboard_no_data") {
            Dashboard(
                snapshot = cricket.copy(dataSession = DataSession.INACTIVE),
                traffic = TrafficProgress(48, 1210),
                onToggleTraffic = { stops++ }
            )
        }
        compose.onNodeWithText("Signal, but no data session").assertIsDisplayed()
        compose.onNodeWithText("Stop · 48 MB · 1210 Mbps").performClick()
        assertEquals(1, stops)
    }

    @Test
    fun dashboardShowsCarrierBesideMode() {
        var samsungTaps = 0
        show("dashboard") { Dashboard(cricket.copy(isWifiCalling = true)) { samsungTaps++ } }
        compose.onNodeWithText("cricket • AT&T 310-410").assertIsDisplayed()
        compose.onNodeWithText("5xCA 10+20+10+10+15 MHz").assertIsDisplayed()
        compose.onNodeWithText("Wi-Fi Calling (IWLAN)").assertIsDisplayed()
        compose.onNodeWithText("Market vendor: Nokia → Ericsson").assertIsDisplayed()
        compose.onNodeWithText("Log Tower").assertIsDisplayed()
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Band Select *#2263#").assertDoesNotExist()
        compose.onNodeWithText("Band Combos *#0011#").performClick()
        assertEquals(1, samsungTaps)
    }

    private fun showDriveMode(name: String, snapshot: CellularSnapshot, onLog: () -> Unit = {}) = show(name) {
        DriveModeScreen(
            snapshot = snapshot,
            privacyMode = false,
            showTowerIds = true,
            hasGps = true,
            logCount = 3,
            onLog = {
                onLog()
                sighting
            },
            onExit = {}
        )
    }

    @Test
    fun drivingModeLogsWithOneTap() {
        var taps = 0
        showDriveMode("drive_portrait", visibleNr) { taps++ }
        compose.onNodeWithText("-109").assertIsDisplayed()
        compose.onNodeWithText("LOG TOWER").performClick()
        assertEquals(1, taps)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun drivingModeFitsLandscape() {
        showDriveMode("drive_landscape", hiddenNr)
        compose.onNodeWithText("-101").assertIsDisplayed()
        compose.onNodeWithText("LOG TOWER").assertIsDisplayed()
    }

    @Test
    fun towerLogListsSightings() {
        val copied = mutableListOf<String>()
        show("tower_log") { TowerLog(privacyMode = false, copied) }
        compose.onNodeWithText("New radio on top").assertIsDisplayed()
        compose.onNodeWithText("Save CSV").assertIsDisplayed()
        compose.onNodeWithText("Market vendor: Samsung").assertIsDisplayed()
        compose.onNodeWithText("LTE -101 dBm").assertIsDisplayed()
        compose.onNodeWithText("NR -109 dBm").assertIsDisplayed()
        compose.onNodeWithText("Copy coordinates").performClick()
        compose.onNodeWithText("Copy Maps link").performClick()
        compose.onNodeWithText("Open in Google Maps").assertIsDisplayed()
        assertEquals(
            listOf("40.000000, -100.000000", "https://maps.google.com/?q=40.000000,-100.000000"),
            copied
        )
    }

    @Test
    fun towerLogHidesLocationInPrivacyMode() {
        show("tower_log_private") { TowerLog(privacyMode = true, mutableListOf()) }
        compose.onNodeWithText("GPS saved, hidden by Privacy Mode").assertIsDisplayed()
        compose.onNodeWithText("40.000000, -100.000000").assertDoesNotExist()
        compose.onNodeWithText("Copy coordinates").assertIsDisplayed()
    }

    private fun assetStream(path: String) =
        listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path")).first { it.exists() }.inputStream()

    private val countyIndex = assetStream("us_county_index.tsv.gz").use { FccSpectrumRepository.parseUsCountyIndexStream(it) }

    private fun loaded(fips: String, county: CountyAreaInfo) = FccSpectrumUiState.Loaded(
        county = county,
        gpsCounty = county,
        spectrum = assetStream("spectrum/$fips.json.gz").use {
            StateSpectrum.parse(fips, FccSpectrumRepository.readStreamAutoDecompress(it))
        },
        usCountyIndex = countyIndex
    )

    private val texas by lazy { loaded("48", CountyAreaInfo("Travis", "TX", "Texas", "48453", "Test")) }
    private val illinois by lazy { loaded("17", CountyAreaInfo("Cook County", "IL", "Illinois", "17031", "Test")) }

    @Test
    fun countySpectrumShowsOnlyTheCurrentCarrier() {
        show("county_spectrum") { Spectrum(texas, "AT&T", "310-410") }
        compose.onNodeWithText("AT&T Spectrum").assertIsDisplayed()
        compose.onNodeWithText("Travis County, TX").assertIsDisplayed()
        compose.onNodeWithText("B14").assertIsDisplayed()
        compose.onNodeWithText("Compare").assertIsDisplayed()
        compose.onNodeWithText("Map").assertIsDisplayed()
        compose.onNodeWithText("Verizon").assertDoesNotExist()
    }

    @Test
    fun countySpectrumComparesCarriersOnRequest() {
        show("county_compare") { Spectrum(texas, "AT&T", "310-410") }
        compose.onNodeWithText("Compare").performClick()
        compose.onNodeWithText("T-Mobile").assertIsDisplayed()
        compose.onNodeWithText("B13").assertDoesNotExist()
        compose.onNodeWithText("Verizon").performClick()
        compose.onNodeWithText("B13").assertExists()
        save("county_compare")
        compose.onNodeWithText("Compare").performClick()
        compose.onNodeWithText("Verizon").assertDoesNotExist()
    }

    /** Opens the map, waits for the outlines, and returns the counties that taps open. */
    private fun openMap(name: String, state: FccSpectrumUiState.Loaded, operator: String, plmn: String): List<String> {
        val opened = mutableListOf<String>()
        show(name) { Spectrum(state, operator, plmn) { opened += it.fips } }
        compose.onNodeWithText("Map").performClick()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithContentDescription("County map", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        save(name)
        return opened
    }

    private val map get() = compose.onNodeWithContentDescription("County map", substring = true)

    @Test
    fun countyMapOpensTheTappedCounty() {
        val opened = openMap("county_map_tx", texas, "AT&T", "310-410")
        map.performTouchInput { click(center) }
        compose.waitUntil { opened.isNotEmpty() }
        assertEquals("48", opened.single().take(2))
        compose.onNodeWithText("Reset").assertDoesNotExist()
        map.performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(150f, 0f), center + Offset(20f, 0f), center + Offset(150f, 0f))
        }
        compose.onNodeWithText("Reset").assertIsDisplayed()
        save("county_map_zoomed")
    }

    @Test
    fun countyMapWorksOutsideTexas() {
        openMap("county_map_il", illinois, "Verizon", "311-480")
        compose.onNodeWithText("Who has the most").performClick()
        save("county_map_il_most")
        compose.onNodeWithText("Cook County, IL:", substring = true).assertIsDisplayed()
    }

    @Test
    fun countySpectrumExplainsForeignNetworks() {
        show("county_spectrum_foreign") { Spectrum(FccSpectrumUiState.Idle, "Rogers", "302-720") }
        compose.onNodeWithText("US-only feature").assertIsDisplayed()
    }

    @Composable
    private fun Spectrum(
        state: FccSpectrumUiState,
        operator: String,
        plmn: String,
        onSelectCounty: (UsCountyEntry) -> Unit = {}
    ) {
        Surface(color = RfColors.Background, contentColor = RfColors.TextPrimary) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                CountySpectrumContent(
                    state = state,
                    snapshot = CellularSnapshot(operatorName = operator, plmn = plmn),
                    onRefresh = {},
                    onSelectCounty = onSelectCounty
                )
            }
        }
    }

    @Composable
    private fun TowerLog(privacyMode: Boolean, copied: MutableList<String>) {
        TowerLogScreen(
            sightings = listOf(sighting),
            marketVendors = mapOf(sighting.id to "Samsung"),
            privacyMode = privacyMode,
            showTowerIds = !privacyMode,
            onSaveCsv = {},
            onShareCsv = {},
            onSetNote = { _, _ -> },
            onDelete = {},
            onClear = {},
            onCopyText = { _, value, _ -> copied += value },
            onOpenMap = {},
            onExit = {}
        )
    }
}
