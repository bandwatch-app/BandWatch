package com.bandwatch.signal.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bandwatch.signal.BandWatchApp
import com.bandwatch.signal.data.FccSpectrumRepository
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.TowerNote
import com.bandwatch.signal.data.TowerSiteIdentity
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.StatusBarIconMode
import com.bandwatch.signal.service.SignalMonitorService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BandWatchApp
    private val repository = app.cellularRepository
    private val settingsStore = app.settingsStore
    private val towerNoteStore = app.towerNoteStore

    val snapshot: StateFlow<CellularSnapshot> = repository.snapshot
    val settings: StateFlow<AppSettings> = settingsStore.settings
    val towerNotes: StateFlow<Map<String, TowerNote>> = towerNoteStore.notes

    private val _fccSpectrumState = MutableStateFlow<FccSpectrumUiState>(FccSpectrumUiState.Idle)
    val fccSpectrumState: StateFlow<FccSpectrumUiState> = _fccSpectrumState.asStateFlow()
    private var fccLookupJob: Job? = null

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

    fun saveTowerNote(identity: TowerSiteIdentity, name: String, note: String) {
        towerNoteStore.saveNote(identity, name, note)
    }

    fun deleteTowerNote(siteKey: String) {
        towerNoteStore.deleteNote(siteKey)
    }

    fun loadFccSpectrum() {
        fccLookupJob?.cancel()
        fccLookupJob = viewModelScope.launch {
            _fccSpectrumState.value = FccSpectrumUiState.Loading
            val current = snapshot.value
            _fccSpectrumState.value = try {
                FccSpectrumRepository.lookupForLocation(
                    context = app,
                    plmn = current.plmn,
                    operatorName = current.operatorName
                )
            } catch (e: Exception) {
                FccSpectrumUiState.Error(e.message ?: "Failed to query FCC county spectrum data")
            }
        }
    }

    fun selectSpectrumCounty(entry: UsCountyEntry) {
        val prevLoaded = _fccSpectrumState.value as? FccSpectrumUiState.Loaded
        fccLookupJob?.cancel()
        fccLookupJob = viewModelScope.launch {
            val current = snapshot.value
            _fccSpectrumState.value = try {
                FccSpectrumRepository.lookupForCountyEntry(
                    context = app,
                    entry = entry,
                    plmn = current.plmn,
                    operatorName = current.operatorName,
                    gpsCounty = prevLoaded?.gpsCounty,
                    coordinates = prevLoaded?.coordinates
                )
            } catch (e: Exception) {
                FccSpectrumUiState.Error(e.message ?: "Failed to load county spectrum data")
            }
        }
    }
}
