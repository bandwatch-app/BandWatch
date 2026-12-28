package com.bandwatch.signal.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.MloLink
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.bandwatch.signal.model.WifiSnapshot
import com.bandwatch.signal.rf.WifiBandLookup
import java.net.Inet4Address
import java.net.Inet6Address

/**
 * Tracks live Wi-Fi connection stats (standard, band, channel, width, RSSI, link speed, IP)
 * using Android's NetworkCallback plus passive WifiManager reads. Returns null when disconnected.
 */
class WifiMonitor(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var wifiNetwork: Network? = null

    @Volatile
    private var callbackWifiInfo: WifiInfo? = null

    @Volatile
    private var latestLinkProperties: LinkProperties? = null

    @Synchronized
    fun start(onChange: () -> Unit) {
        if (callback != null) return
        val cb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) = handleAvailable(network, onChange)
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                    handleCapabilities(network, capabilities, onChange)
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                    handleLinkProperties(network, linkProperties, onChange)
                override fun onLost(network: Network) = handleLost(network, onChange)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = handleAvailable(network, onChange)
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                    handleCapabilities(network, capabilities, onChange)
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                    handleLinkProperties(network, linkProperties, onChange)
                override fun onLost(network: Network) = handleLost(network, onChange)
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, cb)
            callback = cb
        }
    }

    @Synchronized
    fun stop() {
        callback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
        callback = null
        wifiNetwork = null
        callbackWifiInfo = null
        latestLinkProperties = null
    }

    private fun handleAvailable(network: Network, onChange: () -> Unit) {
        wifiNetwork = network
        runCatching { connectivityManager.getLinkProperties(network) }
            .getOrNull()
            ?.let { latestLinkProperties = it }
        onChange()
    }

    private fun handleCapabilities(
        network: Network,
        capabilities: NetworkCapabilities,
        onChange: () -> Unit
    ) {
        wifiNetwork = network
        (capabilities.transportInfo as? WifiInfo)?.let { callbackWifiInfo = it }
        onChange()
    }

    private fun handleLinkProperties(
        network: Network,
        linkProperties: LinkProperties,
        onChange: () -> Unit
    ) {
        wifiNetwork = network
        latestLinkProperties = linkProperties
        onChange()
    }

    private fun handleLost(network: Network, onChange: () -> Unit) {
        if (network == wifiNetwork) {
            wifiNetwork = null
            callbackWifiInfo = null
            latestLinkProperties = null
            onChange()
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun readCurrent(): WifiSnapshot? {
        val connectedNet = resolveWifiNetwork() ?: return null
        val cbInfo = callbackWifiInfo
        val polledInfo = runCatching { wifiManager?.connectionInfo }.getOrNull()
        if (cbInfo == null && polledInfo == null) return null

        val ssid = WifiBandLookup.cleanSsid(cbInfo?.ssid) ?: WifiBandLookup.cleanSsid(polledInfo?.ssid)
        val bssid = WifiBandLookup.cleanBssid(cbInfo?.bssid) ?: WifiBandLookup.cleanBssid(polledInfo?.bssid)
        val rssi = validRssi(polledInfo?.rssi) ?: validRssi(cbInfo?.rssi)
        val freq = validFrequency(polledInfo?.frequency) ?: validFrequency(cbInfo?.frequency)
        val linkSpeed = validSpeed(polledInfo?.linkSpeed) ?: validSpeed(cbInfo?.linkSpeed)
        val txSpeed = validSpeed(polledInfo?.txLinkSpeedMbps) ?: validSpeed(cbInfo?.txLinkSpeedMbps)
        val rxSpeed = validSpeed(polledInfo?.rxLinkSpeedMbps) ?: validSpeed(cbInfo?.rxLinkSpeedMbps)

        val rawStandard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            polledInfo?.wifiStandard?.takeIf { it != WifiBandLookup.STANDARD_UNKNOWN }
                ?: cbInfo?.wifiStandard
                ?: WifiBandLookup.STANDARD_UNKNOWN
        } else {
            WifiBandLookup.STANDARD_UNKNOWN
        }
        val (standardLabel, phyLabel) = WifiBandLookup.standardLabels(rawStandard, freq)

        val securityLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sec = polledInfo?.currentSecurityType?.takeIf { it != WifiInfo.SECURITY_TYPE_UNKNOWN }
                ?: cbInfo?.currentSecurityType
                ?: WifiInfo.SECURITY_TYPE_UNKNOWN
            WifiBandLookup.securityLabel(sec)
        } else {
            null
        }

        val mloLinkCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val links = (polledInfo ?: cbInfo)?.associatedMloLinks.orEmpty()
                links.count {
                    it.state == MloLink.MLO_LINK_STATE_ACTIVE || it.state == MloLink.MLO_LINK_STATE_IDLE
                }
            }.getOrDefault(0)
        } else {
            0
        }

        val scanResults = runCatching { wifiManager?.scanResults.orEmpty() }.getOrDefault(emptyList())
        val widthInfo = matchChannelWidth(scanResults, bssid, ssid, freq)

        val linkProps = latestLinkProperties
            ?: runCatching { connectivityManager.getLinkProperties(connectedNet) }.getOrNull()
        val (ipAddress, gatewayAddress) = extractAddresses(linkProps)

        return WifiSnapshot(
            ssid = ssid,
            bssid = bssid,
            rssiDbm = rssi,
            frequencyMhz = freq,
            channel = WifiBandLookup.frequencyToChannel(freq),
            channelWidthMhz = widthInfo?.first,
            channelWidthLabel = widthInfo?.second,
            standardLabel = standardLabel,
            phyLabel = phyLabel,
            linkSpeedMbps = linkSpeed,
            txLinkSpeedMbps = txSpeed,
            rxLinkSpeedMbps = rxSpeed,
            ipAddress = ipAddress,
            gatewayAddress = gatewayAddress,
            securityLabel = securityLabel,
            mloLinkCount = mloLinkCount
        )
    }

    private fun resolveWifiNetwork(): Network? {
        val tracked = wifiNetwork
        if (tracked != null) {
            val caps = runCatching { connectivityManager.getNetworkCapabilities(tracked) }.getOrNull()
            if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return tracked
            }
        }
        val active = runCatching { connectivityManager.activeNetwork }.getOrNull() ?: return null
        val caps = runCatching { connectivityManager.getNetworkCapabilities(active) }.getOrNull() ?: return null
        return active.takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
    }

    companion object {
        private fun validRssi(rssi: Int?): Int? = rssi?.takeIf { it in -126..-1 }
        private fun validFrequency(freq: Int?): Int? = freq?.takeIf { it in 2400..71000 }
        private fun validSpeed(speed: Int?): Int? = speed?.takeIf { it > 0 && it != WifiInfo.LINK_SPEED_UNKNOWN }

        @Suppress("DEPRECATION")
        internal fun matchChannelWidth(
            scanResults: List<ScanResult>,
            bssid: String?,
            ssid: String?,
            frequencyMhz: Int?
        ): Pair<Int, String>? {
            if (scanResults.isEmpty()) return null
            val byBssid = bssid?.let { target ->
                scanResults.firstOrNull { WifiBandLookup.cleanBssid(it.BSSID) == target }
            }
            val matched = byBssid ?: if (ssid != null && frequencyMhz != null) {
                scanResults.firstOrNull { sr ->
                    val srSsid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        WifiBandLookup.cleanSsid(sr.wifiSsid?.toString()) ?: WifiBandLookup.cleanSsid(sr.SSID)
                    } else {
                        WifiBandLookup.cleanSsid(sr.SSID)
                    }
                    srSsid == ssid && sr.frequency == frequencyMhz
                }
            } else {
                null
            }
            return matched?.let { WifiBandLookup.channelWidthInfo(it.channelWidth) }
        }

        internal fun extractAddresses(linkProperties: LinkProperties?): Pair<String?, String?> {
            if (linkProperties == null) return null to null
            val addresses = linkProperties.linkAddresses.mapNotNull { it.address }
            val ipv4 = addresses.filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
            val ipv6 = if (ipv4 == null) {
                addresses.filterIsInstance<Inet6Address>()
                    .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    ?.hostAddress
            } else {
                null
            }
            val gateway = linkProperties.routes
                .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                ?.gateway
                ?.hostAddress
            return (ipv4 ?: ipv6) to gateway
        }
    }
}
