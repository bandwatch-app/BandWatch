package com.bandwatch.signal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.data.CountyAreaInfo
import com.bandwatch.signal.data.TxBandData
import com.bandwatch.signal.data.TxBandGroup
import com.bandwatch.signal.data.TxBandMeta
import com.bandwatch.signal.data.TxCounty
import com.bandwatch.signal.data.TxHolder
import com.bandwatch.signal.data.TxLease
import com.bandwatch.signal.data.TxLeaseAttribution
import com.bandwatch.signal.data.TxMapShadeMode
import com.bandwatch.signal.data.TxSpectrumDataset
import com.bandwatch.signal.data.TxSpectrumRepository
import com.bandwatch.signal.data.TxSubBand
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.ui.theme.RfColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min

private object TxCarrierColors {
    val Att = Color(0xFF00A8E0)
    val Verizon = Color(0xFFEE0000)
    val TMobile = Color(0xFFE20074)
    val EchoStar = Color(0xFF6E56CF)
    val Other = Color(0xFF9A9187)
    val NoneFill = Color(0xFF151B24)
    val CountyBorder = Color(0xFF070A0E)
}

internal fun txCarrierColor(who: String): Color = when (who) {
    "AT&T" -> TxCarrierColors.Att
    "Verizon" -> TxCarrierColors.Verizon
    "T-Mobile" -> TxCarrierColors.TMobile
    "EchoStar" -> TxCarrierColors.EchoStar
    else -> TxCarrierColors.Other
}

private data class TxMapProjection(
    val minLon: Float,
    val maxLat: Float,
    val cosLat: Float,
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float
) {
    fun lonToX(lon: Float): Float = offsetX + (lon - minLon) * cosLat * scale
    fun latToY(lat: Float): Float = offsetY + (maxLat - lat) * scale
    fun xToLon(x: Float): Float = minLon + (x - offsetX) / (cosLat * scale)
    fun yToLat(y: Float): Float = maxLat - (y - offsetY) / scale
}

