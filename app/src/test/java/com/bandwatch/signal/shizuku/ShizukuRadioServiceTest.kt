package com.bandwatch.signal.shizuku

import android.app.Application
import android.telephony.PhysicalChannelConfig
import android.telephony.PreciseDataConnectionState
import android.telephony.TelephonyManager
import android.telephony.data.ApnSetting
import com.bandwatch.signal.model.BearerQos
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.ModemQosContext
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.RadioChannel
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.model.withRadioDetails
import com.bandwatch.signal.rf.RfBandLookup
import com.bandwatch.signal.radio.PreciseRadioMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31, 35], application = Application::class)
class ShizukuRadioServiceTest {

    private val lte = CellSnapshot(
        tech = NetworkTech.LTE,
        role = CellConnectionRole.PRIMARY_SERVING,
        isRegistered = true,
        band = RfBandLookup.resolveLte(1100).first,
        channelNumber = 1100
    )

    @Test
    fun detailsSurviveTheTripBetweenProcesses() {
        val details = RadioDetails(
            channels = listOf(
                RadioChannel(NetworkTech.LTE, true, 2, 5_000, 1100),
                RadioChannel(NetworkTech.NR, false, 77, null, null)
            ),
            bearers = listOf(BearerQos(false, 9, true), BearerQos(true, 5, false)),
            error = "SecurityException: \"no\"",
            dataNotes = listOf("state 2, QoS not sent"),
            modemChannels = listOf(RadioChannel(NetworkTech.LTE, true, 2, 5_000, 1100)),
            modemQos = listOf(ModemQosContext(1, false, 8, 100_000, null))
        )
        assertEquals(details, RadioDetails.fromJson(details.toJson()))
        assertEquals(RadioDetails(), RadioDetails.fromJson(RadioDetails().toJson()))
    }

    @Test
    fun serviceRegistersAndAnswers() {
        val service = ShizukuRadioService(RuntimeEnvironment.getApplication())
        val details = service.readSubscriptions(intArrayOf(1, 2)).map(RadioDetails::fromJson)
        assertEquals(listOf(RadioDetails(), RadioDetails()), details)
        assertTrue(service.readSubscriptions(intArrayOf()).isEmpty())
    }

    @Test
    fun grantsOnlyTheMenuPermission() {
        val service = ShizukuRadioService(RuntimeEnvironment.getApplication())
        assertEquals(
            "Not allowed to grant android.permission.READ_SMS",
            service.grantPermission("com.bandwatch.signal", "android.permission.READ_SMS")
        )
    }

    @Test
    fun readsAndroidChannels() {
        fun config(type: Int, status: Int, vararg more: Pair<String, Any?>) = build<PhysicalChannelConfig>(
            "android.telephony.PhysicalChannelConfig",
            "setNetworkType" to type,
            "setCellConnectionStatus" to status,
            *more
        )
        assertEquals(
            RadioChannel(NetworkTech.LTE, true, 66, 20_000, 67_036),
            PreciseRadioMonitor.channelOf(
                config(
                    TelephonyManager.NETWORK_TYPE_LTE,
                    1,
                    "setBand" to 66,
                    "setCellBandwidthDownlinkKhz" to 20_000,
                    "setDownlinkChannelNumber" to 67_036
                )
            )
        )
        assertEquals(
            RadioChannel(NetworkTech.NR, false, 77, null, null),
            PreciseRadioMonitor.channelOf(config(TelephonyManager.NETWORK_TYPE_NR, 2, "setBand" to 77))
        )
        assertNull(PreciseRadioMonitor.channelOf(config(TelephonyManager.NETWORK_TYPE_GSM, 1)))
        // Samsungs can leave out the network type.
        assertEquals(
            RadioChannel(NetworkTech.NR, false, 77, null, null),
            PreciseRadioMonitor.channelOf(config(TelephonyManager.NETWORK_TYPE_UNKNOWN, 2, "setBand" to 77))
        )
        assertNull(PreciseRadioMonitor.channelOf(config(TelephonyManager.NETWORK_TYPE_UNKNOWN, 2, "setBand" to 2)))
    }

    // Android 12 has the same getters, but its classes can only be made from a modem message.
    @Test
    @Config(sdk = [35])
    fun readsQciFromAndroidsHiddenClasses() {
        fun state(types: Int, qos: Any?) = build<PreciseDataConnectionState>(
            "android.telephony.PreciseDataConnectionState",
            "setApnSetting" to ApnSetting.Builder().setApnName("example").setEntryName("example")
                .setApnTypeBitmask(types).build(),
            "setDefaultQos" to qos
        )
        val internet = ApnSetting.TYPE_DEFAULT or ApnSetting.TYPE_MMS
        assertEquals(BearerQos(false, 8, false), PreciseRadioMonitor.bearerOf(state(internet, qos("EpsQos", 8))))
        assertEquals(BearerQos(true, 5, false), PreciseRadioMonitor.bearerOf(state(ApnSetting.TYPE_IMS, qos("EpsQos", 5))))
        assertEquals(BearerQos(false, 9, true), PreciseRadioMonitor.bearerOf(state(internet, qos("NrQos", 9, 1, 0))))
        assertNull(PreciseRadioMonitor.bearerOf(state(internet, null)))
        assertTrue(PreciseRadioMonitor.noteOf(state(internet, null)).endsWith("QoS not sent"))
        assertTrue(PreciseRadioMonitor.noteOf(state(internet, qos("EpsQos", 8))).endsWith("QoS EpsQos"))
        assertNull(PreciseRadioMonitor.bearerOf(state(ApnSetting.TYPE_MMS, qos("EpsQos", 8))))
    }

