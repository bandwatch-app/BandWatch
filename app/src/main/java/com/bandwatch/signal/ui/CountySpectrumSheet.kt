package com.bandwatch.signal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.data.CarrierSpectrum
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.SpectrumRow
import com.bandwatch.signal.data.SpectrumTier
import com.bandwatch.signal.data.TxSpectrumDataset
import com.bandwatch.signal.data.TxSpectrumRepository
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.rf.NetworkOwner
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.ui.theme.networkColor
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CountySpectrumSheet(
    state: FccSpectrumUiState,
    snapshot: CellularSnapshot,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSelectCounty: (UsCountyEntry) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RfColors.Background,
        contentColor = RfColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            CountySpectrumContent(state, snapshot, onRefresh, onSelectCounty)
        }
    }
}

/** The carrier the phone is on, in one county. Other carriers and the state map open only on request. */
@Composable
internal fun CountySpectrumContent(
    state: FccSpectrumUiState,
    snapshot: CellularSnapshot,
    onRefresh: () -> Unit,
    onSelectCounty: (UsCountyEntry) -> Unit
) {
    val owner = snapshot.networkOwner
    if (NetworkOwner.isForeign(snapshot.plmn)) {
        SpectrumNotice(
            title = "US-only feature",
            message = "You're on ${snapshot.carrierLine}, which isn't a US network. County Spectrum uses US license " +
                "records from the FCC, so it works only on US networks."
        )
        return
    }
    if (owner == null) {
        SpectrumNotice(
            title = "County Spectrum",
            message = if (snapshot.plmn == null) {
                "Connect to a mobile network to see its spectrum here."
            } else {
                "There's no spectrum data for ${snapshot.carrierLine}. " +
                    "County Spectrum covers ${NetworkOwner.entries.joinToString { it.label }}."
            }
        )
        return
    }

    // The sheet can open on a foreign network, where nothing is loaded, and then move to a US one.
    LaunchedEffect(Unit) { if (state is FccSpectrumUiState.Idle) onRefresh() }

    val loaded = state as? FccSpectrumUiState.Loaded
    var searching by rememberSaveable { mutableStateOf(false) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(networkColor(owner) ?: RfColors.LegacyPurple))
                Text("${owner.label} Spectrum", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                text = loaded?.county?.displayTitle ?: "Finding your county",
                fontSize = 13.sp,
                color = RfColors.TextSecondary
            )
        }
        if (loaded != null) {
            IconButton(onClick = { searching = !searching }) {
                Icon(
                    imageVector = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = if (searching) "Close county search" else "Search another county",
                    tint = RfColors.TextSecondary
                )
            }
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh county spectrum", tint = RfColors.TextSecondary)
        }
    }

    when (state) {
        FccSpectrumUiState.Idle, FccSpectrumUiState.Loading -> Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                color = networkColor(owner) ?: RfColors.LegacyPurple,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp)
            )
        }

        is FccSpectrumUiState.Error -> {
            Text(state.message, fontSize = 13.sp, modifier = Modifier.padding(top = 20.dp))
            TextButton(onClick = onRefresh) { Text("Try again") }
        }

        is FccSpectrumUiState.Loaded -> {
            if (searching) {
                CountySearch(state.usCountyIndex, state.txDataset) {
                    searching = false
                    onSelectCounty(it)
                }
            }
            val home = state.gpsCounty
            val homeFips = home?.countyFips
            if (home != null && homeFips != null && homeFips != state.county?.countyFips) {
                TextButton(onClick = { onSelectCounty(UsCountyEntry(homeFips, home.countyName, home.stateCode)) }) {
                    Text("Back to ${home.displayTitle}", fontSize = 12.sp)
                }
            }
            SpectrumDetails(state, owner, onSelectCounty)
        }
    }
}

