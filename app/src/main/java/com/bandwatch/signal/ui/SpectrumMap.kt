package com.bandwatch.signal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandwatch.signal.data.CarrierSpectrum
import com.bandwatch.signal.data.CountyShapesRepository
import com.bandwatch.signal.data.FccSpectrumUiState
import com.bandwatch.signal.data.SpectrumTotals
import com.bandwatch.signal.data.StateShapes
import com.bandwatch.signal.data.TxSpectrumRepository
import com.bandwatch.signal.data.UsCountyEntry
import com.bandwatch.signal.rf.NetworkOwner
import com.bandwatch.signal.ui.theme.RfColors
import com.bandwatch.signal.ui.theme.networkColor
import kotlin.math.cos
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class MapBands(val label: String, val mhz: (SpectrumTotals) -> Double) {
    ALL("Low + mid", { it.sub6 }),
    LOW("Low", { it.low }),
    MID("Mid", { it.mid }),
    MMWAVE("mmWave", { it.mmWave })
}

private class StateMapData(
    val stateFips: String,
    /** Null when the outlines can't be read. */
    val shapes: StateShapes?,
    val totals: Map<String, Map<NetworkOwner, SpectrumTotals>>
)

private val NoSpectrum = Color(0xFF1A212C)
private val MapBackground = Color(0xFF040609)
private const val MAX_ZOOM = 8f

/** A lead smaller than this is drawn faded. */
private const val CLOSE_LEAD_MHZ = 5.0

private fun mapColor(owner: NetworkOwner): Color = networkColor(owner) ?: RfColors.LegacyPurple

/** The counties of the state on screen, shaded by how much spectrum a carrier has. A tap opens that county. */
@Composable
internal fun SpectrumMap(
    state: FccSpectrumUiState.Loaded,
    current: NetworkOwner,
    onSelectCounty: (UsCountyEntry) -> Unit
) {
    val county = state.county ?: return
    val selectedFips = county.countyFips ?: return
    val stateFips = selectedFips.take(2)
    val context = LocalContext.current
    val loaded by produceState<StateMapData?>(null, stateFips, state.txDataset, state.stateCounties) {
        value = withContext(Dispatchers.IO) {
            StateMapData(stateFips, CountyShapesRepository.load(context, stateFips), CarrierSpectrum.stateTotals(state))
        }
    }
    // Null means "Who has the most".
    var carrier by rememberSaveable(current) { mutableStateOf<NetworkOwner?>(current) }
    var bands by rememberSaveable { mutableStateOf(MapBands.ALL) }

    Column(modifier = Modifier.padding(top = 8.dp)) {
        ChipRow {
            SpectrumChip(current.label, selected = carrier == current) { carrier = current }
            SpectrumChip("Who has the most", selected = carrier == null) { carrier = null }
            NetworkOwner.entries.filter { it != current }.forEach { other ->
                SpectrumChip(other.label, selected = carrier == other) { carrier = other }
            }
        }
        ChipRow {
            MapBands.entries.forEach { option ->
                SpectrumChip(option.label, selected = bands == option) { bands = option }
            }
        }

        val map = loaded?.takeIf { it.stateFips == stateFips }
        if (map == null) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.3f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = mapColor(current), strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            }
            return@Column
        }
        if (map.shapes == null) {
            Text("The map for this state couldn't be loaded.", fontSize = 13.sp, color = RfColors.TextSecondary)
            return@Column
        }

        val caption = "${county.displayTitle}: " + countyCaption(map.totals[selectedFips], carrier, bands)
        val shading = remember(map, carrier, bands) { shadeCounties(map.totals, carrier, bands) }
        CountyMap(
            shapes = map.shapes,
            colors = shading.colors,
            selectedFips = selectedFips,
            description = "County map. $caption",
            onTapCounty = { fips -> state.usCountyIndex.firstOrNull { it.fips == fips }?.let(onSelectCounty) }
        )
        Text(caption, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        MapLegend(shading, carrier)
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) { content() }
}

private fun ranked(totals: Map<NetworkOwner, SpectrumTotals>, bands: MapBands): List<Pair<NetworkOwner, Double>> =
    totals.map { (owner, mhz) -> owner to bands.mhz(mhz) }.filter { it.second > 0 }.sortedByDescending { it.second }

