package com.bandwatch.signal.root

import android.content.Context
import com.bandwatch.signal.model.RadioDetails
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal enum class RootRadioStatus(val label: String) {
    OFF("Off"),
    CONNECTING("Waiting for root access…"),
    CONNECTED("Root access granted"),
    UNAVAILABLE("Root readings unavailable. Check your root manager, then toggle this setting to retry.")
}

/** A single, parented su session. Disabling readings closes its input pipe and clears its data. */
internal class RootRadioReader(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _status = MutableStateFlow(RootRadioStatus.OFF)
    val status = _status.asStateFlow()
    private val _details = MutableStateFlow<Map<Int, RadioDetails>>(emptyMap())
    val details = _details.asStateFlow()

    @Synchronized
    fun start(subIds: () -> List<Int>, onChange: () -> Unit) {
        if (job != null) return
        _status.value = RootRadioStatus.CONNECTING
        job = scope.launch(start = CoroutineStart.LAZY) {
            val worker = currentCoroutineContext()[Job]
            try {
                readSession(subIds) { state, readings ->
                    if (publish(worker, state, readings)) onChange()
                }
            } catch (_: IOException) {
                // su may be absent, denied, or stopped by the root manager.
            } catch (_: SecurityException) {
                // Some builds prohibit starting a separate root process.
            } finally {
                if (publish(worker, RootRadioStatus.UNAVAILABLE, emptyMap())) onChange()
            }
        }
        job?.start()
    }

    @Synchronized
    fun stop() {
        val active = job
        job = null
        _status.value = RootRadioStatus.OFF
        _details.value = emptyMap()
        active?.cancel()
    }

    @Synchronized
    private fun publish(worker: Job?, state: RootRadioStatus, readings: Map<Int, RadioDetails>): Boolean {
        if (job !== worker) return false
        val changed = _details.value != readings
        _details.value = readings
        _status.value = state
        return changed
    }

    private suspend fun readSession(
        subIds: () -> List<Int>,
        update: (RootRadioStatus, Map<Int, RadioDetails>) -> Unit
    ) = coroutineScope {
        // The code is loaded from the installed APK. The app never sends a shell command through the pipe.
        val classpath = context.applicationInfo.sourceDir.replace("'", "'\"'\"'")
        val command = "CLASSPATH='$classpath' exec /system/bin/app_process /system/bin " +
            "--nice-name=bandwatch-root com.bandwatch.signal.root.RootRadioMain"
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        val replies = Channel<String>(1)
        val output = launch(Dispatchers.IO) {
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.filter { it.startsWith(RootRadioMain.REPLY_PREFIX) }.forEach {
                        replies.send(it.removePrefix(RootRadioMain.REPLY_PREFIX))
                    }
                }
            } catch (_: IOException) {
                // Closing a stopped process can interrupt a pending read.
            } finally {
                replies.close()
            }
        }
        try {
            val ready = withTimeoutOrNull(45_000) { replies.receiveCatching().getOrNull() }
            if (ready != RootRadioMain.READY) return@coroutineScope
            update(RootRadioStatus.CONNECTED, emptyMap())
            process.outputStream.bufferedWriter().use { input ->
                while (isActive) {
                    val active = subIds().filter { it >= 0 }.distinct().take(8)
                    input.write(active.joinToString(","))
                    input.newLine()
                    input.flush()
                    val reply = withTimeoutOrNull(20_000) { replies.receiveCatching().getOrNull() } ?: break
                    val json = runCatching { JSONObject(reply) }.getOrNull() ?: break
                    val readings = active.mapNotNull { id ->
                        json.optJSONObject(id.toString())?.let { details ->
                            runCatching { id to RadioDetails.fromJson(details.toString()) }.getOrNull()
                        }
                    }.toMap()
                    update(RootRadioStatus.CONNECTED, readings)
                    delay(3_000)
                }
            }
        } finally {
            output.cancel()
            runCatching { process.outputStream.close() }
            if (process.isAlive) process.destroy()
        }
    }
}
