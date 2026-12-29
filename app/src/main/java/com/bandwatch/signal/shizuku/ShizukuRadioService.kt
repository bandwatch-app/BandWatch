package com.bandwatch.signal.shizuku

import android.Manifest
import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Process
import android.telephony.PhysicalChannelConfig
import android.telephony.PreciseDataConnectionState
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.telephony.data.ApnSetting
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import com.bandwatch.signal.model.BearerQos
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.RadioChannel
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.rf.RfBandLookup
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/**
 * Runs in a process that Shizuku starts as Android's shell user, which may read precise phone state.
 * It uses Android's own callbacks rather than debug text, whose format changes between phones.
 * This isn't a normal app process: hidden methods are allowed, but most of [Context] doesn't work.
 */
@Keep
@RequiresApi(Build.VERSION_CODES.S)
class ShizukuRadioService(context: Context) : IShizukuRadioService.Stub() {

    private val context = ShellContext(context)
    private val executor = Executors.newSingleThreadExecutor()
    private val listeners = mutableMapOf<Int, Listener>()

    @Synchronized
    override fun readSubscriptions(subIds: IntArray): Array<String> {
        val removed = listeners.keys - subIds.toSet()
        removed.forEach { subId -> runCatching { listeners.remove(subId)?.stop() } }
        return Array(subIds.size) { index ->
            val subId = subIds[index]
            runCatching {
                listeners.getOrPut(subId) { Listener(telephonyManager(subId)).apply { start() } }.details()
            }.getOrElse { RadioDetails(error = it.toString()) }.toJson()
        }
    }

    override fun readModemQos(port: String): String = ModemAtPort.readQos(port)

    override fun grantPermission(packageName: String, permission: String): String? {
        if (permission != Manifest.permission.WRITE_SECURE_SETTINGS) return "Not allowed to grant $permission"
        val (exitCode, output) = run(listOf("pm", "grant", packageName, permission))
        if (exitCode == 0 && !output.contains("Error") && !output.contains("Exception")) return null
        return output.trim().take(MAX_ERROR_LENGTH).ifEmpty { "pm grant exited $exitCode" }
    }