private fun computeProjection(
    dataset: TxSpectrumDataset,
    width: Float,
    height: Float,
    paddingPx: Float,
    zoom: Float,
    panX: Float,
    panY: Float
): TxMapProjection {
    val midLatRad = Math.toRadians(((dataset.minLat + dataset.maxLat) * 0.5).toDouble())
    val cosLat = cos(midLatRad).toFloat().coerceAtLeast(0.1f)
    val dataWidth = ((dataset.maxLon - dataset.minLon) * cosLat).coerceAtLeast(0.01f)
    val dataHeight = (dataset.maxLat - dataset.minLat).coerceAtLeast(0.01f)
    val usableW = (width - paddingPx * 2f).coerceAtLeast(1f)
    val usableH = (height - paddingPx * 2f).coerceAtLeast(1f)
    val baseScale = min(usableW / dataWidth, usableH / dataHeight)
    val baseOffsetX = (width - dataWidth * baseScale) * 0.5f
    val baseOffsetY = (height - dataHeight * baseScale) * 0.5f

    val cx = width * 0.5f
    val cy = height * 0.5f
    val scale = baseScale * zoom
    val offsetX = cx + (baseOffsetX - cx) * zoom + panX
    val offsetY = cy + (baseOffsetY - cy) * zoom + panY

    return TxMapProjection(
        minLon = dataset.minLon,
        maxLat = dataset.maxLat,
        cosLat = cosLat,
        scale = scale,
        offsetX = offsetX,
        offsetY = offsetY
    )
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

@Composable
internal fun UsCountySearchBar(
    usCountyIndex: List<UsCountyEntry>,
    txDataset: TxSpectrumDataset?,
    bandGroup: TxBandGroup,
    leaseAttribution: TxLeaseAttribution,
    trailingActionLabel: String?,
    trailingActionActive: Boolean,
    onTrailingActionClick: (() -> Unit)?,
    onSelectCounty: (UsCountyEntry) -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val searchMatches = remember(searchQuery, usCountyIndex, txDataset) {
        searchUsCounties(
            query = searchQuery,
            usCountyIndex = usCountyIndex,
            txDataset = txDataset
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                color = RfColors.Background,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, RfColors.Hairline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = RfColors.TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search any U.S. county or FIPS...",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            cursorBrush = SolidColor(RfColors.NsaCyan),
                            textStyle = TextStyle(
                                color = RfColors.TextPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = RfColors.TextSecondary,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { searchQuery = "" }
                        )
                    }
                }
            }

            if (trailingActionLabel != null && onTrailingActionClick != null) {
                Surface(
                    color = if (trailingActionActive) RfColors.NsaCyan.copy(alpha = 0.16f) else RfColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (trailingActionActive) RfColors.NsaCyan.copy(alpha = 0.6f) else RfColors.Hairline
                    ),
                    modifier = Modifier.clickable(onClick = onTrailingActionClick)
                ) {
                    Text(
                        text = trailingActionLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = if (trailingActionActive) RfColors.NsaCyan else RfColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }

        if (searchQuery.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = RfColors.Background,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, RfColors.Border)
            ) {
                if (searchMatches.isEmpty()) {
                    Text(
                        text = "No U.S. county matched \"$searchQuery\"",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    Column(modifier = Modifier.padding(vertical = 2.dp)) {
                        searchMatches.forEachIndexed { idx, match ->
                            val entry = match.entry
                            val txCounty = txDataset?.countiesByFips?.get(entry.fips)
                            val leader = txCounty?.leaderFor(bandGroup, leaseAttribution)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        searchQuery = ""
                                        onSelectCounty(entry)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (match.matchedCityLabel != null) {
                                            "${entry.displayTitle} (${match.matchedCityLabel})"
                                        } else {
                                            entry.displayTitle
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = RfColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "FIPS ${entry.fips}",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = RfColors.TextMuted
                                    )
                                }
                                if (leader != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(txCarrierColor(leader.who))
                                        )
                                        Text(
                                            text = "${leader.who} ${TxSpectrumRepository.formatMhz(leader.mhz)}",
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = RfColors.TextSecondary
                                        )
                                    }
                                } else {
                                    Text(
                                        text = entry.stateCode,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = RfColors.TextMuted
                                    )
                                }
                            }
                            if (idx < searchMatches.lastIndex) {
                                HorizontalDivider(
                                    color = RfColors.Hairline.copy(alpha = 0.65f),
                                    thickness = 0.75.dp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TxCountySpectrumContent(
    dataset: TxSpectrumDataset,
    initialTxFips: String?,
    gpsCounty: CountyAreaInfo?,
    usCountyIndex: List<UsCountyEntry>,
    onSelectUsCounty: (UsCountyEntry) -> Unit,
    onCopyText: (String, String, String) -> Unit
) {
    val defaultFips = initialTxFips?.takeIf { dataset.countiesByFips.containsKey(it) }
        ?: TxSpectrumRepository.DEFAULT_COUNTY_FIPS

    var selectedFips by rememberSaveable(defaultFips) { mutableStateOf(defaultFips) }
    var showMap by rememberSaveable { mutableStateOf(false) }
    var shadeModeName by rememberSaveable { mutableStateOf(TxMapShadeMode.LEADER.name) }
    var bandGroupName by rememberSaveable { mutableStateOf(TxBandGroup.ALL.name) }
    var leaseAttributionName by rememberSaveable { mutableStateOf(TxLeaseAttribution.OPERATOR.name) }

    val shadeMode = remember(shadeModeName) {
        TxMapShadeMode.entries.firstOrNull { it.name == shadeModeName } ?: TxMapShadeMode.LEADER
    }
    val bandGroup = remember(bandGroupName) {
        TxBandGroup.entries.firstOrNull { it.name == bandGroupName } ?: TxBandGroup.ALL
    }
    val leaseAttribution = remember(leaseAttributionName) {
        TxLeaseAttribution.entries.firstOrNull { it.name == leaseAttributionName }
            ?: TxLeaseAttribution.OPERATOR
    }

    val selectedCounty = dataset.countiesByFips[selectedFips]
        ?: dataset.countiesByFips[defaultFips]
        ?: dataset.counties.first()

    // 1. Unified U.S. County Search bar + Show/Hide Map toggle
    UsCountySearchBar(
        usCountyIndex = usCountyIndex,
        txDataset = dataset,
        bandGroup = bandGroup,
        leaseAttribution = leaseAttribution,
        trailingActionLabel = if (showMap) "Hide Map" else "Show Map",
        trailingActionActive = showMap,
        onTrailingActionClick = { showMap = !showMap },
        onSelectCounty = { entry ->
            if (dataset.countiesByFips.containsKey(entry.fips)) {
                selectedFips = entry.fips
            } else {
                onSelectUsCounty(entry)
            }
        }
    )

    // 2. Collapsible Texas County Choropleth Map (starts collapsed)
    AnimatedVisibility(visible = showMap) {
        TxChoroplethMapCard(
            dataset = dataset,
            selectedCounty = selectedCounty,
            shadeMode = shadeMode,
            bandGroup = bandGroup,
            leaseAttribution = leaseAttribution,
            onSelectShadeMode = { shadeModeName = it.name },
            onSelectBandGroup = { bandGroupName = it.name },
            onSelectCountyFips = { selectedFips = it }
        )
    }

    // 3. Lease Attribution Switch (affects both map and detail view)
    TxLeaseSwitchBar(
        attribution = leaseAttribution,
        onSelect = { leaseAttributionName = it.name }
    )

    // 4. County Header Card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedCounty.displayTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = RfColors.TextPrimary
                    )
                    Text(
                        text = "FIPS ${selectedCounty.fips} • Pop ${TxSpectrumRepository.formatPopulation(selectedCounty.pop2000)} (2000 Census)",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                    Text(
                        text = "FCC ULS data: ${dataset.ulsDate}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = RfColors.Surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, RfColors.Hairline),
                        modifier = Modifier.clickable {
                            val payload = "${selectedCounty.displayTitle} (FIPS ${selectedCounty.fips})"
                            onCopyText("County", payload, "Copied $payload")
                        }
                    ) {
                        Text(
                            text = "Copy",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.NsaCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }

                    val gpsFips = gpsCounty?.countyFips
                    if (gpsFips != null && selectedCounty.fips != gpsFips) {
                        val gpsLabel = gpsCounty.countyName.removeSuffix(" County").ifBlank { "GPS" }
                        Surface(
                            color = RfColors.NsaCyan.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, RfColors.NsaCyan.copy(alpha = 0.45f)),
                            modifier = Modifier.clickable {
                                if (dataset.countiesByFips.containsKey(gpsFips)) {
                                    selectedFips = gpsFips
                                } else {
                                    onSelectUsCounty(
                                        UsCountyEntry(
                                            fips = gpsFips,
                                            name = gpsCounty.countyName,
                                            stateCode = gpsCounty.stateCode
                                        )
                                    )
                                }
                            }
                        ) {
                            Text(
                                text = "GPS: $gpsLabel",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.NsaCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // 5. Big-3 Sub-6 Totals Summary Cards (AT&T, Verizon, T-Mobile)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("AT&T", "Verizon", "T-Mobile").forEach { carrier ->
                val total = selectedCounty.mhzFor(carrier, TxBandGroup.ALL, leaseAttribution)
                val low = selectedCounty.mhzFor(carrier, TxBandGroup.LOW, leaseAttribution)
                val mid = selectedCounty.mhzFor(carrier, TxBandGroup.MID, leaseAttribution)
                TxCarrierTotalCard(
                    carrier = carrier,
                    totalMhz = total,
                    lowMhz = low,
                    midMhz = mid,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Text(
            text = "Sub-6 GHz totals (both directions, eff MHz; mmWave excluded). ${leaseAttribution.caption}.",
            fontSize = 10.sp,
            color = RfColors.TextMuted,
            lineHeight = 14.sp
        )
    }

    // 6. Low-band & Mid-band Share Bars
    TxShareBarsSection(
        county = selectedCounty,
        attribution = leaseAttribution
    )

    // 7. By-Band Breakdown (meta.bands[] display order)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "BY BAND",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextSecondary
        )
        dataset.bands.forEach { bandMeta ->
            val bandData = selectedCounty.bands[bandMeta.key]
            TxBandCard(
                bandMeta = bandMeta,
                bandData = bandData
            )
        }
    }

    // 8. Data Date & Accuracy Notes (honest limits)
    TxAccuracyNotesCard(ulsDate = dataset.ulsDate)
}

@Composable
private fun TxChoroplethMapCard(
    dataset: TxSpectrumDataset,
    selectedCounty: TxCounty,
    shadeMode: TxMapShadeMode,
    bandGroup: TxBandGroup,
    leaseAttribution: TxLeaseAttribution,
    onSelectShadeMode: (TxMapShadeMode) -> Unit,
    onSelectBandGroup: (TxBandGroup) -> Unit,
    onSelectCountyFips: (String) -> Unit
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    val maxCarrierMhz = remember(dataset, shadeMode, bandGroup, leaseAttribution) {
        val carrier = shadeMode.carrierName
        if (carrier != null) {
            dataset.maxCarrierMhz(carrier, bandGroup, leaseAttribution)
        } else {
            0.0
        }
    }

    // Precompute fill colors per county FIPS whenever controls change
    val countyFills = remember(dataset, shadeMode, bandGroup, leaseAttribution, maxCarrierMhz) {
        buildMap(dataset.counties.size) {
            for (county in dataset.counties) {
                val color = if (shadeMode.carrierName == null) {
                    val leader = county.leaderFor(bandGroup, leaseAttribution)
                    if (leader == null) {
                        TxCarrierColors.NoneFill
                    } else {
                        val base = txCarrierColor(leader.who)
                        base.copy(alpha = if (leader.isNearTie) 0.40f else 0.86f)
                    }
                } else {
                    val mhz = county.mhzFor(shadeMode.carrierName, bandGroup, leaseAttribution)
                    val opacity = TxSpectrumRepository.singleCarrierOpacity(mhz, maxCarrierMhz)
                    if (opacity <= 0f) {
                        TxCarrierColors.NoneFill
                    } else {
                        txCarrierColor(shadeMode.carrierName).copy(alpha = opacity)
                    }
                }
                put(county.fips, color)
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Shade mode selector: Leader or single carrier
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TxMapShadeMode.entries.forEach { mode ->
                    val selected = mode == shadeMode
                    val dotColor = mode.carrierName?.let { txCarrierColor(it) }
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectShadeMode(mode) },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (dotColor != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                }
                                Text(
                                    text = mode.label,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = RfColors.Surface,
                            labelColor = RfColors.TextSecondary,
                            selectedContainerColor = RfColors.NsaCyan.copy(alpha = 0.16f),
                            selectedLabelColor = RfColors.TextPrimary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = RfColors.Hairline,
                            selectedBorderColor = RfColors.NsaCyan.copy(alpha = 0.6f)
                        )
                    )
                }
            }

            // Band group switch: All sub-6 / Low-band / Mid-band
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TxBandGroup.entries.forEach { group ->
                    val selected = group == bandGroup
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectBandGroup(group) },
                        color = if (selected) RfColors.NsaCyan.copy(alpha = 0.16f) else RfColors.Surface,
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selected) RfColors.NsaCyan.copy(alpha = 0.55f) else RfColors.Hairline
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = group.label,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                                color = if (selected) RfColors.NsaCyan else RfColors.TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Interactive Texas Canvas Map
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.06f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF040609))
            ) {
                val path = remember { Path() }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(dataset, zoom, panX, panY) {
                            detectTapGestures { tapOffset ->
                                val proj = computeProjection(
                                    dataset = dataset,
                                    width = size.width.toFloat(),
                                    height = size.height.toFloat(),
                                    paddingPx = 10.dp.toPx(),
                                    zoom = zoom,
                                    panX = panX,
                                    panY = panY
                                )
                                val lon = proj.xToLon(tapOffset.x)
                                val lat = proj.yToLat(tapOffset.y)
                                dataset.findCountyAt(lon, lat)?.let { hit ->
                                    onSelectCountyFips(hit.fips)
                                }
                            }
                        }
                        .then(
                            if (zoom > 1.05f) {
                                Modifier.pointerInput(zoom) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val maxPanX = size.width * (zoom - 1f) * 0.55f
                                        val maxPanY = size.height * (zoom - 1f) * 0.55f
                                        panX = (panX + dragAmount.x).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + dragAmount.y).coerceIn(-maxPanY, maxPanY)
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                ) {
                    val proj = computeProjection(
                        dataset = dataset,
                        width = size.width,
                        height = size.height,
                        paddingPx = 10.dp.toPx(),
                        zoom = zoom,
                        panX = panX,
                        panY = panY
                    )
                    val borderStroke = Stroke(width = 0.65.dp.toPx())
                    val selectedStroke = Stroke(width = 2.0.dp.toPx())

                    // Pass 1: all 254 counties (fills + hairline borders)
                    for ((fips, outline) in dataset.outlines) {
                        val fill = countyFills[fips] ?: TxCarrierColors.NoneFill
                        path.reset()
                        path.fillType = PathFillType.EvenOdd
                        for (polygon in outline.polygons) {
                            for (ring in polygon) {
                                if (ring.size < 6) continue
                                path.moveTo(proj.lonToX(ring[0]), proj.latToY(ring[1]))
                                var i = 2
                                while (i < ring.size) {
                                    path.lineTo(proj.lonToX(ring[i]), proj.latToY(ring[i + 1]))
                                    i += 2
                                }
                                path.close()
                            }
                        }
                        drawPath(path = path, color = fill)
                        drawPath(path = path, color = TxCarrierColors.CountyBorder, style = borderStroke)
                    }

                    // Pass 2: separate overlay pass for selected county outline (never sticks or z-fights)
                    val selectedOutline = dataset.outlines[selectedCounty.fips]
                    if (selectedOutline != null) {
                        path.reset()
                        for (polygon in selectedOutline.polygons) {
                            for (ring in polygon) {
                                if (ring.size < 6) continue
                                path.moveTo(proj.lonToX(ring[0]), proj.latToY(ring[1]))
                                var i = 2
                                while (i < ring.size) {
                                    path.lineTo(proj.lonToX(ring[i]), proj.latToY(ring[i + 1]))
                                    i += 2
                                }
                                path.close()
                            }
                        }
                        drawPath(path = path, color = Color.White, style = selectedStroke)
                    }
                }

                // Compact zoom controls (top-right) so vertical sheet scrolling never gets trapped
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (zoom > 1.05f) {
                        MapZoomButton(label = "Reset") {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        }
                    }
                    MapZoomButton(label = "−") {
                        val next = (zoom / 1.45f).coerceAtLeast(1f)
                        zoom = next
                        if (next <= 1.05f) {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        }
                    }
                    MapZoomButton(label = "+") {
                        zoom = (zoom * 1.45f).coerceAtMost(4.5f)
                    }
                }

                // Selected county callout pill (bottom-left)
                val calloutText = if (shadeMode.carrierName == null) {
                    val leader = selectedCounty.leaderFor(bandGroup, leaseAttribution)
                    if (leader != null) {
                        val tieNote = if (leader.isNearTie) " (near tie)" else ""
                        "${selectedCounty.name}: ${leader.who} ${TxSpectrumRepository.formatMhz(leader.mhz)} MHz$tieNote"
                    } else {
                        "${selectedCounty.name}: No licensed MHz"
                    }
                } else {
                    val mhz = selectedCounty.mhzFor(shadeMode.carrierName, bandGroup, leaseAttribution)
                    "${selectedCounty.name}: ${shadeMode.carrierName} ${TxSpectrumRepository.formatMhz(mhz)} MHz"
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp),
                    color = RfColors.Background.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, RfColors.Hairline)
                ) {
                    Text(
                        text = calloutText,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = RfColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Map Legend
            if (shadeMode.carrierName == null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendDot("AT&T", TxCarrierColors.Att)
                        LegendDot("Verizon", TxCarrierColors.Verizon)
                        LegendDot("T-Mobile", TxCarrierColors.TMobile)
                        LegendDot("EchoStar", TxCarrierColors.EchoStar)
                        LegendDot("Other", TxCarrierColors.Other)
                    }
                    Text(
                        text = "Tap any county to inspect. Faded fill = lead under 5 MHz (near tie).",
                        fontSize = 10.sp,
                        color = RfColors.TextMuted
                    )
                }
            } else {
                val carrierColor = txCarrierColor(shadeMode.carrierName)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "0",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted
                    )
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(TxCarrierColors.NoneFill)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        carrierColor.copy(alpha = 0.15f),
                                        carrierColor.copy(alpha = 0.95f)
                                    )
                                )
                            )
                    )
                    Text(
                        text = "${TxSpectrumRepository.formatMhz(maxCarrierMhz)} MHz max",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MapZoomButton(label: String, onClick: () -> Unit) {
    Surface(
        color = RfColors.Background.copy(alpha = 0.88f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, RfColors.Hairline),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextSecondary
        )
    }
}

