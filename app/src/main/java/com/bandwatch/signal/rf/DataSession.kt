package com.bandwatch.signal.rf

import android.telephony.TelephonyManager

/** Whether mobile data works, which signal bars alone don't show. */
enum class DataSession(val warning: String? = null) {
    /** Not known, or not expected: another SIM has data, or Wi-Fi is in use. */
    UNKNOWN,
    ACTIVE,
    OFF("Mobile data is off"),
    PAUSED("Mobile data paused"),
    INACTIVE("Signal, but no data session"),
    NO_INTERNET("Data session up, but no internet");

    companion object {
        /** How long a problem must last before it shows. Handovers and SIM switches drop the session briefly. */
        const val SETTLE_MS = 4_000L

        /** @param hasInternet Android's own check of the mobile connection, or null before it has run. */
        fun resolve(
            dataState: Int,
            dataEnabled: Boolean,
            isDataSim: Boolean,
            onWifi: Boolean,
            hasService: Boolean,
            hasInternet: Boolean?
        ): DataSession = when {
            !isDataSim || !hasService -> UNKNOWN
            dataState == TelephonyManager.DATA_CONNECTED -> if (hasInternet == false) NO_INTERNET else ACTIVE
            onWifi -> UNKNOWN
            !dataEnabled -> OFF
            dataState == TelephonyManager.DATA_SUSPENDED -> PAUSED
            dataState == TelephonyManager.DATA_DISCONNECTED || dataState == TelephonyManager.DATA_CONNECTING -> INACTIVE
            else -> UNKNOWN
        }
    }
}