@Composable
private fun SpectrumDetails(
    state: FccSpectrumUiState.Loaded,
    owner: NetworkOwner,
    onSelectCounty: (UsCountyEntry) -> Unit
) {
    val rows = remember(state, owner) { CarrierSpectrum.rows(state, owner) }
    if (rows.isEmpty()) {
        Text(
            text = state.statusNote ?: "No ${owner.label} licenses found in this county.",
            fontSize = 13.sp,
            color = RfColors.TextSecondary,
            modifier = Modifier.padding(vertical = 20.dp)
        )
    } else {
        Text(
            text = "${TxSpectrumRepository.formatMhz(CarrierSpectrum.totalMhz(rows))} MHz",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = networkColor(owner) ?: RfColors.TextPrimary,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            text = "for downloads" + if (rows.any { it.tier == SpectrumTier.MMWAVE }) ", plus mmWave" else "",
            fontSize = 12.sp,
            color = RfColors.TextMuted
        )
    }

    // Other carriers and the map stay behind these buttons, so the screen opens uncluttered.
    var comparing by rememberSaveable { mutableStateOf(false) }
    var mapping by rememberSaveable { mutableStateOf(false) }
    val hasData = state.initialTxFips != null || state.stateCounties.isNotEmpty()
    if (hasData) {
        Row(modifier = Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpectrumChip("Compare", selected = comparing) { comparing = !comparing }
            SpectrumChip("Map", selected = mapping) { mapping = !mapping }
        }
        if (comparing) CarrierComparison(state, owner)
        if (mapping) SpectrumMap(state, owner, onSelectCounty)
    }

    if (rows.isEmpty()) return
    SpectrumTier.entries.forEach { tier ->
        val tierRows = rows.filter { it.tier == tier }
        if (tierRows.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(tier.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = RfColors.TextMuted)
                Text(
                    text = "${TxSpectrumRepository.formatMhz(tierRows.sumOf { it.mhz })} MHz",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted
                )
            }
            tierRows.forEach { row ->
                HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
                SpectrumBandRow(row)
            }
        }
    }

    Text(
        text = "What ${owner.label} is licensed for" +
            // Lease records are only in the Texas data.
            (if (state.initialTxFips != null) " or leases here" else " here. Leases aren't included") +
            ". Towers may use less. Tap a band for details." +
            state.datasetUpdatedDate?.let { " FCC data from $it." }.orEmpty(),
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = RfColors.TextMuted,
        modifier = Modifier.padding(top = 20.dp)
    )
}

@Composable
private fun SpectrumBandRow(row: SpectrumRow) {
    var expanded by remember(row) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (expanded) "Hide details" else "Show details") { expanded = !expanded }
            .padding(vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(row.band, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                if (row.name.isNotEmpty()) {
                    Text(row.name, fontSize = 12.sp, color = RfColors.TextSecondary)
                }
            }
            Text(
                text = row.mhzLabel,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                row.details.forEach { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = RfColors.TextSecondary) }
            }
        }
    }
}

@Composable
internal fun SpectrumChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = RfColors.TextSecondary,
            selectedContainerColor = RfColors.Surface,
            selectedLabelColor = RfColors.TextPrimary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = RfColors.Border,
            selectedBorderColor = RfColors.TextSecondary,
            selectedBorderWidth = 1.dp
        )
    )
}

