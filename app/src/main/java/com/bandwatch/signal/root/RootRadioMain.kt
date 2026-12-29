package com.bandwatch.signal.root

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.radio.PreciseRadioMonitor
import com.bandwatch.signal.radio.PrivilegedTelephony
import org.json.JSONObject
import kotlin.system.exitProcess

/** Invoked by app_process under su. The pipe accepts subscription IDs only. */
@Keep
internal object RootRadioMain {
    const val REPLY_PREFIX = "BANDWATCH_RADIO "
    const val READY = "ready"
    private val modemCache = ModemReadingCache(SystemClock::elapsedRealtime)

    @JvmStatic
    @Suppress("DEPRECATION")
    fun main(args: Array<String>) {
        if (Process.myUid() != Process.ROOT_UID) return
        Looper.prepareMainLooper()
        val framework = runCatching { PrivilegedTelephony(systemContext()) }.getOrNull()
        val readAndroid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && framework != null) {
            androidReader(framework)
        } else {
            null
        }

        Thread({
            try {
                println(REPLY_PREFIX + READY)
                System.`in`.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val subIds = line.split(',').mapNotNull { it.toIntOrNull()?.takeIf { id -> id >= 0 } }
                            .distinct().take(8).toIntArray()
                        val result = read(subIds, framework, readAndroid)
                        println(REPLY_PREFIX + result.toString())
                    }
                }
            } finally {
                exitProcess(0)
            }
        }, "bandwatch-radio-pipe").start()

        Looper.loop()
    }

    @SuppressLint("PrivateApi", "BlockedPrivateApi")
    private fun systemContext(): Context {
        val threadClass = Class.forName("android.app.ActivityThread")
        val thread = threadClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        return threadClass.getMethod("getSystemContext").invoke(thread) as Context
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun androidReader(telephony: PrivilegedTelephony): (IntArray) -> List<RadioDetails> {
        val monitor = PreciseRadioMonitor(telephony)
        return monitor::readSubscriptions
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun read(
        subIds: IntArray,
        framework: PrivilegedTelephony?,
        androidReader: ((IntArray) -> List<RadioDetails>)?
    ): JSONObject {
        val android = runCatching { androidReader?.invoke(subIds) }.getOrNull().orEmpty()
        // Subscriber identifiers stay in this process. They are only used to match endpoints to SIMs.
        val subscribers = subIds.asIterable().mapNotNull { subId ->
            runCatching { framework?.forSubscription(subId)?.subscriberId }.getOrNull()
                ?.takeIf { it.isNotBlank() }?.let { subId to it }
        }.toMap()
        val modem = modemCache.get(subscribers to android.map { it.channels }) {
            runCatching { ModemAtPort.read(subscribers) }.getOrDefault(emptyMap())
        }
        return JSONObject().apply {
            subIds.forEachIndexed { index, subId ->
                val fallback = android.getOrNull(index) ?: RadioDetails()
                val direct = modem[subId]
                val details = if (direct == null) fallback else fallback.copy(
                    modemChannels = direct.channels,
                    modemQos = direct.modemQos
                )
                put(subId.toString(), JSONObject(details.toJson()))
            }
        }
    }
}