    private fun run(command: List<String>): Pair<Int, String> = runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor() to output
    }.getOrElse { -1 to it.toString() }

    @Synchronized
    override fun destroy() {
        listeners.values.forEach { runCatching { it.stop() } }
        exitProcess(0)
    }

    // The public way to get one would use the app's name, which Android refuses from the shell user.
    private fun telephonyManager(subId: Int): TelephonyManager {
        prepareTelephony()
        return TelephonyManager::class.java
            .getDeclaredConstructor(Context::class.java, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .newInstance(context, subId)
    }

    /** Normal apps get this when they start. Shizuku's process may not, and it can only be set once. */
    @SuppressLint("PrivateApi", "BlockedPrivateApi")
    private fun prepareTelephony() {
        runCatching {
            val initializer = Class.forName("android.telephony.TelephonyFrameworkInitializer")
            val manager = Class.forName("android.os.TelephonyServiceManager")
            initializer.getMethod("setTelephonyServiceManager", manager)
                .invoke(null, manager.getDeclaredConstructor().newInstance())
        }
    }

    private inner class Listener(private val telephony: TelephonyManager) :
        TelephonyCallback(),
        TelephonyCallback.PhysicalChannelConfigListener,
        TelephonyCallback.PreciseDataConnectionStateListener {

        private var channels: List<RadioChannel> = emptyList()
        private val bearers = mutableMapOf<Pair<Int, Int>, BearerQos>()
        private val dataNotes = mutableMapOf<Pair<Int, Int>, String>()

        @SuppressLint("MissingPermission")
        fun start() = telephony.registerTelephonyCallback(executor, this)

        fun stop() = telephony.unregisterTelephonyCallback(this)

        @Synchronized
        fun details() = RadioDetails(channels, bearers.values.sortedBy { it.isIms }, dataNotes = dataNotes.values.toList())

        @Synchronized
        override fun onPhysicalChannelConfigChanged(configs: MutableList<PhysicalChannelConfig>) {
            channels = configs.mapNotNull(::channelOf)
        }

        @Synchronized
        override fun onPreciseDataConnectionStateChanged(state: PreciseDataConnectionState) {
            val connection = state.transportType to state.id
            if (state.state == TelephonyManager.DATA_DISCONNECTED) {
                bearers.remove(connection)
                dataNotes.remove(connection)
                return
            }
            dataNotes[connection] = noteOf(state)
            // Later updates can leave the class out, so keep the last one while the connection is up.
            bearerOf(state)?.let { bearers[connection] = it }
        }
    }

    private class ShellContext(base: Context) : ContextWrapper(base) {
        private val shellPackage = if (Process.myUid() == Process.ROOT_UID) "root" else "com.android.shell"

        override fun getPackageName() = shellPackage
        override fun getOpPackageName() = shellPackage
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(shellPackage).build()
    }

    companion object {
        /** Hidden in the public SDK as TelephonyManager.NETWORK_TYPE_LTE_CA. */
        private const val NETWORK_TYPE_LTE_CA = 19

        private const val MAX_ERROR_LENGTH = 300

        private val NR_ONLY_BANDS = setOf(77, 78, 79, 257, 258, 259, 260, 261)

        @Suppress("DEPRECATION")
        internal fun channelOf(config: PhysicalChannelConfig): RadioChannel? {
            val band = config.band.takeIf { it > 0 }
            val tech = when (config.networkType) {
                TelephonyManager.NETWORK_TYPE_NR -> NetworkTech.NR
                TelephonyManager.NETWORK_TYPE_LTE, NETWORK_TYPE_LTE_CA -> NetworkTech.LTE
                // Samsungs can leave the type out for a 5G carrier.
                TelephonyManager.NETWORK_TYPE_UNKNOWN -> if (band in NR_ONLY_BANDS) NetworkTech.NR else return null
                else -> return null
            }
            val channelNumber = config.downlinkChannelNumber.takeIf { it > 0 && it != Int.MAX_VALUE }
            return RadioChannel(
                tech = tech,
                isPrimary = config.connectionStatus == PhysicalChannelConfig.CONNECTION_PRIMARY_SERVING,
                bandNumber = band ?: bandAt(config.downlinkFrequencyKhz, tech).takeIf { channelNumber == null },
                widthKhz = config.cellBandwidthDownlinkKhz.takeIf { it > 0 && it != Int.MAX_VALUE },
                channelNumber = channelNumber
            )
        }

        private fun bandAt(frequencyKhz: Int, tech: NetworkTech): Int? {
            if (frequencyKhz <= 0 || frequencyKhz == Int.MAX_VALUE) return null
            val mhz = frequencyKhz / 1000.0
            return when (tech) {
                NetworkTech.NR -> RfBandLookup.inferNrBandFromFrequencyMhz(mhz)
                else -> RfBandLookup.inferLteBandFromFrequencyMhz(mhz)
            }?.number
        }

        private fun defaultQos(state: PreciseDataConnectionState): Any? =
            state.javaClass.getMethod("getDefaultQos").invoke(state)

        /** Tells a phone that sends no QCI apart from one where reading it failed. */
        internal fun noteOf(state: PreciseDataConnectionState): String {
            val types = state.apnSetting?.apnTypeBitmask
            val qos = runCatching { defaultQos(state) }
                .fold({ it?.javaClass?.simpleName ?: "not sent" }, { it.javaClass.simpleName })
            return "state ${state.state}, network ${state.networkType}, types ${types ?: "-"}, QoS $qos"
        }

        internal fun bearerOf(state: PreciseDataConnectionState): BearerQos? {
            val types = state.apnSetting?.apnTypeBitmask ?: return null
            val isIms = types and ApnSetting.TYPE_IMS != 0
            if (!isIms && types and ApnSetting.TYPE_DEFAULT != ApnSetting.TYPE_DEFAULT) return null
            val qos = runCatching { defaultQos(state) }.getOrNull() ?: return null
            val is5qi = qos.javaClass.simpleName == "NrQos"
            val value = runCatching {
                qos.javaClass.getMethod(if (is5qi) "get5Qi" else "getQci").invoke(qos) as Int
            }.getOrNull()?.takeIf { it > 0 } ?: return null
            return BearerQos(isIms, value, is5qi)
        }
    }
}
