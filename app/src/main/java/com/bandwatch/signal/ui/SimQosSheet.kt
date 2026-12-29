package com.bandwatch.signal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.model.SimSlotInfo
import com.bandwatch.signal.ui.theme.RfColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SimQosSheet(
    slots: List<SimSlotInfo>,
    detailsBySubscription: Map<Int, RadioDetails>,
    onDismiss: () -> Unit
) {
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
                        val contexts = details?.modemQos.orEmpty()
                        if (bearers.isEmpty() && contexts.isEmpty()) {
                            QosText("QCI / 5QI not reported")
                        } else {
                            bearers.forEach {
                                val connection = if (it.isIms) "IMS" else "Mobile data"
                                val type = if (it.is5qi) "5QI" else "QCI"
                                QosText("$connection · $type ${it.value}")
                            }
                        }
                        contexts.forEach { context ->
                            val type = if (context.is5qi) "5QI" else "QCI"
                            val qosClass = if (context.qosClass == 0) "network-selected" else context.qosClass.toString()
                            QosText("Context ${context.contextId} · $type $qosClass")
                            val rates = listOfNotNull(
                                context.downlinkAmbrKbps?.let { "DL $it kbps" },
                                context.uplinkAmbrKbps?.let { "UL $it kbps" }
                            )
                            if (rates.isNotEmpty()) {
                                val ambr = if (context.is5qi) "Session AMBR" else "APN AMBR"
                                QosText("$ambr · ${rates.joinToString(" · ")}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QosText(text: String) {
    Text(text, fontSize = 13.sp, color = RfColors.TextSecondary)
}