private fun countyCaption(totals: Map<NetworkOwner, SpectrumTotals>?, carrier: NetworkOwner?, bands: MapBands): String {
    if (totals == null) return "no data"
    if (carrier != null) {
        val mhz = totals[carrier]?.let(bands.mhz) ?: 0.0
        return "${carrier.label} ${TxSpectrumRepository.formatMhz(mhz)} MHz"
    }
    val ranked = ranked(totals, bands)
    val (leader, mhz) = ranked.firstOrNull() ?: return "none licensed"
    val second = ranked.getOrNull(1)
    val label = "${leader.label} ${TxSpectrumRepository.formatMhz(mhz)} MHz"
    return if (second == null) label else "$label, then ${second.first.label} ${TxSpectrumRepository.formatMhz(second.second)}"
}

private class Shading(val colors: Map<String, Color>, val minMhz: Double, val maxMhz: Double, val owners: List<NetworkOwner>)

private fun shadeCounties(
    totals: Map<String, Map<NetworkOwner, SpectrumTotals>>,
    carrier: NetworkOwner?,
    bands: MapBands
): Shading {
    if (carrier == null) {
        val rankings = totals.mapValues { (_, county) -> ranked(county, bands) }
        return Shading(
            colors = rankings.mapValues { (_, ranked) ->
                val (leader, mhz) = ranked.firstOrNull() ?: return@mapValues NoSpectrum
                val lead = mhz - (ranked.getOrNull(1)?.second ?: 0.0)
                mapColor(leader).copy(alpha = if (lead < CLOSE_LEAD_MHZ) 0.4f else 0.85f)
            },
            minMhz = 0.0,
            maxMhz = 0.0,
            owners = rankings.values.mapNotNull { it.firstOrNull()?.first }.distinct().sorted()
        )
    }
    val mhz = totals.mapValues { (_, county) -> county[carrier]?.let(bands.mhz) ?: 0.0 }
    val held = mhz.values.filter { it > 0 }
    val low = held.minOrNull() ?: 0.0
    val high = held.maxOrNull() ?: 0.0
    return Shading(
        colors = mhz.mapValues { (_, value) ->
            if (value <= 0) {
                NoSpectrum
            } else {
                val share = if (high > low) ((value - low) / (high - low)).toFloat() else 1f
                mapColor(carrier).copy(alpha = MIN_SHADE + (1f - MIN_SHADE) * share)
            }
        },
        minMhz = low,
        maxMhz = high,
        owners = listOf(carrier)
    )
}

private const val MIN_SHADE = 0.18f

@Composable
private fun MapLegend(shading: Shading, carrier: NetworkOwner?) {
    if (carrier == null) {
        Row(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            shading.owners.forEach { owner ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(mapColor(owner)))
                    LegendText(owner.label)
                }
            }
        }
        LegendText("Faded means the lead is under 5 MHz. Tap a county to open it.")
        return
    }
    if (shading.maxMhz > 0) {
        Row(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val color = mapColor(carrier)
            LegendText(TxSpectrumRepository.formatMhz(shading.minMhz))
            Box(
                Modifier.width(120.dp).height(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(MapBackground)
                    .background(Brush.horizontalGradient(listOf(color.copy(alpha = MIN_SHADE), color)))
            )
            LegendText("${TxSpectrumRepository.formatMhz(shading.maxMhz)} MHz")
        }
    }
    LegendText("Gray means none. Tap a county to open it.")
}

@Composable
private fun LegendText(text: String) = Text(text, fontSize = 11.sp, color = RfColors.TextMuted)

/** Where the map sits: a point drawn at p without zoom shows at p * zoom + offset. */
private data class MapView(val zoom: Float = 1f, val offset: Offset = Offset.Zero) {
    fun move(zoomBy: Float, pan: Offset, around: Offset, width: Float, height: Float): MapView {
        val newZoom = (zoom * zoomBy).coerceIn(1f, MAX_ZOOM)
        val moved = around - (around - offset) * (newZoom / zoom) + pan
        return MapView(
            newZoom,
            Offset(moved.x.coerceIn(width * (1 - newZoom), 0f), moved.y.coerceIn(height * (1 - newZoom), 0f))
        )
    }
}

