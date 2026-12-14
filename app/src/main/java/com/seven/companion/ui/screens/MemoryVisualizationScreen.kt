package com.seven.companion.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.seven.companion.R
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.theme.LocalSevenColors
import com.seven.companion.ui.visualization.AmbientGalaxyField
import com.seven.companion.ui.visualization.GalaxyArmGuide
import com.seven.companion.ui.visualization.GalaxyProjection
import com.seven.companion.ui.visualization.MemoryGraphData
import com.seven.companion.ui.visualization.MemoryGraphEdge
import com.seven.companion.ui.visualization.MemoryGraphEngine
import com.seven.companion.ui.visualization.MemoryGraphNode
import com.seven.companion.ui.visualization.TagClusterStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive 3D Memory Galaxy Visualization rendering Seven's local Room Memory Vault
 * as a slowly swirling 3D spiral galaxy capable of handling hundreds (and 1,000+) of memories
 * at 60fps with zero Compose recomposition during animation.
 *
 * - 1-finger drag orbits the 3D camera (yaw & inclination tilt from face-on to edge-on)
 * - 2-finger pinch/drag zooms and pans around the gesture centroid
 * - Tap selects any 3D star (depth-aware picking) and opens the inspector card
 * - Zero network calls, zero extra dependencies, zero logging of memory contents.
 */
