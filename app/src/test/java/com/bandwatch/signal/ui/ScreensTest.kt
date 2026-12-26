package com.bandwatch.signal.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.bandwatch.signal.data.CountyAreaInfo
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.TowerSighting
import com.bandwatch.signal.data.TxSpectrumRepository
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.ui.theme.BandWatchTheme
import com.bandwatch.signal.ui.theme.RfColors
import java.io.File
import org.junit.Assert.assertEquals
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
        compose.waitForIdle()
        val dir = File("build/screens").apply { mkdirs() }
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun dashboardShowsCarrierBesideMode() {
        var samsungTaps = 0
        show("dashboard") {
            DashboardScreen(
                snapshot = hiddenNr.copy(
                    isWifiCalling = true,
                    operatorName = "AT&T",
                    phoneCarrierName = "cricket",
                    plmn = "310-410",
                    carrierBandwidthsKhz = listOf(10_000, 20_000, 10_000, 10_000, 15_000)
                ),
                settings = AppSettings(),
                fccSpectrumState = FccSpectrumUiState.Idle,
                towerNotes = emptyMap(),
                towerLogCount = 3,
                onLogTower = {},
                onOpenDriveMode = {},
                onOpenTowerLog = {},
                onOpenSamsungNetworkInfo = { samsungTaps++ },
                onRequestPermissions = {},
                onOpenLocationSettings = {},
                onRefreshNow = {},
                onSelectSim = {},
                onSelectAutoSim = {},
                onToggleNotification = {},
                onChangeIconMode = {},
                onChangeRefreshInterval = {},
                onToggleKeepScreenOn = {},
                onTogglePrivacyMode = {},
                onSaveTowerNote = { _, _, _ -> },
                onDeleteTowerNote = {},
                onLoadFccSpectrum = {},
                onSelectSpectrumCounty = {},
                onOpenCellMapper = {},
                onOpenExternalUrl = {},
                onCopyText = { _, _, _ -> }
            )
        }
        compose.onNodeWithText("cricket • AT&T 310-410").assertIsDisplayed()
        compose.onNodeWithText("5xCA 10+20+10+10+15 MHz").assertIsDisplayed()
        compose.onNodeWithText("Wi-Fi Calling (IWLAN)").assertIsDisplayed()
        compose.onNodeWithText("Log Tower").assertIsDisplayed()
        compose.onNodeWithText("Samsung Band Combos (*#0011#)").performClick()
        assertEquals(1, samsungTaps)
    }

    private fun showDriveMode(name: String, snapshot: CellularSnapshot, onLog: () -> Unit = {}) = show(name) {
        DriveModeScreen(
            snapshot = snapshot,
            privacyMode = false,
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

    @Test
    fun countySpectrumShowsOnlyTheCurrentCarrier() {
        val file = listOf(File("src/main/assets/spectrum_tx.json.gz"), File("app/src/main/assets/spectrum_tx.json.gz"))
            .first { it.exists() }
        val dataset = file.inputStream().use { TxSpectrumRepository.parseGzipStream(it) }!!
        val county = CountyAreaInfo("Travis", "TX", "Texas", "48453", "Test")
        val state = FccSpectrumUiState.Loaded(
            county = county,
            coordinates = null,
            activeCarrierKey = "att",
            activeOperatorName = "AT&T",
            plmn = "310-410",
            carriers = emptyList(),
            datasetUpdatedDate = dataset.ulsDate,
            datasetSource = null,
            txDataset = dataset,
            initialTxFips = "48453",
            gpsCounty = county
        )
        show("county_spectrum") { Spectrum(state, "AT&T", "310-410") }
        compose.onNodeWithText("AT&T Spectrum").assertIsDisplayed()
        compose.onNodeWithText("Travis County, TX").assertIsDisplayed()
        compose.onNodeWithText("B14").assertIsDisplayed()
        compose.onNodeWithText("Verizon").assertDoesNotExist()
    }

    @Test
    fun countySpectrumExplainsForeignNetworks() {
        show("county_spectrum_foreign") { Spectrum(FccSpectrumUiState.Idle, "Rogers", "302-720") }
        compose.onNodeWithText("US-only feature").assertIsDisplayed()
    }

    @Composable
    private fun Spectrum(state: FccSpectrumUiState, operator: String, plmn: String) {
        Surface(color = RfColors.Background, contentColor = RfColors.TextPrimary) {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                CountySpectrumContent(
                    state = state,
                    snapshot = CellularSnapshot(operatorName = operator, plmn = plmn),
                    onRefresh = {},
                    onSelectCounty = {}
                )
            }
        }
    }

    @Composable
    private fun TowerLog(privacyMode: Boolean, copied: MutableList<String>) {
        TowerLogScreen(
            sightings = listOf(sighting),
            privacyMode = privacyMode,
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