@Composable
private fun TxLeaseSwitchBar(
    attribution: TxLeaseAttribution,
    onSelect: (TxLeaseAttribution) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "LEASES",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TxLeaseAttribution.entries.forEach { mode ->
                    val selected = mode == attribution
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelect(mode) },
                        color = if (selected) RfColors.NsaCyan.copy(alpha = 0.16f) else RfColors.Surface,
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selected) RfColors.NsaCyan.copy(alpha = 0.6f) else RfColors.Hairline
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                                color = if (selected) RfColors.NsaCyan else RfColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TxCarrierTotalCard(
    carrier: String,
    totalMhz: Double,
    lowMhz: Double,
    midMhz: Double,
    modifier: Modifier = Modifier
) {
    val accent = txCarrierColor(carrier)
    Surface(
        modifier = modifier,
        color = RfColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = carrier,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RfColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = TxSpectrumRepository.formatMhz(totalMhz),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextPrimary,
                maxLines = 1
            )
            Text(
                text = "L ${TxSpectrumRepository.formatMhz(lowMhz)} · M ${TxSpectrumRepository.formatMhz(midMhz)}",
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TxShareBarsSection(
    county: TxCounty,
    attribution: TxLeaseAttribution
) {
    val lowMap = county.totalsFor(TxBandGroup.LOW, attribution)
    val midMap = county.totalsFor(TxBandGroup.MID, attribution)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TxShareBarRow(title = "LOW-BAND SHARE", totals = lowMap)
        TxShareBarRow(title = "MID-BAND SHARE", totals = midMap)
    }
}

@Composable
private fun TxShareBarRow(
    title: String,
    totals: Map<String, Double>
) {
    val ordered = remember(totals) {
        val priority = listOf("T-Mobile", "AT&T", "Verizon", "EchoStar")
        val entries = totals.entries.filter { it.value > 0.0 }
        val known = priority.mapNotNull { key -> entries.firstOrNull { it.key == key } }
        val otherSum = entries.filter { it.key !in priority }.sumOf { it.value }
        buildList {
            known.forEach { add(it.key to it.value) }
            if (otherSum > 0.05) add("Other" to otherSum)
        }
    }
    val totalMhz = ordered.sumOf { it.second }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted
            )
            Text(
                text = "${TxSpectrumRepository.formatMhz(totalMhz)} MHz LICENSED",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextSecondary
            )
        }

        if (totalMhz > 0.0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(TxCarrierColors.NoneFill)
            ) {
                ordered.forEach { (who, mhz) ->
                    val fraction = (mhz / totalMhz).toFloat().coerceAtLeast(0.005f)
                    Box(
                        modifier = Modifier
                            .weight(fraction)
                            .height(7.dp)
                            .background(txCarrierColor(who))
                    )
                }
            }
        }
    }
}

