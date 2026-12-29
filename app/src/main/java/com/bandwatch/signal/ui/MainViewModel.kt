package com.bandwatch.signal.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bandwatch.signal.BandWatchApp
import com.bandwatch.signal.BuildConfig
import com.bandwatch.signal.data.FccSpectrumRepository
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.MarketVendors
import com.bandwatch.signal.data.TowerLogStore
import com.bandwatch.signal.data.TowerNote
import com.bandwatch.signal.data.TowerSighting
import com.bandwatch.signal.data.TowerSiteIdentity
import com.bandwatch.signal.data.TrafficBurst
import com.bandwatch.signal.data.TrafficProgress
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.StatusBarIconMode
import com.bandwatch.signal.service.SignalMonitorService
import com.bandwatch.signal.model.withFallback
import com.bandwatch.signal.shizuku.SamsungMenu
import com.bandwatch.signal.shizuku.ShizukuStatus
import com.bandwatch.signal.util.GeoFix
import com.bandwatch.signal.util.GeoPoint
import com.bandwatch.signal.util.TowerLookupHelper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BandWatchApp
    private val repository = app.cellularRepository
    private val settingsStore = app.settingsStore
    private val towerNoteStore = app.towerNoteStore
    private val towerLogStore = app.towerLogStore

    val snapshot: StateFlow<CellularSnapshot> = repository.snapshot
    val settings: StateFlow<AppSettings> = settingsStore.settings
    val shizukuStatus: StateFlow<ShizukuStatus> = repository.shizuku.status
    internal val rootRadioStatus = repository.rootRadio.status
    val simRadioDetails = combine(repository.rootRadio.details, repository.shizuku.radioDetails) { root, shizuku ->
        shizuku + root.mapValues { (subId, details) -> details.withFallback(shizuku[subId]) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun setRootReadingsEnabled(enabled: Boolean) = settingsStore.setRootReadingsEnabled(enabled)
    val towerNotes: StateFlow<Map<String, TowerNote>> = towerNoteStore.notes
    val towerLog: StateFlow<List<TowerSighting>> = towerLogStore.sightings

    private val lastLocation = MutableStateFlow<GeoPoint?>(null)

    /** Who makes the radios in this market for the current network. Null when unknown. */
    val marketVendor: StateFlow<String?> = combine(
        snapshot.map { it.plmn to it.operatorName }.distinctUntilChanged(),
        lastLocation
    ) { (plmn, carrier), location ->
        location?.let { MarketVendors.labelAt(app, it, plmn, carrier) }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Market vendor for each Tower Log entry with a GPS position, by entry ID. */
    val towerLogVendors: StateFlow<Map<Long, String>> = towerLog.map { list ->
        list.mapNotNull { sighting -> marketVendorOf(sighting)?.let { sighting.id to it } }.toMap()
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private fun marketVendorOf(sighting: TowerSighting): String? {
        val location = GeoPoint(sighting.latitude ?: return null, sighting.longitude ?: return null)
        return MarketVendors.labelAt(app, location, sighting.plmn, sighting.carrier)
    }

    /** Keeps the market vendor current while the app is on screen. Runs until cancelled. */
    suspend fun followLocation() {
        val fix = TowerLookupHelper.getBestLastKnownGeoFix(app)
        if (fix == null || System.currentTimeMillis() - fix.timestampMs > STALE_FIX_MS) {
            TowerLookupHelper.requestFreshGeoFix(app) { fresh ->
                if (fresh != null) lastLocation.value = GeoPoint(fresh.latitude, fresh.longitude)
            }
        }
        while (true) {
            TowerLookupHelper.getBestLastKnownLocation(app)?.let { lastLocation.value = it }
            delay(LOCATION_CHECK_MS)
        }
    }

    /** Latest GPS fix while driving mode is open. */
    private val _drivingFix = MutableStateFlow<GeoFix?>(null)
    val drivingFix: StateFlow<GeoFix?> = _drivingFix.asStateFlow()

    private val _fccSpectrumState = MutableStateFlow<FccSpectrumUiState>(FccSpectrumUiState.Idle)
    val fccSpectrumState: StateFlow<FccSpectrumUiState> = _fccSpectrumState.asStateFlow()
    private var fccLookupJob: Job? = null

    private val trafficBurst = TrafficBurst(application)
    val trafficProgress: StateFlow<TrafficProgress?> = trafficBurst.progress
    private var trafficJob: Job? = null

    /** Starts the download that can bring up mid-band 5G, or stops the one that is running. */
    fun toggleTraffic() {
        if (trafficJob?.isActive == true) {
            trafficBurst.stop()
        } else {
            trafficJob = viewModelScope.launch { toast(trafficBurst.run()) }
        }
    }

    override fun onCleared() = trafficBurst.stop()

    fun refreshNow() {
        repository.refreshNow()
    }

    fun selectSim(subscriptionId: Int) {
        repository.selectSubscription(subscriptionId)
    }

    fun selectAutoDataSim() {
        repository.selectAutoDataSim()
    }

    fun setNotificationEnabled(enabled: Boolean) {
        settingsStore.setNotificationEnabled(enabled)
        if (enabled && repository.hasRequiredPermissions()) {
            SignalMonitorService.start(app)
        } else {
            SignalMonitorService.stop(app)
        }
    }

    fun setStatusBarIconMode(mode: StatusBarIconMode) {
        settingsStore.setStatusBarIconMode(mode)
    }

    fun setRefreshIntervalSeconds(seconds: Int) {
        settingsStore.setRefreshIntervalSeconds(seconds)
    }

    fun setKeepScreenOn(keepOn: Boolean) {
        settingsStore.setKeepScreenOn(keepOn)
    }

    fun setPrivacyMode(enabled: Boolean) {
        settingsStore.setPrivacyMode(enabled)
    }

    fun setTowerIdsInPrivacyMode(enabled: Boolean) {
        settingsStore.setTowerIdsInPrivacyMode(enabled)
    }

    fun setShowRecentCarriers(show: Boolean) = settingsStore.setShowRecentCarriers(show)

    fun setShizukuEnabled(enabled: Boolean) {
        settingsStore.setShizukuEnabled(enabled)
        if (enabled) repository.shizuku.requestPermission()
    }

    /** [onNeedsDialer] runs when Shizuku can't open the screen. */
    fun openSamsungMenu(menu: SamsungMenu, onNeedsDialer: () -> Unit) {
        viewModelScope.launch {
            if (!repository.shizuku.openMenu(menu)) onNeedsDialer()
        }
    }

    fun requestShizukuPermission() = repository.shizuku.requestPermission()

    fun saveTowerNote(identity: TowerSiteIdentity, name: String, note: String) {
        towerNoteStore.saveNote(identity, name, note)
    }

    fun deleteTowerNote(siteKey: String) {
        towerNoteStore.deleteNote(siteKey)
    }

    fun setDrivingFix(fix: GeoFix?) {
        val current = _drivingFix.value
        // A phone can report both an exact and a rough position each second. Keep the exact one while it is fresh.
        val keepCurrent = fix != null && current != null &&
            fix.timestampMs - current.timestampMs < 3_000 &&
            (fix.accuracyMeters ?: Float.MAX_VALUE) > (current.accuracyMeters ?: Float.MAX_VALUE)
        if (!keepCurrent) _drivingFix.value = fix
    }

    /** Saves right away, then adds the GPS position if a fresh one wasn't ready. */
    fun logTower(): TowerSighting {
        val sighting = towerLogStore.add(snapshot.value, _drivingFix.value)
        if (sighting.latitude == null) {
            TowerLookupHelper.requestFreshGeoFix(app) { fix -> towerLogStore.attachFix(sighting.id, fix) }
        }
        return sighting
    }

    fun setTowerLogNote(id: Long, note: String) = towerLogStore.setNote(id, note)

    fun deleteTowerLogEntry(id: Long) = towerLogStore.delete(id)

    fun clearTowerLog() = towerLogStore.clear()

    fun saveTowerLogCsv(uri: Uri) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(csvBytes()) }
                }.isSuccess
            }
            toast(if (saved) "CSV saved" else "Could not save the CSV")
        }
    }

    fun shareTowerLogCsv() {
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    File(app.cacheDir, "exports").apply { mkdirs() }.resolve(TOWER_LOG_FILE_NAME)
                        .apply { writeBytes(csvBytes()) }
                }
                val uri = FileProvider.getUriForFile(app, "${BuildConfig.APPLICATION_ID}.files", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newRawUri(null, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                app.startActivity(
                    Intent.createChooser(send, "Share tower log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { toast("Could not share the CSV") }
        }
    }

    private fun csvBytes(): ByteArray = TowerLogStore.toCsv(towerLog.value, marketVendor = ::marketVendorOf).toByteArray()

    private fun toast(message: String) = Toast.makeText(app, message, Toast.LENGTH_SHORT).show()

    fun loadFccSpectrum() {
        fccLookupJob?.cancel()
        fccLookupJob = viewModelScope.launch {
            _fccSpectrumState.value = FccSpectrumUiState.Loading
            _fccSpectrumState.value = try {
                FccSpectrumRepository.lookupForLocation(app)
            } catch (e: Exception) {
                FccSpectrumUiState.Error(e.message ?: "Failed to query FCC county spectrum data")
            }
        }
    }

    fun selectSpectrumCounty(entry: UsCountyEntry) {
        val prevLoaded = _fccSpectrumState.value as? FccSpectrumUiState.Loaded
        fccLookupJob?.cancel()
        fccLookupJob = viewModelScope.launch {
            _fccSpectrumState.value = try {
                FccSpectrumRepository.lookupForCountyEntry(app, entry, prevLoaded?.gpsCounty)
            } catch (e: Exception) {
                FccSpectrumUiState.Error(e.message ?: "Failed to load county spectrum data")
            }
        }
    }

    companion object {
        const val TOWER_LOG_FILE_NAME = "bandwatch-tower-log.csv"
        private const val STALE_FIX_MS = 10 * 60_000L
        private const val LOCATION_CHECK_MS = 30_000L
    }
}
