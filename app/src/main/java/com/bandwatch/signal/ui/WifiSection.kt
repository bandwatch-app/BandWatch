package com.bandwatch.signal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.R
import com.bandwatch.signal.model.WifiSnapshot
import com.bandwatch.signal.rf.WifiBandLookup
import com.bandwatch.signal.ui.theme.RfColors

/**
 * Minimalist AMOLED Wi-Fi telemetry block styled to match the cellular carrier sections.
 * Shown only while connected to Wi-Fi. Privacy Mode omits SSID, BSSID, IP, and gateway.
 */
@Composable
internal fun MinimalWifiSection(
    wifi: WifiSnapshot,
    privacyMode: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val rssi = wifi.rssiDbm
    val quality = WifiBandLookup.rateRssi(rssi)
    val rssiColor = qualityColor(quality)
    val barCount = WifiBandLookup.rssiBars(rssi)
    val fraction = WifiBandLookup.rssiFraction(rssi)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .padding(vertical = 10.dp)
    ) {
        // Row 1: Wi-Fi generation + band/width + SSID/speed on left | Calibrated bars + RSSI on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_wifi),
                        contentDescription = null,
                        tint = RfColors.NsaCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = wifi.standardLabel,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                    val bandTag = buildString {
                        wifi.bandAndWidthLabel?.let { append(it) }
                        if (wifi.mloLinkCount > 1) {
                            if (isNotEmpty()) append(" · ")
                            append("MLO")
                        }
                    }
                    if (bandTag.isNotEmpty()) {
                        Text(
                            text = bandTag,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.NsaCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val visibleSsid = if (privacyMode) null else wifi.ssid
                val subtitle = buildAnnotatedString {
                    if (visibleSsid != null) {
                        withStyle(SpanStyle(color = RfColors.TextPrimary, fontWeight = FontWeight.Medium)) {
                            append(visibleSsid)
                        }
                        wifi.speedLabel?.let { speed ->
                            withStyle(SpanStyle(color = RfColors.TextMuted)) { append(" · ") }
                            withStyle(SpanStyle(color = RfColors.TextSecondary)) { append(speed) }
                        }
                    } else {
                        withStyle(SpanStyle(color = RfColors.TextSecondary)) {
                            append(wifi.speedLabel ?: "Connected")
                        }
                    }
                }
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SignalBarsIndicator(level = barCount, color = rssiColor)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = rssi?.toString() ?: "--",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (rssi != null) rssiColor else RfColors.TextMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "dBm",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Row 2: Matching razor-thin gradient signal bar
        GradientSignalBar(fraction = fraction)

        Spacer(modifier = Modifier.height(7.dp))

        // Row 3: Channel / Frequency / IP (hidden in Privacy Mode) + Details toggle
        val summaryPairs = buildList {
            wifi.channel?.let { add("Ch" to it.toString()) }
            wifi.frequencyMhz?.let { add("" to "$it MHz") }
            if (!privacyMode && wifi.ipAddress != null) {
                add("IP" to wifi.ipAddress)
            } else if (wifi.securityLabel != null) {
                add("" to wifi.securityLabel)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (summaryPairs.isNotEmpty()) {
                    InlineTelemetryLine(pairs = summaryPairs)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (expanded) "Less" else "Details",
                    fontSize = 10.sp,
                    lineHeight = 17.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Toggle Wi-Fi details",
                    tint = RfColors.TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            WifiDrillDownDrawer(wifi = wifi, privacyMode = privacyMode)
        }
    }
}

@Composable
private fun WifiDrillDownDrawer(
    wifi: WifiSnapshot,
    privacyMode: Boolean
) {
    val speedPairs = buildList {
        wifi.txLinkSpeedMbps?.let { add("TX" to "$it Mbps") }
        wifi.rxLinkSpeedMbps?.let { add("RX" to "$it Mbps") }
        if (isEmpty()) {
            wifi.linkSpeedMbps?.let { add("Link" to "$it Mbps") }
        }
        wifi.phyLabel?.let { add("PHY" to "802.11$it") }
        if (wifi.mloLinkCount > 1) {
            add("MLO" to "${wifi.mloLinkCount} links")
        }
    }

    val radioPairs = buildList {
        wifi.bandLabel?.let { add("Band" to it) }
        wifi.channelWidthLabel?.let { add("Width" to it) }
        wifi.securityLabel?.let { add("Sec" to it) }
    }

    val networkPairs = if (privacyMode) {
        emptyList()
    } else {
        buildList {
            wifi.ipAddress?.let { add("IP" to it) }
            wifi.gatewayAddress?.let { add("GW" to it) }
        }
    }

    val bssidPairs = if (privacyMode || wifi.bssid == null) {
        emptyList()
    } else {
        listOf("BSSID" to wifi.bssid)
    }

    val rows = listOf(speedPairs, radioPairs, networkPairs, bssidPairs).filter { it.isNotEmpty() }
    if (rows.isEmpty()) return

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        color = RfColors.Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            rows.forEach { pairs -> InlineTelemetryLine(pairs = pairs) }
        }
    }
}
