package com.bandwatch.signal

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.bandwatch.signal.service.SignalMonitorService
import com.bandwatch.signal.shizuku.SamsungMenuLauncher
import com.bandwatch.signal.shizuku.ShizukuRadioReader
import com.bandwatch.signal.ui.DashboardScreen
import com.bandwatch.signal.ui.DriveModeScreen
import com.bandwatch.signal.ui.MainViewModel
import com.bandwatch.signal.ui.PipScreen
import com.bandwatch.signal.ui.TowerLogScreen
import com.bandwatch.signal.ui.theme.BandWatchTheme
import com.bandwatch.signal.util.TowerLookupHelper

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val app: BandWatchApp
        get() = application as BandWatchApp

    private var inPictureInPicture by mutableStateOf(false)

    private var pendingEnableNotificationAfterPermission = false

    private val corePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        app.cellularRepository.refreshNow()
        if (app.cellularRepository.hasRequiredPermissions()) {
            // Re-acquire to ensure telephony callbacks register right after permissions are granted
            app.cellularRepository.release()
            app.cellularRepository.acquire()
            if (pendingEnableNotificationAfterPermission || app.settingsStore.settings.value.notificationEnabled) {
                pendingEnableNotificationAfterPermission = false
                enableNotificationWithPermissionCheck()
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setNotificationEnabled(true)
        } else {
            viewModel.setNotificationEnabled(false)
        }
    }

    private val saveCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) viewModel.saveTowerLogCsv(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        SamsungMenuLauncher.restoreLeftoverAssistant(this)

        inPictureInPicture = isInPictureInPictureMode
        addOnPictureInPictureModeChangedListener { inPictureInPicture = it.isInPictureInPictureMode }

        setContent {
            BandWatchTheme {
                val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val fccSpectrumState by viewModel.fccSpectrumState.collectAsStateWithLifecycle()
                val towerNotes by viewModel.towerNotes.collectAsStateWithLifecycle()

                LaunchedEffect(settings.keepScreenOn) {
                    if (settings.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                // Starts again when the location permission is granted.
                LaunchedEffect(snapshot.hasRequiredPermissions) {
                    if (snapshot.hasRequiredPermissions) {
                        repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.followLocation() }
                    }
                }

                val traffic by viewModel.trafficProgress.collectAsStateWithLifecycle()
                val towerLog by viewModel.towerLog.collectAsStateWithLifecycle()
                var showDriveMode by rememberSaveable { mutableStateOf(false) }
                var showTowerLog by rememberSaveable { mutableStateOf(false) }

                if (inPictureInPicture) {
                    PipScreen(snapshot = snapshot, showTowerIds = settings.showsTowerIds)
                    return@BandWatchTheme
                }
                if (showDriveMode) {
                    val fix by viewModel.drivingFix.collectAsStateWithLifecycle()
                    LifecycleStartEffect(Unit) {
                        val stop = TowerLookupHelper.startGeoFixUpdates(this@MainActivity) {
                            viewModel.setDrivingFix(it)
                        }
                        onStopOrDispose {
                            stop()
                            viewModel.setDrivingFix(null)
                        }
                    }
                    DriveModeScreen(
                        snapshot = snapshot,
                        privacyMode = settings.privacyMode,
                        showTowerIds = settings.showsTowerIds,
                        hasGps = fix?.let { snapshot.timestampMs - it.timestampMs < 10_000 } == true,
                        logCount = towerLog.size,
                        onLog = { viewModel.logTower() },
                        onExit = { showDriveMode = false }
                    )
                    return@BandWatchTheme
                }
                if (showTowerLog) {
                    val vendors by viewModel.towerLogVendors.collectAsStateWithLifecycle()
                    TowerLogScreen(
                        sightings = towerLog,
                        marketVendors = vendors,
                        privacyMode = settings.privacyMode,
                        showTowerIds = settings.showsTowerIds,
                        onSaveCsv = { saveCsvLauncher.launch(MainViewModel.TOWER_LOG_FILE_NAME) },
                        onShareCsv = { viewModel.shareTowerLogCsv() },
                        onSetNote = { id, note -> viewModel.setTowerLogNote(id, note) },
                        onDelete = { id -> viewModel.deleteTowerLogEntry(id) },
                        onClear = { viewModel.clearTowerLog() },
                        onCopyText = { label, value, toast -> TowerLookupHelper.copyText(this, label, value, toast) },
                        onOpenMap = { url -> TowerLookupHelper.openGoogleMaps(this, url) },
                        onExit = { showTowerLog = false }
                    )
                    return@BandWatchTheme
                }

                val marketVendor by viewModel.marketVendor.collectAsStateWithLifecycle()
                val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
                val simRadioDetails by viewModel.simRadioDetails.collectAsStateWithLifecycle()
                val rootRadioStatus by viewModel.rootRadioStatus.collectAsStateWithLifecycle()
                DashboardScreen(
                    snapshot = snapshot,
                    marketVendor = marketVendor,
                    settings = settings,
                    fccSpectrumState = fccSpectrumState,
                    towerNotes = towerNotes,
                    towerLogCount = towerLog.size,
                    traffic = traffic,
                    onToggleTraffic = { viewModel.toggleTraffic() },
                    onLogTower = {
                        viewModel.logTower()
                        Toast.makeText(this, "Saved to Tower Log", Toast.LENGTH_SHORT).show()
                    },
                    onOpenSamsungMenu = if (TowerLookupHelper.hasSamsungMenus) {
                        { menu ->
                            viewModel.openSamsungMenu(menu) { TowerLookupHelper.openSamsungMenuDialer(this, menu) }
                        }
                    } else {
                        null
                    },
                    onOpenDriveMode = { showDriveMode = true },
                    onOpenTowerLog = { showTowerLog = true },
                    onOpenMiniWindow = if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                        { openMiniWindow() }
                    } else {
                        null
                    },
                    onRequestPermissions = { requestCorePermissions() },
                    onOpenLocationSettings = {
                        startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    },
                    onRefreshNow = { viewModel.refreshNow() },
                    onSelectSim = { subId -> viewModel.selectSim(subId) },
                    onSelectAutoSim = { viewModel.selectAutoDataSim() },
                    onToggleNotification = { enabled ->
                        if (enabled) {
                            enableNotificationWithPermissionCheck()
                        } else {
                            viewModel.setNotificationEnabled(false)
                        }
                    },
                    onChangeIconMode = { mode -> viewModel.setStatusBarIconMode(mode) },
                    onChangeRefreshInterval = { sec -> viewModel.setRefreshIntervalSeconds(sec) },
                    onToggleKeepScreenOn = { keepOn -> viewModel.setKeepScreenOn(keepOn) },
                    onTogglePrivacyMode = { enabled -> viewModel.setPrivacyMode(enabled) },
                    onToggleTowerIdsInPrivacyMode = { enabled -> viewModel.setTowerIdsInPrivacyMode(enabled) },
                    shizukuStatus = shizukuStatus.takeIf { ShizukuRadioReader.isSupported },
                    simRadioDetails = simRadioDetails,
                    rootRadioStatus = rootRadioStatus,
                    onToggleRootReadings = viewModel::setRootReadingsEnabled,
                    onShowRecentCarriers = viewModel::setShowRecentCarriers,
                    onToggleShizuku = { enabled -> viewModel.setShizukuEnabled(enabled) },
                    onAllowShizuku = { viewModel.requestShizukuPermission() },
                    onSaveTowerNote = { identity, name, note ->
                        viewModel.saveTowerNote(identity, name, note)
                    },
                    onDeleteTowerNote = { siteKey ->
                        viewModel.deleteTowerNote(siteKey)
                    },
                    onLoadFccSpectrum = { viewModel.loadFccSpectrum() },
                    onSelectSpectrumCounty = { entry -> viewModel.selectSpectrumCounty(entry) },
                    onOpenCellMapper = {
                        TowerLookupHelper.openCellMapper(context = this, snapshot = snapshot)
                    },
                    onOpenExternalUrl = { url ->
                        TowerLookupHelper.openUrl(this, url)
                    },
                    onCopyText = { label, value, toast ->
                        TowerLookupHelper.copyText(this, label, value, toast)
                    }
                )
            }
        }

        if (!app.cellularRepository.hasRequiredPermissions()) {
            requestCorePermissions()
        }
    }

    override fun onStart() {
        super.onStart()
        app.cellularRepository.acquire()
        if (app.settingsStore.settings.value.notificationEnabled &&
            app.cellularRepository.hasRequiredPermissions()
        ) {
            if (!SignalMonitorService.isRunning) {
                SignalMonitorService.start(this)
            }
        } else {
            SignalMonitorService.clearOrphanedNotification(this)
        }
    }

    override fun onStop() {
        app.cellularRepository.release()
        super.onStop()
    }

    private fun openMiniWindow() {
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(5, 4)).build()
        if (!enterPictureInPictureMode(params)) {
            Toast.makeText(this, "Allow picture-in-picture for BandWatch in Android settings", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestCorePermissions() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        corePermissionsLauncher.launch(perms.toTypedArray())
    }

    private fun enableNotificationWithPermissionCheck() {
        if (!app.cellularRepository.hasRequiredPermissions()) {
            pendingEnableNotificationAfterPermission = true
            requestCorePermissions()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }

        viewModel.setNotificationEnabled(true)
    }
}