@Composable
private fun TxBandCard(
    bandMeta: TxBandMeta,
    bandData: TxBandData?
) {
    val holders = bandData?.holders.orEmpty()
    val subBands = remember(bandMeta.key, holders) {
        if (bandMeta.key == "700") {
            TxSpectrumRepository.split700MHz(holders)
        } else {
            listOf(TxSubBand(label = "", holders = holders))
        }
    }
    val leases = bandData?.leases.orEmpty()
    val isApprox = bandData?.approx == true
    val bandSubTag = when {
        bandMeta.key == "mmw" -> "TDD · not totalled"
        bandMeta.tdd && isApprox -> "TDD · approximate"
        bandMeta.tdd -> "TDD"
        else -> "paired"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Band header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RfColors.SurfaceElevated.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = bandMeta.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = bandSubTag,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = RfColors.TextMuted
                )
            }

            if (holders.isEmpty()) {
                Text(
                    text = "No active license found",
                    fontSize = 11.sp,
                    fontStyle = FontStyle.Italic,
                    color = RfColors.TextMuted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            } else {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    subBands.forEach { subBand ->
                        if (subBand.label.isNotEmpty()) {
                            Text(
                                text = subBand.label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = RfColors.NsaCyan,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        subBand.holders.forEachIndexed { idx, holder ->
                            TxHolderRow(holder = holder, tdd = bandMeta.tdd)
                            if (idx < subBand.holders.lastIndex || subBand !== subBands.last()) {
                                HorizontalDivider(
                                    color = RfColors.Hairline.copy(alpha = 0.6f),
                                    thickness = 0.75.dp
                                )
                            }
                        }
                    }
                }
            }

            if (leases.isNotEmpty()) {
                HorizontalDivider(
                    color = RfColors.Hairline,
                    thickness = 0.75.dp
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    leases.forEach { lease ->
                        TxLeaseRow(lease = lease, tdd = bandMeta.tdd)
                    }
                }
            }
        }
    }
}