/** Longitude and latitude to pixels, with the whole state in view. */
private class MapProjection(private val shapes: StateShapes, width: Float, height: Float, padding: Float) {
    private val lonScale = longitudeScale(shapes)
    private val scale = min(
        (width - 2 * padding) / ((shapes.maxLon - shapes.minLon) * lonScale),
        (height - 2 * padding) / (shapes.maxLat - shapes.minLat)
    )
    private val left = (width - (shapes.maxLon - shapes.minLon) * lonScale * scale) / 2
    private val top = (height - (shapes.maxLat - shapes.minLat) * scale) / 2

    fun x(lon: Float) = left + (lon - shapes.minLon) * lonScale * scale
    fun y(lat: Float) = top + (shapes.maxLat - lat) * scale
    fun lon(x: Float) = shapes.minLon + (x - left) / (lonScale * scale)
    fun lat(y: Float) = shapes.maxLat - (y - top) / scale
}

/** A degree of longitude is this much of a degree of latitude in the middle of the state. */
private fun longitudeScale(shapes: StateShapes): Float =
    cos(Math.toRadians((shapes.minLat + shapes.maxLat) / 2.0)).toFloat()

@Composable
private fun CountyMap(
    shapes: StateShapes,
    colors: Map<String, Color>,
    selectedFips: String,
    description: String,
    onTapCounty: (String) -> Unit
) {
    val aspect = ((shapes.maxLon - shapes.minLon) * longitudeScale(shapes) / (shapes.maxLat - shapes.minLat))
        .coerceIn(1f, 1.8f)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(10.dp))
            .background(MapBackground)
    ) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val padding = with(LocalDensity.current) { 10.dp.toPx() }
        val projection = remember(shapes, width, height) { MapProjection(shapes, width, height, padding) }
        val paths = remember(projection) { shapes.counties.associate { it.fips to countyPath(it.rings, projection) } }
        var view by remember(projection) { mutableStateOf(MapView()) }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
                .pointerInput(projection, onTapCounty) {
                    detectTapGestures { tap ->
                        val point = (tap - view.offset) / view.zoom
                        shapes.countyAt(projection.lon(point.x), projection.lat(point.y))?.let { onTapCounty(it.fips) }
                    }
                }
                .pointerInput(projection) {
                    // One finger scrolls the sheet until the map is zoomed in. Two fingers always zoom.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var dragged = Offset.Zero
                        var moving = false
                        do {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.count { it.pressed }
                            if (fingers >= 2 || (fingers == 1 && view.zoom > 1f)) {
                                val pan = event.calculatePan()
                                dragged += pan
                                moving = moving || fingers >= 2 || dragged.getDistance() > viewConfiguration.touchSlop
                                if (moving) {
                                    val center = event.calculateCentroid(useCurrent = false)
                                    if (center != Offset.Unspecified) {
                                        view = view.move(event.calculateZoom(), pan, center, width, height)
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            withTransform({
                translate(view.offset.x, view.offset.y)
                scale(view.zoom, view.zoom, pivot = Offset.Zero)
            }) {
                val border = Stroke(0.7.dp.toPx() / view.zoom)
                paths.forEach { (fips, path) ->
                    drawPath(path, colors[fips] ?: NoSpectrum)
                    drawPath(path, MapBackground, style = border)
                }
                // Drawn last, so neighbors don't cover it.
                paths[selectedFips]?.let { drawPath(it, Color.White, style = Stroke(2.dp.toPx() / view.zoom)) }
            }
        }

        Row(modifier = Modifier.align(Alignment.TopEnd)) {
            val center = Offset(width / 2, height / 2)
            if (view.zoom > 1f) {
                TextButton(onClick = { view = MapView() }) {
                    Text("Reset", fontSize = 12.sp, color = RfColors.TextPrimary)
                }
            }
            TextButton(onClick = { view = view.move(1.6f, Offset.Zero, center, width, height) }) {
                Text(
                    text = "+",
                    fontSize = 18.sp,
                    color = RfColors.TextPrimary,
                    modifier = Modifier.semantics { contentDescription = "Zoom in" }
                )
            }
        }
    }
}

private fun countyPath(rings: List<FloatArray>, projection: MapProjection) = Path().apply {
    fillType = PathFillType.EvenOdd
    for (ring in rings) {
        moveTo(projection.x(ring[0]), projection.y(ring[1]))
        for (i in 2 until ring.size step 2) lineTo(projection.x(ring[i]), projection.y(ring[i + 1]))
        close()
    }
}
