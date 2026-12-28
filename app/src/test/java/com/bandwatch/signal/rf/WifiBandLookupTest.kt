package com.bandwatch.signal.rf

import com.bandwatch.signal.model.SignalQuality
import com.bandwatch.signal.model.WifiSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiBandLookupTest {

    @Test
    fun frequencyToChannelCovers24And5And6Ghz() {
        assertEquals(1, WifiBandLookup.frequencyToChannel(2412))
        assertEquals(6, WifiBandLookup.frequencyToChannel(2437))
        assertEquals(11, WifiBandLookup.frequencyToChannel(2462))
        assertEquals(14, WifiBandLookup.frequencyToChannel(2484))
        assertEquals(36, WifiBandLookup.frequencyToChannel(5180))
        assertEquals(52, WifiBandLookup.frequencyToChannel(5260))
        assertEquals(149, WifiBandLookup.frequencyToChannel(5745))
        assertEquals(2, WifiBandLookup.frequencyToChannel(5935))
        assertEquals(1, WifiBandLookup.frequencyToChannel(5955))
        assertEquals(37, WifiBandLookup.frequencyToChannel(6135))
        assertNull(WifiBandLookup.frequencyToChannel(null))
        assertNull(WifiBandLookup.frequencyToChannel(1000))
    }

    @Test
    fun bandAndGenerationLabelsDistinguishWifi6And6EAnd7() {
        assertEquals("2.4 GHz", WifiBandLookup.bandLabel(2437))
        assertEquals("5 GHz", WifiBandLookup.bandLabel(5260))
        assertEquals("6 GHz", WifiBandLookup.bandLabel(6135))
        assertEquals("Wi-Fi 6" to "ax", WifiBandLookup.standardLabels(WifiBandLookup.STANDARD_11AX, 5260))
        assertEquals("Wi-Fi 6E" to "ax", WifiBandLookup.standardLabels(WifiBandLookup.STANDARD_11AX, 6135))
        assertEquals("Wi-Fi 7" to "be", WifiBandLookup.standardLabels(WifiBandLookup.STANDARD_11BE, 6135))
        assertEquals("Wi-Fi 5" to "ac", WifiBandLookup.standardLabels(WifiBandLookup.STANDARD_11AC, 5180))
        assertEquals("Wi-Fi 4" to "n", WifiBandLookup.standardLabels(WifiBandLookup.STANDARD_11N, 2437))
    }

    @Test
    fun channelWidthAndSecurityLabelsFormatCleanly() {
        assertEquals(20 to "20 MHz", WifiBandLookup.channelWidthInfo(WifiBandLookup.WIDTH_20MHZ))
        assertEquals(80 to "80 MHz", WifiBandLookup.channelWidthInfo(WifiBandLookup.WIDTH_80MHZ))
        assertEquals(160 to "80+80 MHz", WifiBandLookup.channelWidthInfo(WifiBandLookup.WIDTH_80MHZ_PLUS_MHZ))
        assertEquals(320 to "320 MHz", WifiBandLookup.channelWidthInfo(WifiBandLookup.WIDTH_320MHZ))
        assertEquals("WPA3", WifiBandLookup.securityLabel(WifiBandLookup.SECURITY_SAE))
        assertEquals("WPA2", WifiBandLookup.securityLabel(WifiBandLookup.SECURITY_PSK))
        assertEquals("Open", WifiBandLookup.securityLabel(WifiBandLookup.SECURITY_OPEN))
    }

    @Test
    fun cleansSsidAndBssidPlaceholders() {
        assertEquals("HomeWiFi", WifiBandLookup.cleanSsid("\"HomeWiFi\""))
        assertEquals("Office-5G", WifiBandLookup.cleanSsid("  Office-5G "))
        assertNull(WifiBandLookup.cleanSsid("<unknown ssid>"))
        assertNull(WifiBandLookup.cleanSsid("\"<unknown ssid>\""))
        assertNull(WifiBandLookup.cleanSsid(""))
        assertNull(WifiBandLookup.cleanSsid("0x"))

        assertEquals("aa:bb:cc:dd:ee:ff", WifiBandLookup.cleanBssid("AA:BB:CC:DD:EE:FF"))
        assertNull(WifiBandLookup.cleanBssid("02:00:00:00:00:00"))
        assertNull(WifiBandLookup.cleanBssid("00:00:00:00:00:00"))
    }

    @Test
    fun calibratesWifiRssiBarsAndQuality() {
        assertEquals(4, WifiBandLookup.rssiBars(-51))
        assertEquals(3, WifiBandLookup.rssiBars(-62))
        assertEquals(2, WifiBandLookup.rssiBars(-72))
        assertEquals(1, WifiBandLookup.rssiBars(-82))
        assertEquals(0, WifiBandLookup.rssiBars(-90))
        assertEquals(SignalQuality.EXCELLENT, WifiBandLookup.rateRssi(-51))
        assertEquals(SignalQuality.GOOD, WifiBandLookup.rateRssi(-65))
        assertEquals(SignalQuality.FAIR, WifiBandLookup.rateRssi(-73))
        assertEquals(SignalQuality.POOR, WifiBandLookup.rateRssi(-84))
    }

    @Test
    fun wifiSnapshotFormatsSummaryLabels() {
        val snapshot = WifiSnapshot(
            ssid = "HomeWiFi",
            rssiDbm = -51,
            frequencyMhz = 5260,
            channel = 52,
            channelWidthMhz = 80,
            channelWidthLabel = "80 MHz",
            standardLabel = "Wi-Fi 6",
            phyLabel = "ax",
            linkSpeedMbps = 864
        )
        assertEquals("5 GHz · 80 MHz", snapshot.bandAndWidthLabel)
        assertEquals("864 Mbps (ax)", snapshot.speedLabel)
    }
}
