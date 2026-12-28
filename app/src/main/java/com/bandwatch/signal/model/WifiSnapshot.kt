package com.bandwatch.signal.model

import com.bandwatch.signal.rf.WifiBandLookup

/** Live Wi-Fi radio and network stats, present only while connected to Wi-Fi. */
data class WifiSnapshot(
    val ssid: String? = null,
    val bssid: String? = null,
    val rssiDbm: Int? = null,
    val frequencyMhz: Int? = null,
    val channel: Int? = null,
    val channelWidthMhz: Int? = null,
    val channelWidthLabel: String? = null,
    val standardLabel: String = "Wi-Fi",
    val phyLabel: String? = null,
    val linkSpeedMbps: Int? = null,
    val txLinkSpeedMbps: Int? = null,
    val rxLinkSpeedMbps: Int? = null,
    val ipAddress: String? = null,
    val gatewayAddress: String? = null,
    val securityLabel: String? = null,
    val mloLinkCount: Int = 0
) {
    val bandLabel: String?
        get() = WifiBandLookup.bandLabel(frequencyMhz)

    /** Example: "864 Mbps (ax)", or "864 Mbps" when the PHY standard isn't reported. */
    val speedLabel: String?
        get() {
            val speed = linkSpeedMbps ?: txLinkSpeedMbps ?: rxLinkSpeedMbps ?: return null
            val phy = phyLabel?.let { " ($it)" }.orEmpty()
            return "$speed Mbps$phy"
        }

    /** Example: "5 GHz · 80 MHz", or "6 GHz". */
    val bandAndWidthLabel: String?
        get() = listOfNotNull(bandLabel, channelWidthLabel).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
