package com.bandwatch.signal.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.bandwatch.signal.BandWatchApp
import com.bandwatch.signal.MainActivity
import com.bandwatch.signal.R
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.shizuku.SamsungMenu
import com.bandwatch.signal.shizuku.ShizukuStatus
import com.bandwatch.signal.util.TowerLookupHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class SignalMonitorService : Service() {

    private data class NotificationRenderKey(
        val title: String,
        val body: String,
        val iconTop: String,
        val iconBottom: String?,
        val opensMenusDirectly: Boolean
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorJob: Job? = null
    private var pendingUpdateJob: Job? = null
    private var acquiredRepository = false

    private var lastPublishedKey: NotificationRenderKey? = null
    private var lastNotifyElapsedMs: Long = 0L

    private val app: BandWatchApp
        get() = application as BandWatchApp

    private val notificationManager: NotificationManager
        get() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            app.settingsStore.setNotificationEnabled(false)
            removeNotificationAndStop()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_OPEN_MENU && isRunning) {
            openMenu(SamsungMenu.valueOf(intent.getStringExtra(EXTRA_MENU).orEmpty()))
            return START_NOT_STICKY
        }

        if (!app.cellularRepository.hasRequiredPermissions()) {
            app.settingsStore.setNotificationEnabled(false)
            removeNotificationAndStop()
            return START_NOT_STICKY
        }

        val initialSnapshot = app.cellularRepository.snapshot.value
        val initialSettings = app.settingsStore.settings.value
        val (initialKey, initialNotification) = buildNotificationWithKey(
            snapshot = initialSnapshot,
            settings = initialSettings
        )

        val fgStarted = runCatching {
            val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotification, fgType)
        }.isSuccess

        if (!fgStarted) {
            // Do not leave a stale/orphaned notification behind if Android blocks background FGS start.
            removeNotificationAndStop()
            return START_NOT_STICKY
        }

        isRunning = true
        lastPublishedKey = initialKey
        lastNotifyElapsedMs = SystemClock.elapsedRealtime()

        if (!acquiredRepository) {
            acquiredRepository = true
            app.cellularRepository.acquire()
        }

        if (collectorJob == null) {
            collectorJob = serviceScope.launch {
                combine(
                    app.cellularRepository.snapshot,
                    app.settingsStore.settings,
                    app.cellularRepository.shizuku.status
                ) { snapshot, settings, _ ->
                    snapshot to settings
                }.collect { (snapshot, settings) ->
                    scheduleNotificationUpdate(snapshot, settings)
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        pendingUpdateJob?.cancel()
        pendingUpdateJob = null
        collectorJob?.cancel()
        collectorJob = null
        if (acquiredRepository) {
            acquiredRepository = false
            app.cellularRepository.release()
        }
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            notificationManager.cancel(NOTIFICATION_ID)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun openMenu(menu: SamsungMenu) {
        serviceScope.launch {
            if (!app.cellularRepository.shizuku.openMenu(menu)) {
                // Android doesn't let a notification button's service open the dialer.
                Toast.makeText(this@SignalMonitorService, "Couldn't open it. Dial *#${menu.code}#", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun menuPendingIntent(menu: SamsungMenu, direct: Boolean): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val requestCode = 2 + menu.ordinal
        if (!direct) return PendingIntent.getActivity(this, requestCode, TowerLookupHelper.samsungMenuDialerIntent(menu), flags)
        val intent = Intent(this, SignalMonitorService::class.java)
            .setAction(ACTION_OPEN_MENU)
            .putExtra(EXTRA_MENU, menu.name)
        return PendingIntent.getService(this, requestCode, intent, flags)
    }

    private fun removeNotificationAndStop() {
        isRunning = false
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            notificationManager.cancel(NOTIFICATION_ID)
        }
        stopSelf()
    }

    /**
     * Deduplicates identical status bar renders and applies a leading + trailing 1-second throttle
     * so rapid telephony callbacks (5-15/sec) never trigger Android/Samsung's notification
     * rate-limiter while always converging to the latest live band and dBm value.
     */
    private fun scheduleNotificationUpdate(
        snapshot: CellularSnapshot,
        settings: AppSettings
    ) {
        val candidateKey = computeRenderKey(snapshot, settings)
        if (candidateKey == lastPublishedKey) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastNotifyElapsedMs
        val bandChanged = lastPublishedKey?.iconTop != candidateKey.iconTop

        if (elapsed >= MIN_UPDATE_INTERVAL_MS || (bandChanged && elapsed >= 400L)) {
            pendingUpdateJob?.cancel()
            pendingUpdateJob = null
            publishNotification(snapshot, settings, candidateKey)
        } else {
            val waitMs = (MIN_UPDATE_INTERVAL_MS - elapsed).coerceAtLeast(150L)
            pendingUpdateJob?.cancel()
            pendingUpdateJob = serviceScope.launch {
                delay(waitMs)
                val latestSnapshot = app.cellularRepository.snapshot.value
                val latestSettings = app.settingsStore.settings.value
                val latestKey = computeRenderKey(latestSnapshot, latestSettings)
                if (latestKey != lastPublishedKey) {
                    publishNotification(latestSnapshot, latestSettings, latestKey)
                }
            }
        }
    }

    private fun publishNotification(
        snapshot: CellularSnapshot,
        settings: AppSettings,
        key: NotificationRenderKey
    ) {
        val notification = buildNotification(snapshot, settings, key)
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, notification)
            lastPublishedKey = key
            lastNotifyElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun computeRenderKey(
        snapshot: CellularSnapshot,
        settings: AppSettings
    ): NotificationRenderKey {
        val preferred = snapshot.preferredStatusCell

        val preferredBand = preferred?.bandSummary ?: snapshot.combinedBandText
        val preferredDbmText = snapshot.displaySignalDbm?.let { "$it dBm" } ?: "-- dBm"
        val title = "${snapshot.mode.badge}  •  $preferredBand  •  $preferredDbmText"

        val (iconTop, iconBottom) = StatusBarIconRenderer.resolveIconLines(
            snapshot = snapshot,
            mode = settings.statusBarIconMode
        )

        return NotificationRenderKey(
            title = title,
            body = StatusText.body(snapshot, settings.showsTowerIds),
            iconTop = iconTop,
            iconBottom = iconBottom,
            opensMenusDirectly = app.cellularRepository.shizuku.status.value == ShizukuStatus.CONNECTED
        )
    }

    private fun buildNotificationWithKey(
        snapshot: CellularSnapshot,
        settings: AppSettings
    ): Pair<NotificationRenderKey, Notification> {
        val key = computeRenderKey(snapshot, settings)
        return key to buildNotification(snapshot, settings, key)
    }

    private fun buildNotification(
        snapshot: CellularSnapshot,
        settings: AppSettings,
        key: NotificationRenderKey
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SignalMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dynamicIcon = runCatching {
            val bmp = StatusBarIconRenderer.createStatusBarBitmap(
                snapshot = snapshot,
                mode = settings.statusBarIconMode
            )
            IconCompat.createWithBitmap(bmp)
        }.getOrNull()

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(key.title)
            .setContentText(key.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(key.body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setWhen(System.currentTimeMillis())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Stop", stopPendingIntent)

        if (TowerLookupHelper.hasSamsungMenus) {
            val direct = key.opensMenusDirectly
            builder.addAction(0, "Bands *#0011#", menuPendingIntent(SamsungMenu.NETWORK_INFO, direct))
            if (direct) builder.addAction(0, "Select *#2263#", menuPendingIntent(SamsungMenu.BAND_SELECTION, true))
        }

        if (dynamicIcon != null) {
            builder.setSmallIcon(dynamicIcon)
        } else {
            builder.setSmallIcon(R.drawable.ic_stat_signal)
        }

        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "bandwatch_live_signal"
        const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.bandwatch.signal.action.STOP_MONITOR"
        private const val ACTION_OPEN_MENU = "com.bandwatch.signal.action.OPEN_MENU"
        private const val EXTRA_MENU = "menu"
        private const val MIN_UPDATE_INTERVAL_MS = 1_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, SignalMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            isRunning = false
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIFICATION_ID)
            }
            context.stopService(Intent(context, SignalMonitorService::class.java))
        }

        fun clearOrphanedNotification(context: Context) {
            if (!isRunning) {
                runCatching {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(NOTIFICATION_ID)
                }
            }
        }
    }
}
