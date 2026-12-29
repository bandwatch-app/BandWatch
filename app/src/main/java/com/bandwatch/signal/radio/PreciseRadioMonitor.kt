package com.bandwatch.signal.radio

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.PhysicalChannelConfig
import android.telephony.PreciseDataConnectionState
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.telephony.data.ApnSetting
import androidx.annotation.RequiresApi
import com.bandwatch.signal.model.BearerQos
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.RadioChannel
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.rf.RfBandLookup
import java.util.concurrent.Executors

/** Per-subscription Android callbacks shared by the shell and root readers. */
@RequiresApi(Build.VERSION_CODES.S)
internal class PreciseRadioMonitor(private val telephony: PrivilegedTelephony) : AutoCloseable {

    constructor(context: Context) : this(PrivilegedTelephony(context))
    private val executor = Executors.newSingleThreadExecutor()
    private val listeners = mutableMapOf<Int, Listener>()

    @Synchronized
    fun readSubscriptions(subIds: IntArray): List<RadioDetails> {
        val removed = listeners.keys - subIds.toSet()
        removed.forEach { subId -> runCatching { listeners.remove(subId)?.stop() } }
        return subIds.map { subId ->
            runCatching {
                listeners.getOrPut(subId) { Listener(telephony.forSubscription(subId)).apply { start() } }.details()
            }.getOrElse { RadioDetails(error = it.toString()) }
        }
    }

    @Synchronized
    override fun close() {
        listeners.values.forEach { runCatching { it.stop() } }
        listeners.clear()
        executor.shutdownNow()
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

    companion object {
        /** Hidden in the public SDK as TelephonyManager.NETWORK_TYPE_LTE_CA. */
        private const val NETWORK_TYPE_LTE_CA = 19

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
