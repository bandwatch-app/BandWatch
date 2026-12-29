package com.bandwatch.signal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.model.AppSettings
import com.bandwatch.signal.model.RadioDetails
import com.bandwatch.signal.root.RootRadioStatus
import com.bandwatch.signal.shizuku.ShizukuStatus
import com.bandwatch.signal.ui.theme.RfColors

/** One line of the Labs list: what a reading needs, and whether this phone gives it right now. */
internal data class LabsFeature(val name: String, val needs: String, val status: String, val works: Boolean)

/** [shizuku] is null on phones where Shizuku readings aren't supported. */
internal fun labsFeatures(
    details: Collection<RadioDetails>,
    shizuku: ShizukuStatus?,
    root: RootRadioStatus,
    hasSamsungMenus: Boolean
): List<LabsFeature> {
    val shizukuOn = shizuku == ShizukuStatus.CONNECTED
    val rootOn = root == RootRadioStatus.CONNECTED

    fun reading(name: String, needs: String, connected: Boolean, reported: Boolean) = LabsFeature(
        name = name,
        needs = needs,
        status = when {
            reported -> "Working now"
            connected -> "Not reported by this phone so far"
            else -> "Not connected"
        },
        works = reported
    )

    val shizukuOrRoot = if (shizuku == null) "Root" else "Shizuku or root"
    return buildList {
        add(LabsFeature("Main band, signal and 5G status", "Nothing extra", "Always on", true))
        add(
            reading(
                "Every band in use, with widths", shizukuOrRoot, shizukuOn || rootOn,
                details.any { it.channels.isNotEmpty() || it.modemChannels.isNotEmpty() }
            )
        )
        add(
            reading("QCI / 5QI for each SIM", shizukuOrRoot, shizukuOn || rootOn, details.any { it.hasQosClass })
        )
        add(reading("AMBR speed limits", "Root, few phones", rootOn, details.any { it.hasAmbr }))
        if (hasSamsungMenus) {
            add(
                LabsFeature(
                    "Samsung band menus in one tap", "Shizuku",
                    if (shizukuOn) "Ready" else "Not connected", shizukuOn
                )
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LabsSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RfColors.Surface,
        contentColor = RfColors.TextPrimary
    ) { content() }
}

@Composable
internal fun LabsContent(
    settings: AppSettings,
    features: List<LabsFeature>,
    shizukuStatus: ShizukuStatus?,
    onToggleShizuku: (Boolean) -> Unit,
    onAllowShizuku: () -> Unit,
    onGetShizuku: () -> Unit,
    rootStatus: RootRadioStatus,
    onToggleRootReadings: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Labs (experimental)", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        LabsNote("Optional extras for phones with Shizuku or root. BandWatch works without them.")

        features.forEach { LabsFeatureRow(it) }
        LabsNote("Band and QCI readings need Android 12 or newer. What you get depends on your phone and carrier.")

        HorizontalDivider(color = RfColors.Hairline)
        if (shizukuStatus != null) {
            ShizukuSetting(settings.shizukuEnabled, shizukuStatus, onToggleShizuku, onAllowShizuku, onGetShizuku)
        } else {
            LabsNote("Shizuku readings work only on Pixel and Samsung phones with Android 12 or newer.")
        }
        RootReadingsSetting(settings.rootReadingsEnabled, rootStatus, onToggleRootReadings)
    }
}

@Composable
private fun LabsFeatureRow(feature: LabsFeature) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(feature.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                feature.status,
                fontSize = 12.sp,
                color = if (feature.works) RfColors.SaBright else RfColors.TextMuted
            )
        }
        Text(feature.needs, fontSize = 12.sp, color = RfColors.TextSecondary)
    }
}

@Composable
private fun LabsNote(text: String) {
    Text(text, fontSize = 12.sp, lineHeight = 16.sp, color = RfColors.TextSecondary)
}
