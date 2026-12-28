package com.bandwatch.signal.rf

import com.bandwatch.signal.model.SignalQuality

/**
 * IEEE 802.11 Wi-Fi band, channel, generation, channel width, and RSSI calibration helpers.
 */
object WifiBandLookup {

    // Mirrors android.net.wifi.ScanResult.WIFI_STANDARD_* constants so unit tests run cleanly across API levels.
    const val STANDARD_UNKNOWN = 0
    const val STANDARD_LEGACY = 1
    const val STANDARD_11N = 4
    const val STANDARD_11AC = 5
    const val STANDARD_11AX = 6
    const val STANDARD_11AD = 7
    const val STANDARD_11BE = 8

    // Mirrors android.net.wifi.ScanResult.CHANNEL_WIDTH_* constants.
    const val WIDTH_20MHZ = 0
    const val WIDTH_40MHZ = 1
    const val WIDTH_80MHZ = 2
    const val WIDTH_160MHZ = 3
    const val WIDTH_80MHZ_PLUS_MHZ = 4
    const val WIDTH_320MHZ = 5

    // Mirrors android.net.wifi.WifiInfo.SECURITY_TYPE_* constants (API 31+).
    const val SECURITY_OPEN = 0
    const val SECURITY_WEP = 1
    const val SECURITY_PSK = 2
    const val SECURITY_EAP = 3
    const val SECURITY_SAE = 4
    const val SECURITY_EAP_WPA3_ENTERPRISE_192_BIT = 5
    const val SECURITY_OWE = 6
    const val SECURITY_EAP_WPA3_ENTERPRISE = 9
    const val SECURITY_PASSPOINT_R1_R2 = 11
    const val SECURITY_PASSPOINT_R3 = 12

    private val PLACEHOLDER_BSSIDS = setOf("02:00:00:00:00:00", "00:00:00:00:00:00")

    /** Returns the IEEE 802.11 band label (2.4 GHz, 5 GHz, 6 GHz, or 60 GHz) for [freqMhz]. */
    fun bandLabel(freqMhz: Int?): String? = when (freqMhz) {
        null -> null
        in 2400..2500 -> "2.4 GHz"
        in 4900..5924 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        in 57000..71000 -> "60 GHz"
        else -> null
    }

    /** Converts a Wi-Fi center frequency in MHz to its IEEE 802.11 primary channel number. */
    fun frequencyToChannel(freqMhz: Int?): Int? {
        if (freqMhz == null) return null
        return when {
            freqMhz == 2484 -> 14
            freqMhz in 2412..2472 && (freqMhz - 2407) % 5 == 0 -> (freqMhz - 2407) / 5
            freqMhz in 5160..5885 && (freqMhz - 5000) % 5 == 0 -> (freqMhz - 5000) / 5
            freqMhz == 5935 -> 2
            freqMhz in 5955..7115 && (freqMhz - 5950) % 5 == 0 -> (freqMhz - 5950) / 5
            else -> null
        }
    }

    /** Returns (generation label, short PHY suffix), e.g. ("Wi-Fi 6", "ax") or ("Wi-Fi 6E", "ax"). */
    fun standardLabels(wifiStandard: Int, frequencyMhz: Int?): Pair<String, String?> = when (wifiStandard) {
        STANDARD_11BE -> "Wi-Fi 7" to "be"
        STANDARD_11AX -> (if (frequencyMhz != null && frequencyMhz >= 5925) "Wi-Fi 6E" else "Wi-Fi 6") to "ax"
        STANDARD_11AC -> "Wi-Fi 5" to "ac"
        STANDARD_11N -> "Wi-Fi 4" to "n"
        STANDARD_11AD -> "Wi-Fi 60G" to "ad"
        STANDARD_LEGACY -> "Wi-Fi" to if ((frequencyMhz ?: 0) >= 5000) "a" else "b/g"
        else -> "Wi-Fi" to null
    }

    /** Maps ScanResult.channelWidth to (MHz numeric value, display label). */
    fun channelWidthInfo(channelWidth: Int): Pair<Int, String>? = when (channelWidth) {
        WIDTH_20MHZ -> 20 to "20 MHz"
        WIDTH_40MHZ -> 40 to "40 MHz"
        WIDTH_80MHZ -> 80 to "80 MHz"
        WIDTH_160MHZ -> 160 to "160 MHz"
        WIDTH_80MHZ_PLUS_MHZ -> 160 to "80+80 MHz"
        WIDTH_320MHZ -> 320 to "320 MHz"
        else -> null
    }

    fun securityLabel(securityType: Int): String? = when (securityType) {
        SECURITY_OPEN -> "Open"
        SECURITY_WEP -> "WEP"
        SECURITY_PSK -> "WPA2"
        SECURITY_EAP -> "WPA2-EAP"
        SECURITY_SAE -> "WPA3"
        SECURITY_EAP_WPA3_ENTERPRISE, SECURITY_EAP_WPA3_ENTERPRISE_192_BIT -> "WPA3-EAP"
        SECURITY_OWE -> "OWE"
        SECURITY_PASSPOINT_R1_R2, SECURITY_PASSPOINT_R3 -> "Passpoint"
        else -> null
    }

    /** Strips quotes Android wraps around SSIDs and drops placeholder values like `<unknown ssid>`. */
    fun cleanSsid(rawSsid: String?): String? {
        val trimmed = rawSsid?.trim() ?: return null
        val unquoted = if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }.trim()
        if (unquoted.isEmpty() || unquoted.equals("<unknown ssid>", ignoreCase = true) || unquoted == "0x") {
            return null
        }
        return unquoted
    }

    /** Rejects Android's placeholder MAC addresses and normalizes valid BSSIDs to lowercase. */
    fun cleanBssid(rawBssid: String?): String? {
        val normalized = rawBssid?.trim()?.lowercase() ?: return null
        if (normalized.isEmpty() || normalized in PLACEHOLDER_BSSIDS) return null
        return normalized
    }

    /** Calibrated 0..4 signal bars for Wi-Fi RSSI (dBm). */
    fun rssiBars(rssiDbm: Int?): Int {
        if (rssiDbm == null) return 0
        return when {
            rssiDbm >= -55 -> 4
            rssiDbm >= -67 -> 3
            rssiDbm >= -75 -> 2
            rssiDbm >= -85 -> 1
            else -> 0
        }
    }

    fun rateRssi(rssiDbm: Int?): SignalQuality = when {
        rssiDbm == null -> SignalQuality.UNKNOWN
        rssiDbm >= -55 -> SignalQuality.EXCELLENT
        rssiDbm >= -67 -> SignalQuality.GOOD
        rssiDbm >= -75 -> SignalQuality.FAIR
        else -> SignalQuality.POOR
    }

    /** Normalized 0f..1f bar fraction for Wi-Fi RSSI (-95..-35 dBm). */
    fun rssiFraction(rssiDbm: Int?): Float {
        if (rssiDbm == null) return 0f
        return ((rssiDbm - (-95f)) / ((-35f) - (-95f))).coerceIn(0.06f, 1f)
    }
}