@Composable
fun MemoryVisualizationScreen(
    viewModel: SevenViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    var selectedNodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var showTagPanel by rememberSaveable { mutableStateOf(true) }
    var isSwirling by rememberSaveable { mutableStateOf(true) }

    // Camera & animation states read strictly inside Canvas draw / derivedStateOf (no screen recomposition)
    val zoomScaleState = remember { mutableFloatStateOf(1f) }
    val panOffsetState = remember { mutableStateOf(Offset.Zero) }
    val tiltDegState = remember { mutableFloatStateOf(GalaxyProjection.DEFAULT_TILT_DEGREES) }
    val orbitYawDegState = remember { mutableFloatStateOf(0f) }
    val animTimeSecState = remember { mutableFloatStateOf(0f) }

    // Lifecycle-aware continuous slow galactic swirl (zero recompositions, auto-pauses in background)
    LaunchedEffect(isSwirling, lifecycleOwner) {
        if (!isSwirling) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNanos = 0L
            while (true) {
                withFrameNanos { nowNanos ->
                    if (lastNanos != 0L) {
                        val dt = ((nowNanos - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
                        animTimeSecState.floatValue += dt
                    }
                    lastNanos = nowNanos
                }
            }
        }
    }

    // Build 3D galaxy layout off the main thread so vaults with 500–1,000+ memories never jank the UI
    val graphState by produceState<MemoryGraphData?>(
        initialValue = null,
        key1 = memories,
        key2 = selectedTag,
        key3 = pinnedOnly
    ) {
        value = withContext(Dispatchers.Default) {
            MemoryGraphEngine.buildGraph(
                memories = memories,
                selectedTag = selectedTag,
                pinnedOnly = pinnedOnly
            )
        }
    }
    val graphData = graphState ?: MemoryGraphData(
        nodes = emptyList(),
        edges = emptyList(),
        tagStats = emptyList(),
        totalMemoryCount = memories.size,
        pinnedCount = 0,
        arms = emptyList(),
        visiblePinnedCount = 0,
        armCount = 2
    )

    val selectedNode = remember(graphData.nodes, selectedNodeId) {
        graphData.nodes.firstOrNull { it.memory.id == selectedNodeId }
    }

    val resetViewport = {
        zoomScaleState.floatValue = 1f
        panOffsetState.value = Offset.Zero
        tiltDegState.floatValue = GalaxyProjection.DEFAULT_TILT_DEGREES
        orbitYawDegState.floatValue = 0f
        selectedNodeId = null
    }

    val cycleTiltPreset = {
        val current = tiltDegState.floatValue
        tiltDegState.floatValue = when {
            current < 35f -> GalaxyProjection.DEFAULT_TILT_DEGREES // 56° classic 3D spiral
            current < 68f -> 78f                                   // 78° dramatic near edge-on 3D bulge
            else -> 16f                                            // 16° near top-down spiral overview
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("memory_visualization_screen")
    ) {
        // Top HUD Header
        Surface(
            color = colors.surface,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, colors.outline)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("memory_viz_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.memory_viz_back_desc),
                            tint = colors.primary
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.memory_viz_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.memory_viz_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { isSwirling = !isSwirling },
                        modifier = Modifier.testTag("memory_viz_swirl_toggle")
                    ) {
                        Icon(
                            imageVector = if (isSwirling) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (isSwirling) R.string.memory_viz_pause_desc else R.string.memory_viz_play_desc
                            ),
                            tint = colors.primary
                        )
                    }

                    IconButton(
                        onClick = cycleTiltPreset,
                        modifier = Modifier.testTag("memory_viz_tilt_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ViewInAr,
                            contentDescription = stringResource(R.string.memory_viz_tilt_desc),
                            tint = colors.secondary
                        )
                    }

                    IconButton(
                        onClick = resetViewport,
                        modifier = Modifier.testTag("memory_viz_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CenterFocusStrong,
                            contentDescription = stringResource(R.string.memory_viz_reset_desc),
                            tint = colors.primary
                        )
                    }
                }

                // Telemetry summary tiles (all aligned to the current filtered galaxy view)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VizStatTile("STARS", "${graphData.nodes.size}", colors.primary, Modifier.weight(1f))
                    VizStatTile("ARCS", "${graphData.edges.size}", colors.secondary, Modifier.weight(1f))
                    VizStatTile("CORES", "${graphData.visiblePinnedCount}", colors.tertiary, Modifier.weight(1f))
                    VizStatTile("TAGS", "${graphData.tagStats.size}", successColor, Modifier.weight(1f))
                }

                // Filter chip row (Pinned + top tags)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = pinnedOnly,
                        onClick = {
                            pinnedOnly = !pinnedOnly
                            selectedNodeId = null
                        },
                        label = { Text("Pinned", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("memory_viz_pinned_filter")
                    )

                    if (selectedTag != null) {
                        FilterChip(
                            selected = true,
                            onClick = {
                                selectedTag = null
                                selectedNodeId = null
                            },
                            label = { Text("#$selectedTag ×", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("memory_viz_clear_tag_chip")
                        )
                    }

                    graphData.tagStats.take(12).forEach { stat ->
                        if (stat.tag != selectedTag) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    selectedTag = stat.tag
                                    selectedNodeId = null
                                },
                                label = {
                                    Text(
                                        text = "#${stat.tag} (${stat.count})",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag("memory_viz_tag_${stat.tag}")
                            )
                        }
                    }
                }
            }
        }

        // 3D Galaxy viewport. Stays deep cosmic dark in both themes so the swirling spiral glows.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            GalaxyTeal.copy(alpha = 0.8f),
                            GalaxyPlum.copy(alpha = 0.55f),
                            GalaxyGold.copy(alpha = 0.7f)
                        )
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
                .background(GalaxyVoid)
        ) {
            GalaxyBackdrop(Modifier.fillMaxSize())
            if (graphState != null && graphData.nodes.isEmpty()) {
                EmptyVisualizationState(
                    hasActiveFilter = pinnedOnly || selectedTag != null,
                    onClearFilters = {
                        pinnedOnly = false
                        selectedTag = null
                        selectedNodeId = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (graphData.nodes.isNotEmpty()) {
                Galaxy3DCanvas(
                    graphData = graphData,
                    selectedNodeId = selectedNodeId,
                    zoomProvider = { zoomScaleState.floatValue },
                    panProvider = { panOffsetState.value },
                    tiltProvider = { tiltDegState.floatValue },
                    orbitYawProvider = { orbitYawDegState.floatValue },
                    animTimeProvider = { animTimeSecState.floatValue },
                    onOrbitDrag = { dx, dy ->
                        if (dx.isFinite() && dy.isFinite()) {
                            orbitYawDegState.floatValue = (orbitYawDegState.floatValue + dx * 0.28f) % 360f
                            tiltDegState.floatValue = (tiltDegState.floatValue - dy * 0.24f)
                                .coerceIn(GalaxyProjection.MIN_TILT_DEGREES, GalaxyProjection.MAX_TILT_DEGREES)
                        }
                    },
                    onPinchPan = { zoomDelta, panDelta, centroid, viewport ->
                        if (
                            zoomDelta.isFinite() &&
                            panDelta.x.isFinite() && panDelta.y.isFinite() &&
                            centroid.x.isFinite() && centroid.y.isFinite() &&
                            viewport.x > 0f && viewport.y > 0f
                        ) {
                            val currentZoom = zoomScaleState.floatValue
                            val currentPan = panOffsetState.value
                            val nextZoom = (currentZoom * zoomDelta).coerceIn(0.45f, 4.2f)
                            val (nextPanX, nextPanY) = MemoryGraphEngine.panAfterGesture(
                                panX = currentPan.x,
                                panY = currentPan.y,
                                zoom = currentZoom,
                                nextZoom = nextZoom,
                                centroidX = centroid.x,
                                centroidY = centroid.y,
                                panDeltaX = panDelta.x,
                                panDeltaY = panDelta.y,
                                centerX = viewport.x / 2f,
                                centerY = viewport.y / 2f
                            )
                            if (nextPanX.isFinite() && nextPanY.isFinite()) {
                                val panLimit = max(viewport.x, viewport.y).coerceAtLeast(1f) * 0.95f * nextZoom
                                zoomScaleState.floatValue = nextZoom
                                panOffsetState.value = Offset(
                                    x = nextPanX.coerceIn(-panLimit, panLimit),
                                    y = nextPanY.coerceIn(-panLimit, panLimit)
                                )
                            }
                        }
                    },
                    onSelectNode = { nodeId ->
                        selectedNodeId = if (selectedNodeId == nodeId) null else nodeId
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("memory_mesh_canvas")
                )

                GalaxyHudPill(
                    zoomProvider = { zoomScaleState.floatValue },
                    tiltProvider = { tiltDegState.floatValue },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                )

                Surface(
                    color = Color(0xFF101628).copy(alpha = 0.82f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .border(0.5.dp, GalaxyGold.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LegendDot(color = GalaxyGold, label = "Core", labelColor = GalaxyMist)
                        LegendDot(color = GalaxyStarWhite, label = "Star", labelColor = GalaxyMist)
                    }
                }
            }
        }

        // Selected Memory Inspector Card
        AnimatedVisibility(
            visible = selectedNode != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            selectedNode?.let { node ->
                SelectedMemoryInspector(
                    node = node,
                    onTogglePin = { viewModel.toggleMemoryPin(node.memory) },
                    onSelectTag = { tag ->
                        selectedTag = if (selectedTag == tag) null else tag
                    },
                    onDismiss = { selectedNodeId = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }

        // Tag Cluster Distribution Panel
        if (graphData.tagStats.isNotEmpty()) {
            TagClusterDistributionPanel(
                tagStats = graphData.tagStats.take(5),
                selectedTag = selectedTag,
                expanded = showTagPanel,
                onToggleExpanded = { showTagPanel = !showTagPanel },
                onToggleTag = { tag ->
                    selectedTag = if (selectedTag == tag) null else tag
                    selectedNodeId = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 4.dp)
            )
        }
    }
}

private val GalaxyVoid = Color(0xFF060914)
private val GalaxyTeal = Color(0xFF5EEAD4)
private val GalaxyPlum = Color(0xFFD4A5FF)
private val GalaxyGold = Color(0xFFF4C57A)
private val GalaxyStarWhite = Color(0xFFF7F8FF)
private val GalaxyMist = Color(0xFFC5D0E6)
private val GalaxyArmPalette = listOf(GalaxyTeal, GalaxyPlum, GalaxyGold, Color(0xFF9AADFF))
private const val MAX_IDLE_EDGES = 140
private const val MAX_HIGHLIGHTED_EDGES = 48
private const val MAX_DIMMED_EDGES = 50
private const val MAX_CACHED_LABELS = 140
private const val AMBIENT_PARTICLE_COUNT = 260

private val InspectorDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

private data class FieldStar(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val phase: Float,
    val brightness: Float,
    val spiked: Boolean,
    val white: Boolean,
    val colorIndex: Int
)

private val galaxyFieldStars: List<FieldStar> = buildList {
    val rng = kotlin.random.Random(0x5E7EA11)
    repeat(120) { index ->
        add(
            FieldStar(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radiusDp = if (index < 10) 1.3f + rng.nextFloat() * 0.7f else 0.35f + rng.nextFloat() * 0.85f,
                phase = rng.nextFloat(),
                brightness = 0.38f + rng.nextFloat() * 0.62f,
                spiked = index < 10,
                white = rng.nextFloat() < 0.74f,
                colorIndex = rng.nextInt(GalaxyArmPalette.size)
            )
        )
    }
}

private fun galaxyArmColor(armIndex: Int): Color =
    GalaxyArmPalette[armIndex.mod(GalaxyArmPalette.size)]

/**
 * Reusable per-frame scratch buffers to ensure zero heap allocations during 60fps 3D rendering
 * even when projecting and depth-sorting 500–1,000+ memory stars.
 */
private class GalaxyFrameScratch {
    var capacity: Int = 0
    var projX: FloatArray = FloatArray(0)
    var projY: FloatArray = FloatArray(0)
    var projZ: FloatArray = FloatArray(0)
    var projScale: FloatArray = FloatArray(0)
    var sortOrder: IntArray = IntArray(0)
    val tmp4: FloatArray = FloatArray(4)
    val tmpMid4: FloatArray = FloatArray(4)
    val srcQuad8: FloatArray = FloatArray(8)
    val dstQuad8: FloatArray = FloatArray(8)
    val polyMatrix: AndroidMatrix = AndroidMatrix()
    val diskPaint: AndroidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG).apply {
        blendMode = AndroidBlendMode.SCREEN
    }
    val scratchPath: Path = Path()

    // Reusable AABB slots for screen-space label collision culling (x0, y0, x1, y1 per drawn label)
    val labelBoxes: FloatArray = FloatArray(40 * 4)

    fun ensureCapacity(n: Int) {
        if (n <= capacity) return
        val nextCap = max(n, capacity * 2).coerceAtLeast(64)
        capacity = nextCap
        projX = FloatArray(nextCap)
        projY = FloatArray(nextCap)
        projZ = FloatArray(nextCap)
        projScale = FloatArray(nextCap)
        sortOrder = IntArray(nextCap) { it }
    }

    /**
     * Back-to-front insertion sort on [sortOrder] by [projZ] ascending (farthest drawn first).
     * Because the galaxy swirls slowly, frame-to-frame order is >99% sorted -> O(N) runtime!
     */
    fun sortBackToFront(n: Int) {
        // Ensure sortOrder holds a valid permutation of 0 until n (reinitialize if size changed)
        var valid = true
        for (i in 0 until n) {
            if (sortOrder[i] >= n) {
                valid = false
                break
            }
        }
        if (!valid) {
            for (i in 0 until n) sortOrder[i] = i
        }
        for (i in 1 until n) {
            val keyIdx = sortOrder[i]
            val keyZ = projZ[keyIdx]
            var j = i - 1
            while (j >= 0 && projZ[sortOrder[j]] > keyZ) {
                sortOrder[j + 1] = sortOrder[j]
                j--
            }
            sortOrder[j + 1] = keyIdx
        }
    }
}

@Composable
private fun GalaxyHudPill(
    zoomProvider: () -> Float,
    tiltProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val hudText by remember(zoomProvider, tiltProvider) {
        derivedStateOf {
            val zoomPct = (zoomProvider() * 100f).toInt()
            val tiltDeg = tiltProvider().toInt()
            "3D $tiltDeg° • $zoomPct% • Drag to orbit · Pinch"
        }
    }
    Surface(
        color = Color(0xFF101628).copy(alpha = 0.82f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
            .border(0.5.dp, GalaxyTeal.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
    ) {
        Text(
            text = hudText,
            style = MaterialTheme.typography.labelSmall,
            color = GalaxyMist,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun GalaxyBackdrop(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val minDim = min(w, h)
            if (w <= 0f || h <= 0f || minDim <= 0f) {
                onDrawBehind {
                    drawRect(GalaxyVoid)
                }
            } else {
                val centerNebula = Brush.radialGradient(
                    colors = listOf(Color(0xFF1E2952).copy(alpha = 0.72f), Color.Transparent),
                    center = Offset(w * 0.5f, h * 0.46f),
                    radius = (minDim * 0.82f).coerceAtLeast(1f)
                )
                val plumCenter = Offset(w * 0.18f, h * 0.24f)
                val plumRadius = (minDim * 0.44f).coerceAtLeast(1f)
                val plumNebula = Brush.radialGradient(
                    colors = listOf(Color(0xFF54257D).copy(alpha = 0.36f), Color.Transparent),
                    center = plumCenter,
                    radius = plumRadius
                )
                val tealCenter = Offset(w * 0.82f, h * 0.76f)
                val tealRadius = (minDim * 0.48f).coerceAtLeast(1f)
                val tealNebula = Brush.radialGradient(
                    colors = listOf(Color(0xFF12545D).copy(alpha = 0.32f), Color.Transparent),
                    center = tealCenter,
                    radius = tealRadius
                )
                onDrawBehind {
                    drawRect(GalaxyVoid)
                    drawRect(brush = centerNebula)
                    drawCircle(brush = plumNebula, radius = plumRadius, center = plumCenter)
                    drawCircle(brush = tealNebula, radius = tealRadius, center = tealCenter)
                    galaxyFieldStars.forEach { star ->
                        val alpha = (0.32f + 0.68f * star.phase) * star.brightness
                        val center = Offset(star.x * w, star.y * h)
                        val radius = star.radiusDp.dp.toPx()
                        val tint = if (star.white) GalaxyStarWhite else galaxyArmColor(star.colorIndex)
                        if (star.spiked) {
                            val spike = radius * 5.2f
                            val spikeColor = tint.copy(alpha = alpha * 0.68f)
                            drawLine(
                                spikeColor,
                                Offset(center.x - spike, center.y),
                                Offset(center.x + spike, center.y),
                                strokeWidth = 1.1f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                spikeColor,
                                Offset(center.x, center.y - spike),
                                Offset(center.x, center.y + spike),
                                strokeWidth = 1.1f,
                                cap = StrokeCap.Round
                            )
                        }
                        drawCircle(color = tint.copy(alpha = alpha), radius = radius, center = center)
                    }
                }
            }
        }
    )
}

@Composable
private fun Galaxy3DCanvas(
    graphData: MemoryGraphData,
    selectedNodeId: String?,
    zoomProvider: () -> Float,
    panProvider: () -> Offset,
    tiltProvider: () -> Float,
    orbitYawProvider: () -> Float,
    animTimeProvider: () -> Float,
    onOrbitDrag: (dx: Float, dy: Float) -> Unit,
    onPinchPan: (zoomDelta: Float, panDelta: Offset, centroid: Offset, viewport: Offset) -> Unit,
    onSelectNode: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    // Decode matching spiral galaxy dust texture (896x896 via inSampleSize=2) once off the main thread
    val galaxyBitmap by produceState<Bitmap?>(initialValue = null, key1 = graphData.armCount) {
        val resId = when (graphData.armCount) {
            2 -> R.drawable.galaxy_2
            3 -> R.drawable.galaxy_3
            else -> R.drawable.galaxy_4
        }
        value = withContext(Dispatchers.Default) {
            runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 2
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeResource(context.resources, resId, opts)
            }.getOrNull()
        }
    }
    DisposableEffect(galaxyBitmap) {
        val bmp = galaxyBitmap
        onDispose {
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    val ambientField: AmbientGalaxyField = remember(graphData.armCount) {
        MemoryGraphEngine.buildAmbientField(
            armCount = graphData.armCount,
            particleCount = AMBIENT_PARTICLE_COUNT
        )
    }

    val labelStyle = remember {
        TextStyle(
            color = GalaxyStarWhite,
            fontSize = 11.sp
        )
    }
    // Lazy bounded label layout cache — avoids eagerly measuring 500+ labels on composition
    val labelCache = remember(graphData.nodes, labelStyle) {
        HashMap<String, TextLayoutResult>(32)
    }

    val nodeIndexById = remember(graphData.nodes) {
        HashMap<String, Int>(graphData.nodes.size).apply {
            graphData.nodes.forEachIndexed { idx, node -> put(node.memory.id, idx) }
        }
    }
    val selectedNeighbors = remember(graphData.edges, selectedNodeId) {
        if (selectedNodeId != null) {
            buildSet {
                add(selectedNodeId)
                graphData.edges.forEach { edge ->
                    if (edge.fromId == selectedNodeId) add(edge.toId)
                    if (edge.toId == selectedNodeId) add(edge.fromId)
                }
            }
        } else {
            emptySet()
        }
    }
    val edgesToDraw = remember(graphData.edges, selectedNodeId, nodeIndexById, graphData.nodes) {
        if (selectedNodeId != null) {
            val highlighted = ArrayList<MemoryGraphEdge>(MAX_HIGHLIGHTED_EDGES)
            val background = ArrayList<MemoryGraphEdge>(MAX_DIMMED_EDGES)
            graphData.edges.forEach { edge ->
                if (edge.fromId == selectedNodeId || edge.toId == selectedNodeId) {
                    if (highlighted.size < MAX_HIGHLIGHTED_EDGES) highlighted.add(edge)
                } else if (background.size < MAX_DIMMED_EDGES) {
                    background.add(edge)
                }
            }
            background + highlighted
        } else if (graphData.edges.size <= MAX_IDLE_EDGES) {
            graphData.edges
        } else {
            graphData.edges
                .sortedWith(
                    compareByDescending<MemoryGraphEdge> { it.weight }
                        .thenByDescending {
                            val fromPinned = nodeIndexById[it.fromId]?.let { idx -> graphData.nodes[idx].memory.pinned } == true
                            val toPinned = nodeIndexById[it.toId]?.let { idx -> graphData.nodes[idx].memory.pinned } == true
                            (if (fromPinned) 1 else 0) + (if (toPinned) 1 else 0)
                        }
                        .thenBy { it.fromId }
                        .thenBy { it.toId }
                )
                .take(MAX_IDLE_EDGES)
        }
    }

    // Pre-rank label candidates once per graph update (pinned cores + highest-degree hubs first)
    val rankedLabelIndices = remember(graphData.nodes) {
        graphData.nodes.indices.sortedWith(
            compareByDescending<Int> { if (graphData.nodes[it].memory.pinned) 1 else 0 }
                .thenByDescending { graphData.nodes[it].degree }
                .thenByDescending { graphData.nodes[it].memory.updatedAt }
        )
    }

    val scratch = remember { GalaxyFrameScratch() }

    // Pre-allocated Stroke styles (zero per-frame allocations in draw loop)
    val strokePx = with(density) {
        remember(density) {
            object {
                val armGlow = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round)
                val armCore = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                val edgeThin = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round)
                val edgeMed = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                val edgeHighlight = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                val edgeGlowThin = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                val edgeGlowHighlight = Stroke(width = 6.2.dp.toPx(), cap = StrokeCap.Round)
                val pulseRing = Stroke(width = 1.6.dp.toPx())
                val spikeStrokeWidth = 1.15.dp.toPx()
                val labelPadH = 4.5.dp.toPx()
                val labelPadV = 1.5.dp.toPx()
                val labelCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                val labelGap = 4.dp.toPx()
                val baseHitRadius = 28.dp.toPx()
            }
        }
    }

    val latestNodes = rememberUpdatedState(graphData.nodes)
    val latestZoomProvider = rememberUpdatedState(zoomProvider)
    val latestPanProvider = rememberUpdatedState(panProvider)
    val latestTiltProvider = rememberUpdatedState(tiltProvider)
    val latestOrbitYawProvider = rememberUpdatedState(orbitYawProvider)
    val latestAnimTimeProvider = rememberUpdatedState(animTimeProvider)
    val latestOnOrbitDrag = rememberUpdatedState(onOrbitDrag)
    val latestOnPinchPan = rememberUpdatedState(onPinchPan)
    val latestOnSelectNode = rememberUpdatedState(onSelectNode)

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            val touchSlop = viewConfiguration.touchSlop
            val tapScratch = FloatArray(4)
            awaitEachGesture {
                val firstDown = awaitFirstDown(requireUnconsumed = false)
                val downPos = firstDown.position
                var moved = false
                var sawMultiTouch = false
                var totalDrag = 0f

                do {
                    val event = awaitPointerEvent()
                    val pressedCount = event.changes.count { it.pressed }
                    if (pressedCount >= 2) {
                        sawMultiTouch = true
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (zoomChange != 1f || panChange != Offset.Zero) {
                            moved = true
                            latestOnPinchPan.value(
                                zoomChange,
                                panChange,
                                centroid,
                                Offset(size.width.toFloat(), size.height.toFloat())
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } else if (pressedCount == 1 && !sawMultiTouch) {
                        val change = event.changes.firstOrNull { it.pressed }
                        if (change != null) {
                            val delta = change.position - change.previousPosition
                            totalDrag += hypot(delta.x, delta.y)
                            if (totalDrag > touchSlop) {
                                moved = true
                                latestOnOrbitDrag.value(delta.x, delta.y)
                                change.consume()
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })

                // Clean single tap -> accurate 3D depth-aware star selection
                if (!moved && !sawMultiTouch) {
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    if (width > 0f && height > 0f) {
                        val zoom = latestZoomProvider.value()
                        val pan = latestPanProvider.value()
                        val tilt = latestTiltProvider.value()
                        val animTime = latestAnimTimeProvider.value()
                        val swirlDeg = GalaxyProjection.swirlAngleDegrees(animTime, latestOrbitYawProvider.value())
                        val proj = GalaxyProjection(
                            width = width,
                            height = height,
                            zoom = zoom,
                            panX = pan.x,
                            panY = pan.y,
                            rotationDegrees = swirlDeg,
                            tiltDegrees = tilt
                        )
                        val hitRadius = strokePx.baseHitRadius * zoom.coerceIn(0.85f, 1.45f)
                        var bestId: String? = null
                        var bestScore = Float.POSITIVE_INFINITY
                        val nodes = latestNodes.value
                        for (i in nodes.indices) {
                            val node = nodes[i]
                            proj.projectAnimatedNodeInto(node, animTime, tapScratch, 0)
                            val dist = hypot(downPos.x - tapScratch[0], downPos.y - tapScratch[1])
                            if (dist <= hitRadius) {
                                // Prefer closer distance, with mild tie-breaking toward frontmost 3D stars
                                val depthBonus = tapScratch[2] * 8f
                                val score = dist - depthBonus
                                if (score < bestScore) {
                                    bestScore = score
                                    bestId = node.memory.id
                                }
                            }
                        }
                        latestOnSelectNode.value(bestId)
                    }
                }
            }
        }
    ) {
        val w = size.width
        val h = size.height
        val minDim = min(w, h)
        if (w <= 0f || h <= 0f || minDim <= 0f) return@Canvas

        val zoomScale = zoomProvider()
        val panOffset = panProvider()
        val tiltDeg = tiltProvider()
        val animTime = animTimeProvider()
        val swirlDeg = GalaxyProjection.swirlAngleDegrees(animTime, orbitYawProvider())

        val proj = GalaxyProjection(
            width = w,
            height = h,
            zoom = zoomScale,
            panX = panOffset.x,
            panY = panOffset.y,
            rotationDegrees = swirlDeg,
            tiltDegrees = tiltDeg
        )

        // 1. 3D Perspective Textured Spiral Dust Disk (galaxy_2 / galaxy_3 / galaxy_4)
        val bmp = galaxyBitmap
        if (bmp != null && !bmp.isRecycled) {
            drawPerspectiveGalaxyTexture(
                bitmap = bmp,
                projection = proj,
                tiltDeg = tiltDeg,
                scratch = scratch
            )
        }

        // 2. Subtle 3D perspective spiral arm guide filaments
        drawSpiralArms3D(
            arms = graphData.arms,
            projection = proj,
            scratch = scratch,
            glowStroke = strokePx.armGlow,
            coreStroke = strokePx.armCore
        )

        // 3. Far-side ambient 3D swirling cosmic dust & micro-stars (behind galactic core)
        drawAmbientField3D(
            field = ambientField,
            projection = proj,
            animTime = animTime,
            zoomScale = zoomScale,
            drawFrontHalf = false,
            scratch = scratch
        )

        // 4. 3D Volumetric Galactic Core Bulge Glow (centered at projected (0.5, 0.5, 0))
        proj.projectInto(0.5f, 0.5f, 0f, scratch.tmp4, 0)
        val coreCenter = Offset(scratch.tmp4[0], scratch.tmp4[1])
        drawVolumetricGalacticCore(
            coreCenter = coreCenter,
            diameter = proj.diameter,
            tiltDeg = tiltDeg,
            animTime = animTime
        )

        // 5. Project all memory stars into reusable flat buffers (zero allocations)
        val nodes = graphData.nodes
        val n = nodes.size
        scratch.ensureCapacity(n)
        for (i in 0 until n) {
            proj.projectAnimatedNodeInto(nodes[i], animTime, scratch.tmp4, 0)
            scratch.projX[i] = scratch.tmp4[0]
            scratch.projY[i] = scratch.tmp4[1]
            scratch.projZ[i] = scratch.tmp4[2]
            scratch.projScale[i] = scratch.tmp4[3]
        }

        // 6. 3D Curved Shared-Tag Constellation Arcs
        val denseGraph = n > 80
        edgesToDraw.forEach { edge ->
            val fromIdx = nodeIndexById[edge.fromId] ?: return@forEach
            val toIdx = nodeIndexById[edge.toId] ?: return@forEach
            val x1 = scratch.projX[fromIdx]
            val y1 = scratch.projY[fromIdx]
            val x2 = scratch.projX[toIdx]
            val y2 = scratch.projY[toIdx]

            // Viewport cull completely off-screen edges
            if ((x1 < -60f && x2 < -60f) || (x1 > w + 60f && x2 > w + 60f) ||
                (y1 < -60f && y2 < -60f) || (y1 > h + 60f && y2 > h + 60f)
            ) return@forEach

            val isHighlighted = selectedNodeId != null &&
                (edge.fromId == selectedNodeId || edge.toId == selectedNodeId)
            val avgDepth = (scratch.projZ[fromIdx] + scratch.projZ[toIdx]) * 0.5f
            val depthFade = GalaxyProjection.depthBrightness(avgDepth).coerceIn(0.42f, 1.05f)
            val baseEdgeAlpha = when {
                isHighlighted -> 0.90f
                selectedNodeId != null -> 0.07f
                denseGraph -> 0.24f
                else -> 0.38f
            }
            val edgeAlpha = (baseEdgeAlpha * depthFade).coerceIn(0.04f, 0.95f)
            val accent = if (isHighlighted) {
                GalaxyGold
            } else {
                galaxyArmColor(nodes[fromIdx].armIndex)
            }

            // Compute a gentle 3D arched midpoint curving slightly toward the core and lifted in Z
            val fromNode = nodes[fromIdx]
            val toNode = nodes[toIdx]
            val mx = (fromNode.normalizedX + toNode.normalizedX) * 0.5f
            val my = (fromNode.normalizedY + toNode.normalizedY) * 0.5f
            val mz = (fromNode.normalizedZ + toNode.normalizedZ) * 0.5f + 0.025f
            val pulledMx = mx + (0.5f - mx) * 0.18f
            val pulledMy = my + (0.5f - my) * 0.18f
            proj.projectInto(pulledMx, pulledMy, mz, scratch.tmpMid4, 0)

            val path = scratch.scratchPath
            path.reset()
            path.moveTo(x1, y1)
            path.quadraticTo(scratch.tmpMid4[0], scratch.tmpMid4[1], x2, y2)

            if (isHighlighted) {
                drawPath(
                    path = path,
                    color = accent.copy(alpha = edgeAlpha * 0.26f),
                    style = strokePx.edgeGlowHighlight
                )
                drawPath(
                    path = path,
                    color = accent.copy(alpha = edgeAlpha),
                    style = strokePx.edgeHighlight
                )
            } else {
                if (!denseGraph) {
                    drawPath(
                        path = path,
                        color = accent.copy(alpha = edgeAlpha * 0.22f),
                        style = strokePx.edgeGlowThin
                    )
                }
                drawPath(
                    path = path,
                    color = accent.copy(alpha = edgeAlpha),
                    style = if (edge.weight >= 2) strokePx.edgeMed else strokePx.edgeThin
                )
            }
        }

        // 7. Back-to-Front Depth Sort & 3D Memory Star Rendering (Painter's Algorithm)
        scratch.sortBackToFront(n)
        val densityScale = when {
            n > 400 -> 0.64f
            n > 200 -> 0.74f
            n > 90 -> 0.84f
            else -> 1.0f
        }
        val zoomRadiusFactor = zoomScale.coerceIn(0.75f, 1.75f) * densityScale

        for (orderPos in 0 until n) {
            val idx = scratch.sortOrder[orderPos]
            val sx = scratch.projX[idx]
            val sy = scratch.projY[idx]
            if (sx < -48f || sx > w + 48f || sy < -48f || sy > h + 48f) continue

            val node = nodes[idx]
            val depth = scratch.projZ[idx]
            val persp = scratch.projScale[idx].coerceIn(0.65f, 1.65f)
            val isSelected = node.memory.id == selectedNodeId
            val isDimmed = selectedNodeId != null && node.memory.id !in selectedNeighbors

            val depthAlpha = GalaxyProjection.depthBrightness(depth)
            val twinkle = GalaxyProjection.starTwinkle(animTime, node.phaseOffset)
            val alpha = ((if (isDimmed) 0.22f else 1f) * depthAlpha * twinkle).coerceIn(0.14f, 1f)
            val accent = if (node.memory.pinned) GalaxyGold else galaxyArmColor(node.armIndex)

            val baseRadiusDp = 2.9f + node.degree.coerceAtMost(6) * 0.55f +
                (if (node.memory.pinned) 1.55f else 0f) +
                (if (isSelected) 1.4f else 0f)
            val radius = (baseRadiusDp.dp.toPx() * zoomRadiusFactor * persp).coerceAtLeast(1.8f)

            val detailedStar = !denseGraph || node.memory.pinned || isSelected || zoomScale >= 1.7f
            drawMemoryStar3D(
                center = Offset(sx, sy),
                radius = radius,
                accent = accent,
                alpha = alpha,
                spiked = node.memory.pinned || isSelected,
                detailed = detailedStar,
                spikeStrokeWidth = strokePx.spikeStrokeWidth
            )

            if (isSelected) {
                // Smooth expanding 3D pulse ring locked onto the swirling star
                val pulsePhase = (animTime * 0.65f) % 1f
                drawCircle(
                    color = accent.copy(alpha = (1f - pulsePhase) * 0.78f),
                    radius = radius + (18.dp.toPx() * persp * pulsePhase),
                    center = Offset(sx, sy),
                    style = strokePx.pulseRing
                )
            }
        }

        // 8. Near-side ambient 3D swirling cosmic dust & micro-stars (in front of galactic core)
        drawAmbientField3D(
            field = ambientField,
            projection = proj,
            animTime = animTime,
            zoomScale = zoomScale,
            drawFrontHalf = true,
            scratch = scratch
        )

        // 9. Smart LOD & Screen-Space Overlap-Culled Star Labels (scales effortlessly to 1,000+ stars)
        val maxLabels = when {
            zoomScale >= 2.1f -> 30
            zoomScale >= 1.4f -> 22
            n > 200 -> 12
            else -> 16
        }
        var drawnLabels = 0
        val labelBoxes = scratch.labelBoxes

        fun tryDrawLabel(nodeIdx: Int, forceDraw: Boolean) {
            if (drawnLabels >= maxLabels && !forceDraw) return
            val node = nodes[nodeIdx]
            val isSelected = node.memory.id == selectedNodeId
            val isDimmed = selectedNodeId != null && node.memory.id !in selectedNeighbors
            if (isDimmed && !forceDraw) return

            val sx = scratch.projX[nodeIdx]
            val sy = scratch.projY[nodeIdx]
            val persp = scratch.projScale[nodeIdx].coerceIn(0.70f, 1.55f)
            if (sx < 12f || sx > w - 12f || sy < 12f || sy > h - 20f) return

            val layout = labelCache[node.memory.id] ?: run {
                if (labelCache.size >= MAX_CACHED_LABELS) {
                    labelCache.clear()
                }
                val rawTitle = node.memory.title.ifBlank { "Untitled" }
                val truncated = if (rawTitle.length > 16) rawTitle.take(15) + "…" else rawTitle
                textMeasurer.measure(
                    text = truncated,
                    style = labelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                ).also { labelCache[node.memory.id] = it }
            }

            val baseRadiusDp = 2.9f + node.degree.coerceAtMost(6) * 0.55f +
                (if (node.memory.pinned) 1.55f else 0f) +
                (if (isSelected) 1.4f else 0f)
            val radius = (baseRadiusDp.dp.toPx() * zoomRadiusFactor * persp).coerceAtLeast(1.8f)

            val labelW = layout.size.width.toFloat()
            val labelH = layout.size.height.toFloat()
            val labelX = sx - labelW / 2f
            val labelY = sy + radius + strokePx.labelGap
            val boxX0 = labelX - strokePx.labelPadH
            val boxY0 = labelY - strokePx.labelPadV
            val boxX1 = labelX + labelW + strokePx.labelPadH
            val boxY1 = labelY + labelH + strokePx.labelPadV

            if (boxX1 < 0f || boxX0 > w || boxY1 < 0f || boxY0 > h) return

            if (!forceDraw) {
                for (b in 0 until drawnLabels) {
                    val base = b * 4
                    if (boxX0 < labelBoxes[base + 2] + 4f &&
                        boxX1 > labelBoxes[base] - 4f &&
                        boxY0 < labelBoxes[base + 3] + 3f &&
                        boxY1 > labelBoxes[base + 1] - 3f
                    ) {
                        return // overlaps a higher-priority label
                    }
                }
            }

            if (drawnLabels < 40) {
                val base = drawnLabels * 4
                labelBoxes[base] = boxX0
                labelBoxes[base + 1] = boxY0
                labelBoxes[base + 2] = boxX1
                labelBoxes[base + 3] = boxY1
                drawnLabels++
            }

            val depthAlpha = GalaxyProjection.depthBrightness(scratch.projZ[nodeIdx]).coerceIn(0.62f, 1f)
            val accent = if (node.memory.pinned) GalaxyGold else galaxyArmColor(node.armIndex)
            drawRoundRect(
                color = GalaxyVoid.copy(alpha = 0.72f * depthAlpha),
                topLeft = Offset(boxX0, boxY0),
                size = Size(boxX1 - boxX0, boxY1 - boxY0),
                cornerRadius = strokePx.labelCorner
            )
            drawText(
                textLayoutResult = layout,
                color = (if (isSelected) accent else GalaxyStarWhite).copy(alpha = depthAlpha),
                topLeft = Offset(labelX, labelY)
            )
        }

        // Priority 1: Selected star
        selectedNodeId?.let { selId ->
            nodeIndexById[selId]?.let { tryDrawLabel(it, forceDraw = true) }
        }
        // Priority 2: Direct neighbors of selected star
        if (selectedNeighbors.isNotEmpty()) {
            selectedNeighbors.forEach { neighborId ->
                if (neighborId != selectedNodeId) {
                    nodeIndexById[neighborId]?.let { tryDrawLabel(it, forceDraw = false) }
                }
            }
        }
        // Priority 3: Top pinned cores & highest-degree hubs (preferring near-side stars)
        for (i in rankedLabelIndices.indices) {
            if (drawnLabels >= maxLabels) break
            val idx = rankedLabelIndices[i]
            if (nodes[idx].memory.id != selectedNodeId) {
                tryDrawLabel(idx, forceDraw = false)
            }
        }
    }
}

private fun DrawScope.drawPerspectiveGalaxyTexture(
    bitmap: Bitmap,
    projection: GalaxyProjection,
    tiltDeg: Float,
    scratch: GalaxyFrameScratch
) {
    val bw = bitmap.width.toFloat()
    val bh = bitmap.height.toFloat()
    if (bw <= 0f || bh <= 0f) return

    val src = scratch.srcQuad8
    src[0] = 0f; src[1] = 0f
    src[2] = bw; src[3] = 0f
    src[4] = bw; src[5] = bh
    src[6] = 0f; src[7] = bh

    val dst = scratch.dstQuad8
    projection.projectDiskQuad(dst, scratch.tmp4)

    // Guard against degenerate perspective quads at extreme grazing angles
    for (i in 0 until 8) {
        if (!dst[i].isFinite()) return
    }

    val matrix = scratch.polyMatrix
    matrix.reset()
    if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return

    // Gently soften flat disk texture at near edge-on angles while the 3D bulge and particles shine
    val edgeFade = if (tiltDeg > 66f) {
        (1f - (tiltDeg - 66f) / 28f).coerceIn(0.45f, 1f)
    } else {
        1f
    }
    scratch.diskPaint.alpha = (224 * edgeFade).toInt().coerceIn(80, 235)
    drawContext.canvas.nativeCanvas.drawBitmap(bitmap, matrix, scratch.diskPaint)
}

private fun DrawScope.drawVolumetricGalacticCore(
    coreCenter: Offset,
    diameter: Float,
    tiltDeg: Float,
    animTime: Float
) {
    val breathe = 1f + sin(animTime.toDouble() * 0.7).toFloat() * 0.04f
    val edgeBoost = 1f + ((tiltDeg - 45f).coerceAtLeast(0f) / 40f) * 0.35f
    val coreRadius = (diameter * 0.145f * breathe * edgeBoost).coerceAtLeast(6f)
    if (!coreCenter.x.isFinite() || !coreCenter.y.isFinite()) return

    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color(0xFFFFF7E2).copy(alpha = 0.62f),
                0.24f to GalaxyGold.copy(alpha = 0.42f),
                0.56f to GalaxyPlum.copy(alpha = 0.14f),
                1.0f to Color.Transparent
            ),
            center = coreCenter,
            radius = coreRadius
        ),
        radius = coreRadius,
        center = coreCenter
    )
}

private fun DrawScope.drawSpiralArms3D(
    arms: List<GalaxyArmGuide>,
    projection: GalaxyProjection,
    scratch: GalaxyFrameScratch,
    glowStroke: Stroke,
    coreStroke: Stroke
) {
    val tmp = scratch.tmp4
    val path = scratch.scratchPath
    arms.forEach { arm ->
        if (arm.points.size < 2) return@forEach
        path.reset()
        arm.points.forEachIndexed { index, point ->
            projection.projectInto(point.x, point.y, point.z, tmp, 0)
            if (index == 0) path.moveTo(tmp[0], tmp[1])
            else path.lineTo(tmp[0], tmp[1])
        }
        val color = galaxyArmColor(arm.armIndex)
        drawPath(
            path = path,
            color = color.copy(alpha = 0.08f),
            style = glowStroke
        )
        drawPath(
            path = path,
            color = color.copy(alpha = 0.20f),
            style = coreStroke
        )
    }
}

private fun DrawScope.drawAmbientField3D(
    field: AmbientGalaxyField,
    projection: GalaxyProjection,
    animTime: Float,
    zoomScale: Float,
    drawFrontHalf: Boolean,
    scratch: GalaxyFrameScratch
) {
    val w = size.width
    val h = size.height
    val tmp = scratch.tmp4
    val baseSizePx = 1.25.dp.toPx() * zoomScale.coerceIn(0.7f, 1.6f)
    val degToRad = (PI / 180.0).toFloat()

    for (i in 0 until field.count) {
        val r = field.radius[i]
        val theta = field.baseTheta[i] + field.differentialDegPerSec[i] * animTime * degToRad
        val nx = 0.5f + cos(theta) * r
        val ny = 0.5f + sin(theta) * r
        val nz = field.z[i]

        projection.projectInto(nx, ny, nz, tmp, 0)
        val depth = tmp[2]
        if (drawFrontHalf) {
            if (depth < 0f) continue
        } else {
            if (depth >= 0f) continue
        }

        val sx = tmp[0]
        val sy = tmp[1]
        if (sx < -12f || sx > w + 12f || sy < -12f || sy > h + 12f) continue

        val persp = tmp[3].coerceIn(0.65f, 1.6f)
        val depthFade = GalaxyProjection.depthBrightness(depth)
        val alpha = (field.baseAlpha[i] * depthFade).coerceIn(0.08f, 0.82f)
        val radius = (baseSizePx * field.sizeFactor[i] * persp).coerceAtLeast(0.75f)
        val tint = if (i % 3 == 0) GalaxyStarWhite else galaxyArmColor(field.colorIndex[i])

        drawCircle(
            color = tint.copy(alpha = alpha * 0.28f),
            radius = radius * 2.2f,
            center = Offset(sx, sy)
        )
        drawCircle(
            color = tint.copy(alpha = alpha),
            radius = radius,
            center = Offset(sx, sy)
        )
    }
}

private fun DrawScope.drawMemoryStar3D(
    center: Offset,
    radius: Float,
    accent: Color,
    alpha: Float,
    spiked: Boolean,
    detailed: Boolean,
    spikeStrokeWidth: Float
) {
    if (detailed) {
        drawCircle(color = accent.copy(alpha = 0.09f * alpha), radius = radius * 3.6f, center = center)
        drawCircle(color = accent.copy(alpha = 0.22f * alpha), radius = radius * 2.25f, center = center)
        drawCircle(color = accent.copy(alpha = 0.42f * alpha), radius = radius * 1.48f, center = center)
    } else {
        drawCircle(color = accent.copy(alpha = 0.22f * alpha), radius = radius * 2.15f, center = center)
    }
    if (spiked) {
        val spike = radius * 3.5f
        val spikeColor = GalaxyStarWhite.copy(alpha = 0.84f * alpha)
        drawLine(
            spikeColor,
            Offset(center.x - spike, center.y),
            Offset(center.x + spike, center.y),
            strokeWidth = spikeStrokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            spikeColor,
            Offset(center.x, center.y - spike),
            Offset(center.x, center.y + spike),
            strokeWidth = spikeStrokeWidth,
            cap = StrokeCap.Round
        )
    }
    drawCircle(color = accent.copy(alpha = 0.96f * alpha), radius = radius, center = center)
    drawCircle(color = GalaxyStarWhite.copy(alpha = 0.95f * alpha), radius = radius * 0.42f, center = center)
}

@Composable
private fun SelectedMemoryInspector(
    node: MemoryGraphNode,
    onTogglePin: () -> Unit,
    onSelectTag: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val updatedText = remember(node.memory.updatedAt) {
        InspectorDateFormatter.format(
            Instant.ofEpochMilli(node.memory.updatedAt).atZone(ZoneId.systemDefault())
        )
    }

    Surface(
        color = colors.surface,
        tonalElevation = 3.dp,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .border(
                1.dp,
                (if (node.memory.pinned) colors.tertiary else colors.primary).copy(alpha = 0.55f),
                RoundedCornerShape(12.dp)
            )
            .testTag("memory_viz_inspector_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.memory.title.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (node.memory.pinned) colors.tertiary else colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${node.degree} linked • Updated $updatedText",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onTogglePin,
                    modifier = Modifier.testTag("memory_viz_inspector_pin_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = if (node.memory.pinned) "Unpin memory" else "Pin memory",
                        tint = if (node.memory.pinned) colors.tertiary else colors.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("memory_viz_inspector_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close memory details",
                        tint = colors.onSurfaceVariant
                    )
                }
            }

            if (node.memory.body.isNotBlank()) {
                Text(
                    text = node.memory.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (node.tags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    node.tags.forEach { tag ->
                        Surface(
                            color = colors.secondary.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .border(0.5.dp, colors.secondary.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .clickable { onSelectTag(tag) }
                        ) {
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TagClusterDistributionPanel(
    tagStats: List<TagClusterStat>,
    selectedTag: String?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleTag: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .border(0.5.dp, colors.outline, RoundedCornerShape(12.dp))
            .testTag("memory_viz_tag_distribution")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "SPIRAL ARMS (TOP ${tagStats.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.secondary
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse spiral arms" else "Expand spiral arms",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tagStats.forEach { stat ->
                        val isSelected = stat.tag == selectedTag
                        val barColor = if (isSelected) colors.primary else colors.secondary
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onToggleTag(stat.tag) }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "#${stat.tag}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) colors.primary else colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(88.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(stat.ratio.coerceIn(0.08f, 1f))
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(barColor)
                                )
                            }
                            Text(
                                text = "${stat.count}",
                                style = MaterialTheme.typography.labelSmall,
                                color = barColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyVisualizationState(
    hasActiveFilter: Boolean,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .background(GalaxyVoid.copy(alpha = 0.62f), RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Stars,
                contentDescription = null,
                tint = GalaxyGold,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.memory_viz_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = GalaxyStarWhite,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.memory_viz_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = GalaxyMist,
                textAlign = TextAlign.Center
            )
            if (hasActiveFilter) {
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onClearFilters,
                    modifier = Modifier.testTag("memory_viz_clear_filters_button")
                ) {
                    Text(stringResource(R.string.memory_viz_clear_filters))
                }
            }
        }
    }
}

@Composable
private fun VizStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .background(colors.background, RoundedCornerShape(8.dp))
            .border(0.5.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun LegendDot(color: Color, label: String, labelColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor
        )
    }
}
