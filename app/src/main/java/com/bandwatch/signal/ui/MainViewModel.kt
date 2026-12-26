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
import com.bandwatch.signal.util.GeoFix
import com.bandwatch.signal.util.TowerLookupHelper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val towerNotes: StateFlow<Map<String, TowerNote>> = towerNoteStore.notes
    val towerLog: StateFlow<List<TowerSighting>> = towerLogStore.sightings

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

    private fun csvBytes(): ByteArray = TowerLogStore.toCsv(towerLog.value).toByteArray()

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
    }
}