/** One line for each carrier, most spectrum first. A tap lists that carrier's bands. */
@Composable
private fun CarrierComparison(state: FccSpectrumUiState.Loaded, current: NetworkOwner) {
    val carriers = remember(state) {
        NetworkOwner.entries.map { it to CarrierSpectrum.rows(state, it) }
            .sortedByDescending { (_, rows) -> CarrierSpectrum.totalMhz(rows) }
    }
    var expanded by rememberSaveable { mutableStateOf<NetworkOwner?>(null) }

    Column(modifier = Modifier.padding(top = 8.dp)) {
        ComparisonLine(listOf("Total", "Low", "Mid", "mmWave"), RfColors.TextMuted, FontWeight.Normal) {
            Text("Download MHz", fontSize = 11.sp, color = RfColors.TextMuted)
        }
        carriers.forEach { (carrier, rows) ->
            val totals = CarrierSpectrum.totals(rows)
            HorizontalDivider(color = RfColors.Hairline, thickness = 1.dp)
            ComparisonLine(
                values = listOf(totals.sub6, totals.low, totals.mid, totals.mmWave).map(TxSpectrumRepository::formatMhz),
                color = RfColors.TextPrimary,
                weight = if (carrier == current) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.clickable(
                    onClickLabel = if (expanded == carrier) "Hide bands" else "Show bands"
                ) { expanded = carrier.takeIf { it != expanded } }
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(networkColor(carrier) ?: RfColors.LegacyPurple))
                Text(
                    text = carrier.label,
                    fontSize = 14.sp,
                    fontWeight = if (carrier == current) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
            if (expanded == carrier) {
                Column(modifier = Modifier.padding(start = 16.dp)) {
                    if (rows.isEmpty()) {
                        Text(
                            text = "No licenses found in this county.",
                            fontSize = 12.sp,
                            color = RfColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                    rows.forEach { SpectrumBandRow(it) }
                }
            }
        }
        Text(
            text = "Total leaves out mmWave. Tap a carrier for its bands.",
            fontSize = 11.sp,
            color = RfColors.TextMuted,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun ComparisonLine(
    values: List<String>,
    color: Color,
    weight: FontWeight,
    modifier: Modifier = Modifier,
    name: @Composable () -> Unit
) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1.7f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) { name() }
        values.forEach { value ->
            Text(
                text = value,
                fontSize = if (color == RfColors.TextMuted) 11.sp else 13.sp,
                fontWeight = weight,
                color = color,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SpectrumNotice(title: String, message: String) {
    Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(
        text = message,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RfColors.TextSecondary,
        modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
    )
}

@Composable
private fun CountySearch(
    usCountyIndex: List<UsCountyEntry>,
    txDataset: TxSpectrumDataset?,
    onSelectCounty: (UsCountyEntry) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query, usCountyIndex, txDataset) { searchUsCounties(query, usCountyIndex, txDataset) }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("County or city") },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    )
    if (query.isBlank()) return
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        color = RfColors.Surface,
        contentColor = Color.White,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Border)
    ) {
        Column {
            if (matches.isEmpty()) {
                Text("No county found", fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
            matches.forEach { match ->
                Text(
                    text = match.entry.displayTitle + match.matchedCityLabel?.let { " ($it)" }.orEmpty(),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectCounty(match.entry) }
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
    }
}

internal data class CountySearchMatch(
    val entry: UsCountyEntry,
    val matchedCityLabel: String? = null
)

private val MAJOR_CITY_TO_FIPS: List<Pair<String, String>> = listOf(
    "houston" to "48201",
    "katy" to "48201",
    "pasadena" to "48201",
    "austin" to "48453",
    "san antonio" to "48029",
    "dallas" to "48113",
    "fort worth" to "48439",
    "arlington" to "48439",
    "the woodlands" to "48339",
    "conroe" to "48339",
    "sugar land" to "48157",
    "plano" to "48085",
    "frisco" to "48085",
    "mckinney" to "48085",
    "el paso" to "48141",
    "corpus christi" to "48355",
    "round rock" to "48491",
    "galveston" to "48167",
    "mcallen" to "48215",
    "brownsville" to "48061",
    "lubbock" to "48303",
    "laredo" to "48479",
    "waco" to "48309",
    "amarillo" to "48375",
    "college station" to "48041",
    "bryan" to "48041",
    "beaumont" to "48245",
    "new york city" to "36061",
    "manhattan" to "36061",
    "nyc" to "36061",
    "chicago" to "17031",
    "los angeles" to "06037",
    "miami" to "12086",
    "phoenix" to "04013",
    "seattle" to "53033",
    "atlanta" to "13121",
    "las vegas" to "32003",
    "denver" to "08031",
    "boston" to "25025",
    "orlando" to "12095",
    "tampa" to "12057",
    "san jose" to "06085",
    "san francisco" to "06075",
    "san diego" to "06073"
)

internal fun searchUsCounties(
    query: String,
    usCountyIndex: List<UsCountyEntry>,
    txDataset: TxSpectrumDataset?,
    limit: Int = 8
): List<CountySearchMatch> {
    val q = query.trim().lowercase(Locale.US)
    if (q.isEmpty()) return emptyList()

    val sourceList = if (usCountyIndex.isNotEmpty()) {
        usCountyIndex
    } else {
        txDataset?.counties?.map {
            UsCountyEntry(fips = it.fips, name = "${it.name} County", stateCode = "TX")
        }.orEmpty()
    }
    val byFips = sourceList.associateBy { it.fips }

    val cityMatches = linkedMapOf<String, String>()
    if (q.length >= 2) {
        for ((city, fips) in MAJOR_CITY_TO_FIPS) {
            if (city.contains(q) && fips !in cityMatches && byFips.containsKey(fips)) {
                val prettyCity = city.split(' ').joinToString(" ") { w ->
                    if (w == "nyc") "NYC" else w.replaceFirstChar { it.uppercase(Locale.US) }
                }
                cityMatches[fips] = prettyCity
            }
        }
    }

    val directMatches = sourceList.filter { entry ->
        val full = "${entry.name}, ${entry.stateCode}".lowercase(Locale.US)
        entry.name.lowercase(Locale.US).contains(q) ||
            full.contains(q) ||
            entry.fips.contains(q)
    }.sortedWith(
        compareByDescending<UsCountyEntry> { it.name.lowercase(Locale.US).startsWith(q) }
            .thenByDescending { it.stateCode == "TX" }
            .thenBy { it.name }
            .thenBy { it.stateCode }
    )

    val combined = linkedMapOf<String, CountySearchMatch>()
    // Show exact city alias matches first (e.g., "houston" -> Harris County (Houston) right alongside Houston County)
    for ((fips, cityLabel) in cityMatches) {
        byFips[fips]?.let { entry ->
            combined[fips] = CountySearchMatch(entry = entry, matchedCityLabel = cityLabel)
        }
    }
    for (entry in directMatches) {
        if (entry.fips !in combined) {
            combined[entry.fips] = CountySearchMatch(entry = entry)
        }
        if (combined.size >= limit) break
    }
    return combined.values.take(limit)
}