    /** Hidden from the SDK: EpsQos(downlink, uplink, qci) and NrQos(downlink, uplink, qfi, 5qi, window). */
    private fun qos(name: String, vararg values: Int): Any {
        val constructor = Class.forName("android.telephony.data.$name").constructors.single { it.parameterCount > 1 }
        val numbers = if (name == "NrQos") listOf(values[1], values[0], values[2]) else values.toList()
        return constructor.newInstance(null, null, *numbers.toTypedArray())
    }

    /** Runs a builder that is hidden from the SDK. */
    private inline fun <reified T> build(type: String, vararg calls: Pair<String, Any?>): T {
        val builderClass = Class.forName("$type\$Builder")
        val builder = builderClass.getDeclaredConstructor().newInstance()
        calls.forEach { (name, value) -> builderClass.methods.first { it.name == name }.invoke(builder, value) }
        return builderClass.getMethod("build").invoke(builder) as T
    }

    @Test
    fun carriersOnOneBandKeepTheirOwnWidths() {
        val snapshot = CellularSnapshot(mode = ConnectionMode.LTE_ADV, primaryCell = lte)
        val channels = listOf(
            RadioChannel(NetworkTech.LTE, true, 2, 5_000, null),
            RadioChannel(NetworkTech.LTE, false, 2, 10_000, null),
            RadioChannel(NetworkTech.LTE, false, 48, 20_000, null)
        )
        val result = snapshot.withRadioDetails(RadioDetails(channels))
        assertEquals(5_000, result.primaryCell?.bandwidthKhz)
        assertEquals(listOf(5_000, 10_000, 20_000), result.carrierBandwidthsKhz)
        // Without a width for each carrier, the total would be wrong.
        val partial = snapshot.copy(carrierBandwidthsKhz = listOf(1))
            .withRadioDetails(RadioDetails(channels + RadioChannel(NetworkTech.LTE, false, 66, null, null)))
        assertEquals(listOf(1), partial.carrierBandwidthsKhz)
    }

    @Test
    fun blankMainCarrierIsFilledIn() {
        val snapshot = CellularSnapshot(mode = ConnectionMode.LTE_ADV, primaryCell = lte.copy(bandwidthKhz = 15_000))
        val result = snapshot.withRadioDetails(
            RadioDetails(
                listOf(
                    RadioChannel(NetworkTech.LTE, true, null, null, null),
                    RadioChannel(NetworkTech.LTE, false, 66, null, null)
                )
            )
        )
        assertEquals(RadioChannel(NetworkTech.LTE, true, 2, 15_000, 1100), result.channels.first())
        assertFalse(result.hasEveryWidth)
    }

    @Test
    fun blankNrCarrierIsNamedWhenThereIsOnlyOne() {
        val nr = CellSnapshot(
            tech = NetworkTech.NR,
            role = CellConnectionRole.SECONDARY_SERVING,
            isRegistered = false,
            band = RfBandLookup.resolveNr(656_000).first,
            channelNumber = 656_000
        )
        val snapshot = CellularSnapshot(mode = ConnectionMode.NR_NSA, primaryCell = lte, secondaryCells = listOf(nr))
        val blank = RadioChannel(NetworkTech.NR, false, null, null, null)
        assertEquals(
            listOf(RadioChannel(NetworkTech.NR, false, 77, null, 656_000)),
            snapshot.withRadioDetails(RadioDetails(listOf(blank))).channels
        )
        // With two, there is no telling which one the cell is.
        assertEquals(listOf(blank, blank), snapshot.withRadioDetails(RadioDetails(listOf(blank, blank))).channels)
    }

    @Test
    fun hiddenNrBandIsFilledIn() {
        val hidden = CellularSnapshot(mode = ConnectionMode.NR_NSA, primaryCell = lte, modemHidNrCellInNsa = true)
        val result = hidden.withRadioDetails(
            RadioDetails(listOf(RadioChannel(NetworkTech.NR, false, 77, 80_000, 662_666)))
        )
        assertFalse(result.modemHidNrCellInNsa)
        assertEquals("n77", result.secondaryCell?.bandSummary)
        assertEquals(80_000, result.secondaryCell?.bandwidthKhz)
        assertSame(hidden, hidden.withRadioDetails(null))
        assertEquals(true, hidden.withRadioDetails(RadioDetails()).modemHidNrCellInNsa)
    }
}
