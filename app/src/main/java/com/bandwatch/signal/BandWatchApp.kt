package com.bandwatch.signal

import android.app.Application
import com.bandwatch.signal.data.CellularMonitorRepository
import com.bandwatch.signal.data.SettingsStore
import com.bandwatch.signal.data.TowerLogStore
import com.bandwatch.signal.data.TowerNoteStore

class BandWatchApp : Application() {

    lateinit var settingsStore: SettingsStore
        private set

    lateinit var towerNoteStore: TowerNoteStore
        private set

    lateinit var towerLogStore: TowerLogStore
        private set

    lateinit var cellularRepository: CellularMonitorRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        towerNoteStore = TowerNoteStore(this)
        towerLogStore = TowerLogStore(this)
        cellularRepository = CellularMonitorRepository(this, settingsStore)
    }
}
