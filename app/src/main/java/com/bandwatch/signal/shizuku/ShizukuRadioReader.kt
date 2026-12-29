package com.bandwatch.signal.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import com.bandwatch.signal.BuildConfig
import com.bandwatch.signal.model.RadioDetails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class ShizukuStatus(val label: String) {
    OFF("Off"),
    NOT_RUNNING("Shizuku isn't running. Open it and tap Start. It needs this after every reboot."),
    NEEDS_PERMISSION("Shizuku is running, but BandWatch isn't allowed to use it yet."),
    CONNECTING("Connecting…"),
    CONNECTED("Connected"),
    FAILED("Shizuku didn't answer. Trying again shortly. Updating or restarting Shizuku can help.")
}

/** Optional link to [ShizukuRadioService]. The app works the same without it. */
class ShizukuRadioReader(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var service: IShizukuRadioService? = null

    @Volatile
    private var readAtMs = 0L

    private val _radioDetails = MutableStateFlow<Map<Int, RadioDetails>>(emptyMap())
    val radioDetails = _radioDetails.asStateFlow()

    /** Why the last Samsung menu didn't open, for the modem report. */
    @Volatile
    private var menuError: String? = null

    private var bindingSinceMs: Long? = null
    private var retryAtMs = 0L

    private val _status = MutableStateFlow(ShizukuStatus.OFF)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, "com.bandwatch.signal.shizuku.ShizukuRadioService"))
            .daemon(false)
            .tag("radio")
            .processNameSuffix("radio")
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.let { IShizukuRadioService.Stub.asInterface(it) }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            _radioDetails.value = emptyMap()
        }
    }

    /** Reads once a second until [stop]. [onChange] runs when the answer differs from the last one. */
    @Synchronized
    fun start(subIds: () -> List<Int>, onChange: () -> Unit) {
        if (job?.isActive == true) return
        _status.value = ShizukuStatus.CONNECTING
        job = scope.launch {
            while (isActive) {
                val before = _radioDetails.value
                val next = runCatching { step(subIds().filter { it >= 0 }.distinct()) }.getOrElse {
                    service = null
                    ShizukuStatus.CONNECTING
                }
                if (!isActive) break
                _status.value = next
                if (next != ShizukuStatus.CONNECTED) _radioDetails.value = emptyMap()
                if (_radioDetails.value != before) onChange()
                delay(READ_INTERVAL_MS)
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        if (service != null || bindingSinceMs != null) unbind()
        _radioDetails.value = emptyMap()
        retryAtMs = 0
        _status.value = ShizukuStatus.OFF
    }

    /** The latest answer for this SIM, or null when there is none or it has gone stale. */
    fun detailsFor(subId: Int): RadioDetails? = _radioDetails.value[subId]
        ?.takeIf { SystemClock.elapsedRealtime() - readAtMs < STALE_MS }
        ?.let { it.copy(error = it.error ?: menuError) }

    val hasRoot: Boolean
        get() = runCatching {
            status.value == ShizukuStatus.CONNECTED && Shizuku.getUid() == Process.ROOT_UID
        }.getOrDefault(false)

    internal suspend fun readModemQos(port: String): ModemQosReading = withContext(Dispatchers.IO) {
        val connected = service
        if (!hasRoot || connected == null) {
            ModemQosReading(error = "Start Shizuku with root to read the modem port.")
        } else {
            ModemQosReading.parseReply(runCatching { connected.readModemQos(port) }.getOrElse {
                "Error: Shizuku could not read the modem port."
            })
        }
    }

    /** Opens one of Samsung's screens directly. False when that didn't work, so the dialer is needed. */
    suspend fun openMenu(menu: SamsungMenu): Boolean {
        val connected = service.takeIf { status.value == ShizukuStatus.CONNECTED }
        if (connected == null) {
            menuError = "menu ${menu.code}: Shizuku not connected"
            return false
        }
        if (!SamsungMenuLauncher.canLaunch(context)) {
            // The call waits for a shell command to finish, so keep it off the main thread.
            val grant = withContext(Dispatchers.IO) {
                runCatching {
                    connected.grantPermission(context.packageName, android.Manifest.permission.WRITE_SECURE_SETTINGS)
                }.getOrElse { it.toString() }
            }
            if (grant != null && !SamsungMenuLauncher.canLaunch(context)) {
                menuError = "menu ${menu.code}: $grant"
                return false
            }
        }
        val error = SamsungMenuLauncher.open(context, menu)
        menuError = error?.let { "menu ${menu.code}: $it" }
        return error == null
    }

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !isAllowed()) Shizuku.requestPermission(PERMISSION_REQUEST)
        }
    }

    private fun isAllowed() =
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    private fun step(subIds: List<Int>): ShizukuStatus {
        if (!Shizuku.pingBinder()) {
            service = null
            bindingSinceMs = null
            return ShizukuStatus.NOT_RUNNING
        }
        if (!isAllowed()) return ShizukuStatus.NEEDS_PERMISSION
        val connected = service ?: return connect()
        bindingSinceMs = null
        val details = connected.readSubscriptions(subIds.toIntArray()).map(RadioDetails::fromJson)
        synchronized(this) {
            if (connected == service) {
                readAtMs = SystemClock.elapsedRealtime()
                _radioDetails.value = subIds.zip(details).toMap()
            }
        }
        return ShizukuStatus.CONNECTED
    }

    private fun connect(): ShizukuStatus {
        val now = SystemClock.elapsedRealtime()
        if (now < retryAtMs) return ShizukuStatus.FAILED
        val since = bindingSinceMs
        if (since == null) {
            bindingSinceMs = now
            Shizuku.bindUserService(serviceArgs, connection)
        } else if (now - since > CONNECT_TIMEOUT_MS) {
            unbind()
            retryAtMs = now + RETRY_MS
            return ShizukuStatus.FAILED
        }
        return ShizukuStatus.CONNECTING
    }

    private fun unbind() {
        runCatching { Shizuku.unbindUserService(serviceArgs, connection, true) }
        service = null
        bindingSinceMs = null
    }

    companion object {
        private const val PERMISSION_REQUEST = 4201
        private const val READ_INTERVAL_MS = 1_000L
        private const val STALE_MS = 5_000L
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val RETRY_MS = 30_000L

        private val MAKERS = setOf("google", "samsung")

        /** Pixels fill in every carrier. Samsungs name the 4G ones, but can leave out widths and 5G. */
        val isSupported: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                Build.MANUFACTURER.lowercase() in MAKERS
    }
}