@Composable
private fun TxHolderRow(
    holder: TxHolder,
    tdd: Boolean
) {
    var expanded by remember(holder.who, holder.blocks, holder.dl, holder.ul) { mutableStateOf(false) }
    val downlinkLabel = TxSpectrumRepository.formatDownlinkBandwidth(holder.dl, holder.ul, tdd)
    val isUplinkOnly = !tdd && holder.dl <= 0.001 && holder.ul > 0.001
    val rawSum = if (tdd) holder.dl else holder.dl + holder.ul
    val showEffNote = holder.eff > 0.0 && abs(holder.eff - rawSum) >= 0.5

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(txCarrierColor(holder.who))
                )
                Text(
                    text = holder.who,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RfColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (holder.blocks.isNotBlank()) {
                    Text(
                        text = holder.blocks,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = RfColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = downlinkLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (isUplinkOnly) RfColors.TextSecondary else RfColors.SaBright,
                    maxLines = 1
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Hide duplex details" else "Show duplex details",
                    tint = RfColors.TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        val licenseeLine = holder.names.distinct().joinToString(" · ")
        if (licenseeLine.isNotBlank() && licenseeLine != holder.who) {
            Text(
                text = licenseeLine,
                fontSize = 10.sp,
                color = RfColors.TextMuted,
                maxLines = if (expanded) 6 else 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 13.sp,
                modifier = Modifier.padding(start = 13.dp)
            )
        }

        val notes = buildList {
            if (holder.partial) add("Covers part of county")
            if (holder.sharedWith.isNotEmpty()) {
                add("Shared channels with ${holder.sharedWith.joinToString(", ")}")
            }
        }
        holder.note?.let { note ->
            Text(
                text = note,
                fontSize = 10.sp,
                color = RfColors.TextSecondary,
                modifier = Modifier.padding(start = 13.dp)
            )
        }
        if (notes.isNotEmpty()) {
            Text(
                text = notes.joinToString(" • "),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.LteAmber.copy(alpha = 0.85f),
                modifier = Modifier.padding(start = 13.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 13.dp, top = 6.dp),
                color = RfColors.Surface,
                shape = RoundedCornerShape(7.dp),
                border = BorderStroke(1.dp, RfColors.Hairline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = TxSpectrumRepository.formatDuplexDrilldown(holder.dl, holder.ul, tdd),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = RfColors.NsaCyan
                    )
                    if (holder.eff > 0.0) {
                        val effLabel = if (showEffNote) {
                            "Effective county total (shared split): ${TxSpectrumRepository.formatMhz(holder.eff)} MHz"
                        } else {
                            "Total counted in sub-6 sum: ${TxSpectrumRepository.formatMhz(holder.eff)} MHz"
                        }
                        Text(
                            text = effLabel,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextSecondary
                        )
                    }
                    if (holder.blocks.isNotBlank()) {
                        Text(
                            text = "FCC blocks: ${holder.blocks}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = RfColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TxLeaseRow(
    lease: TxLease,
    tdd: Boolean
) {
    var expanded by remember(lease.to, lease.from, lease.dl, lease.ul) { mutableStateOf(false) }
    val fromLabel = lease.from.joinToString(", ").ifBlank { "Licensee" }
    val amount = TxSpectrumRepository.formatDownlinkBandwidth(lease.dl, lease.ul, tdd)
    val partialNote = if (lease.partial) " (partial)" else ""
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "↳ $fromLabel leases $amount to ${lease.to}$partialNote",
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = RfColors.TextSecondary,
            lineHeight = 14.sp
        )
        AnimatedVisibility(visible = expanded) {
            Text(
                text = "   ${TxSpectrumRepository.formatDuplexDrilldown(lease.dl, lease.ul, tdd)}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextMuted,
                lineHeight = 13.sp
            )
        }
    }
}

@Composable
private fun TxAccuracyNotesCard(ulsDate: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = RfColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RfColors.Hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = "DATA NOTES & LIMITS",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = RfColors.TextSecondary
            )
            val bullets = listOf(
                "Texas enhanced view (254 counties, FCC ULS snapshot $ulsDate) with interactive map & leases. Use search above for all 3,247 U.S. counties.",
                "Band rows display downlink MHz (or TDD MHz); tap any row to expand full DL + UL paired details.",
                "Licensed is not deployed — holding spectrum in a county does not mean a carrier operates it on nearby towers.",
                "Sub-6 summary totals count both directions using effective MHz (split where channels are shared). mmWave is shown but excluded from totals.",
                "2.5 GHz BRS/EBS is approximate (estimated from 35-mile GSA circles plus county/BTA fill-in).",
                "Band 14 is licensed to FirstNet nationwide and used by AT&T, so it counts toward AT&T unless you switch to License holder. 700 MHz guard bands and Tribal 2.5 GHz licenses are excluded.",
                "Carrier grouping uses a curated name list; unconfirmed holders (such as Spectrum Business Trust 2025-1) appear under their FCC licensee name.",
                "Missing blocks show \"No active license found\" where FCC records have real gaps rather than zero coverage. Population figures are from the 2000 Census."
            )
            bullets.forEach { bullet ->
                Text(
                    text = "• $bullet",
                    fontSize = 10.sp,
                    color = RfColors.TextMuted,
                    lineHeight = 14.sp
                )
            }
        }
    }
}
