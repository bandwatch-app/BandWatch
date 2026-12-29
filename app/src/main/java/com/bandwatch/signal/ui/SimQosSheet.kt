package com.bandwatch.signal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.model.SimSlotInfo
import com.bandwatch.signal.shizuku.ModemQosReading
import com.bandwatch.signal.shizuku.ShizukuStatus
import com.bandwatch.signal.ui.theme.RfColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SimQosSheet(
    slots: List<SimSlotInfo>,
    detailsBySubscription: Map<Int, RadioDetails>,
    status: ShizukuStatus?,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onEnable: () -> Unit,
    onAllow: () -> Unit,
    onSetUp: () -> Unit,
    onReadModemQos: (suspend (String) -> ModemQosReading)?
) {
    val ports = remember(slots.map { it.slotIndex to it.subscriptionId }) { mutableStateMapOf<Int, String>() }
    val slotIndices = (listOf(0, 1) + slots.map { it.slotIndex }.filter { it >= 0 }).sorted().distinct()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RfColors.Surface,
        contentColor = RfColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("SIM QoS", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            when {
                status == null -> QosText("SIM QoS through Shizuku is available on supported Pixels and Samsungs running Android 12 or newer.")
                !enabled -> TextButton(onClick = onEnable) { Text("Enable Shizuku readings") }
                status == ShizukuStatus.NOT_RUNNING -> {
                    QosText(status.label)
                    TextButton(onClick = onSetUp) { Text("Set up Shizuku") }
                }
                status == ShizukuStatus.NEEDS_PERMISSION ->
                    TextButton(onClick = onAllow) { Text("Allow BandWatch to use Shizuku") }
                status != ShizukuStatus.CONNECTED -> QosText(status.label)
            }
            if (onReadModemQos != null) {
                QosText("For AMBR, enter the dedicated AT port for each SIM. Each port must already be configured for that SIM.")
            }
            slotIndices.forEach { slotIndex ->
                val slot = slots.firstOrNull { it.slotIndex == slotIndex }
                key(slotIndex, slot?.subscriptionId) {
                    HorizontalDivider(color = RfColors.Hairline)
                    Text(
                        text = "SIM ${slotIndex + 1}" + if (slot?.isDefaultData == true) " · Data" else "",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (slot == null) {
                        QosText("No active subscription")
                    } else {
                        QosText(slot.carrierName)
                        val details = detailsBySubscription[slot.subscriptionId]
                        val bearers = details?.bearers.orEmpty().distinct()
                        if (bearers.isEmpty()) {
                            QosText(when {
                                !enabled || status != ShizukuStatus.CONNECTED -> "QCI / 5QI unavailable"
                                details == null -> "Waiting for QCI / 5QI…"
                                details.error != null -> "Could not read QCI / 5QI"
                                else -> "QCI / 5QI not reported"
                            })
                        } else {
                            bearers.forEach {
                                val connection = if (it.isIms) "IMS" else "Mobile data"
                                val type = if (it.is5qi) "5QI" else "QCI"
                                QosText("$connection · $type ${it.value}")
                            }
                        }
                        if (onReadModemQos == null) {
                            QosText("AMBR requires rooted Shizuku and a compatible modem AT port.")
                        } else {
                            val port = ports[slotIndex].orEmpty()
                            ModemQosControls(
                                port = port,
                                onPortChange = { ports[slotIndex] = it },
                                portInUse = port.isNotBlank() && ports.any {
                                    it.key != slotIndex && it.value.trim() == port.trim()
                                },
                                onRead = onReadModemQos
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModemQosControls(
    port: String,
    onPortChange: (String) -> Unit,
    portInUse: Boolean,
    onRead: suspend (String) -> ModemQosReading
) {
    var reading by remember(port, portInUse) { mutableStateOf<ModemQosReading?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = port,
        onValueChange = onPortChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Modem AT port") },
        placeholder = { Text("/dev/wwan0at0") },
        singleLine = true,
        enabled = !loading,
        isError = portInUse,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
    )
    if (portInUse) QosText("Use a different dedicated port for each SIM.")
    TextButton(
        enabled = !loading && !portInUse && port.isNotBlank(),
        onClick = {
            loading = true
            reading = null
            scope.launch {
                try {
                    reading = onRead(port.trim())
                } finally {
                    loading = false
                }
            }
        }
    ) { Text(if (loading) "Reading modem…" else "Read modem QoS") }
    reading?.let { result ->
        when {
            result.error != null -> QosText(result.error)
            result.contexts.isEmpty() -> QosText("The modem returned no active QoS contexts.")
            else -> result.contexts.forEach { context ->
                val type = if (context.is5qi) "5QI" else "QCI"
                val qosClass = if (context.qosClass == 0) "network-selected" else context.qosClass.toString()
                QosText("Context ${context.contextId} · $type $qosClass")
                val ambr = if (context.is5qi) "Session AMBR" else "APN AMBR"
                val dl = context.downlinkAmbrKbps?.let { "$it kbps" } ?: "Unavailable"
                val ul = context.uplinkAmbrKbps?.let { "$it kbps" } ?: "Unavailable"
                QosText("$ambr · DL $dl · UL $ul")
            }
        }
    }
}

@Composable
private fun QosText(text: String) {
    Text(text, fontSize = 13.sp, color = RfColors.TextSecondary)
}
