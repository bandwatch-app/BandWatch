package com.bandwatch.signal.rf

import android.telephony.TelephonyManager
import com.bandwatch.signal.data.TrafficProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class DataSessionTest {
    private fun resolve(
        state: Int,
        enabled: Boolean = true,
        dataSim: Boolean = true,
        wifi: Boolean = false,
        service: Boolean = true,
        internet: Boolean? = true
    ) = DataSession.resolve(state, enabled, dataSim, wifi, service, internet)

    @Test
    fun signalWithoutASessionIsInactive() {
        assertEquals(DataSession.INACTIVE, resolve(TelephonyManager.DATA_DISCONNECTED))
        assertEquals(DataSession.INACTIVE, resolve(TelephonyManager.DATA_CONNECTING))
        assertEquals(DataSession.PAUSED, resolve(TelephonyManager.DATA_SUSPENDED))
        assertEquals(DataSession.OFF, resolve(TelephonyManager.DATA_DISCONNECTED, enabled = false))
    }

    @Test
    fun aSessionWithoutInternetIsNotActive() {
        assertEquals(DataSession.ACTIVE, resolve(TelephonyManager.DATA_CONNECTED))
        assertEquals(DataSession.ACTIVE, resolve(TelephonyManager.DATA_CONNECTED, internet = null))
        assertEquals(DataSession.NO_INTERNET, resolve(TelephonyManager.DATA_CONNECTED, internet = false))
    }

    @Test
    fun noWarningWhenMobileDataIsNotExpected() {
        assertEquals(DataSession.UNKNOWN, resolve(TelephonyManager.DATA_DISCONNECTED, wifi = true))
        assertEquals(DataSession.UNKNOWN, resolve(TelephonyManager.DATA_DISCONNECTED, dataSim = false))
        assertEquals(DataSession.UNKNOWN, resolve(TelephonyManager.DATA_DISCONNECTED, service = false))
    }

    @Test
    fun trafficSpeedIsAnAverage() {
        assertEquals(TrafficProgress(50, 200), TrafficProgress.of(50_000_000, 2_000))
        assertEquals(TrafficProgress(0, 0), TrafficProgress.of(0, 0))
    }
}
