package com.bandwatch.signal.data

import android.content.Context
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.StatusBarIconMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        var iconModeName = prefs.getString(KEY_ICON_MODE, null)

        // One-time upgrade migration from v1.0.0 default (BAND) to v1.1.0 default (BAND_DBM)
        if (!prefs.getBoolean(KEY_MIGRATED_V11_ICON_MODE, false)) {
            if (iconModeName == null || iconModeName == StatusBarIconMode.BAND.name) {
                iconModeName = StatusBarIconMode.BAND_DBM.name
                prefs.edit()
                    .putString(KEY_ICON_MODE, iconModeName)
                    .putBoolean(KEY_MIGRATED_V11_ICON_MODE, true)
                    .apply()
            } else {
                prefs.edit().putBoolean(KEY_MIGRATED_V11_ICON_MODE, true).apply()
            }
        }

        val iconMode = runCatching {
            StatusBarIconMode.valueOf(iconModeName ?: StatusBarIconMode.BAND_DBM.name)
        }.getOrDefault(StatusBarIconMode.BAND_DBM)

        return AppSettings(
            notificationEnabled = prefs.getBoolean(KEY_NOTIFICATION_ENABLED, false),
            statusBarIconMode = iconMode,
            refreshIntervalSeconds = prefs.getInt(KEY_REFRESH_SECONDS, 2).coerceIn(1, 10),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false),
            privacyMode = prefs.getBoolean(KEY_PRIVACY_MODE, false),
            towerIdsInPrivacyMode = prefs.getBoolean(KEY_TOWER_IDS_IN_PRIVACY_MODE, false),
            shizukuEnabled = prefs.getBoolean(KEY_SHIZUKU, false),
            rootReadingsEnabled = prefs.getBoolean(KEY_ROOT_READINGS, false),
            showRecentCarriers = prefs.getBoolean(KEY_RECENT_CARRIERS, true)
        )
    }

    fun setNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATION_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(notificationEnabled = enabled)
    }

    fun setStatusBarIconMode(mode: StatusBarIconMode) {
        prefs.edit().putString(KEY_ICON_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(statusBarIconMode = mode)
    }

    fun setRefreshIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 10)
        prefs.edit().putInt(KEY_REFRESH_SECONDS, clamped).apply()
        _settings.value = _settings.value.copy(refreshIntervalSeconds = clamped)
    }

    fun setKeepScreenOn(keepOn: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, keepOn).apply()
        _settings.value = _settings.value.copy(keepScreenOn = keepOn)
    }

    fun setPrivacyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRIVACY_MODE, enabled).apply()
        _settings.value = _settings.value.copy(privacyMode = enabled)
    }

    fun setTowerIdsInPrivacyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TOWER_IDS_IN_PRIVACY_MODE, enabled).apply()
        _settings.value = _settings.value.copy(towerIdsInPrivacyMode = enabled)
    }

    fun setShizukuEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHIZUKU, enabled).apply()
        _settings.value = _settings.value.copy(shizukuEnabled = enabled)
    }

    fun setRootReadingsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ROOT_READINGS, enabled).apply()
        _settings.value = _settings.value.copy(rootReadingsEnabled = enabled)
    }

    fun setShowRecentCarriers(show: Boolean) {
        prefs.edit().putBoolean(KEY_RECENT_CARRIERS, show).apply()
        _settings.value = _settings.value.copy(showRecentCarriers = show)
    }

    companion object {
        private const val PREFS_NAME = "bandwatch_settings"
        private const val KEY_NOTIFICATION_ENABLED = "notification_enabled"
        private const val KEY_ICON_MODE = "status_bar_icon_mode"
        private const val KEY_MIGRATED_V11_ICON_MODE = "migrated_v11_icon_mode"
        private const val KEY_REFRESH_SECONDS = "refresh_interval_seconds"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_PRIVACY_MODE = "privacy_mode"
        private const val KEY_TOWER_IDS_IN_PRIVACY_MODE = "tower_ids_in_privacy_mode"
        private const val KEY_ROOT_READINGS = "root_readings_enabled"
        private const val KEY_SHIZUKU = "shizuku_enabled"
        private const val KEY_RECENT_CARRIERS = "show_recent_carriers"
    }
}
