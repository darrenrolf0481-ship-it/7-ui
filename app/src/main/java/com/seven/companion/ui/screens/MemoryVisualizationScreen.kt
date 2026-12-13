package com.seven.companion.ui.screens

import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.R
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.theme.LocalSevenColors
import com.seven.companion.ui.visualization.GalaxyArmGuide
import com.seven.companion.ui.visualization.MemoryGraphData
import com.seven.companion.ui.visualization.MemoryGraphEdge
import com.seven.companion.ui.visualization.MemoryGraphEngine
import com.seven.companion.ui.visualization.MemoryGraphNode
import com.seven.companion.ui.visualization.TagClusterStat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive Memory Visualization screen rendering Seven's local Room Memory Vault
 * as a pan/zoomable spiral galaxy. Shared tags form the arms, pinned memories sit in the core.
 * Zero network calls, zero extra dependencies, zero logging of memory contents.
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

    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    var selectedNodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var showTagPanel by rememberSaveable { mutableStateOf(true) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val zoomProvider = remember { { zoomScale } }
    val panProvider = remember { { panOffset } }

    val graphData: MemoryGraphData = remember(memories, selectedTag, pinnedOnly) {
        MemoryGraphEngine.buildGraph(
            memories = memories,
            selectedTag = selectedTag,
            pinnedOnly = pinnedOnly
        )
    }

    val selectedNode = remember(graphData.nodes, selectedNodeId) {
        graphData.nodes.firstOrNull { it.memory.id == selectedNodeId }
    }

    val resetViewport = {
        zoomScale = 1f
        panOffset = Offset.Zero
        selectedNodeId = null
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            color = colors.primary
                        )
                        Text(
                            text = stringResource(R.string.memory_viz_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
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

                // Telemetry summary tiles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VizStatTile("STARS", "${graphData.nodes.size}", colors.primary, Modifier.weight(1f))
                    VizStatTile("ARCS", "${graphData.edges.size}", colors.secondary, Modifier.weight(1f))
                    VizStatTile("CORES", "${graphData.pinnedCount}", colors.tertiary, Modifier.weight(1f))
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

        // Galaxy viewport. The disk stays dark in both themes so the spiral reads as space.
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
            if (graphData.nodes.isEmpty()) {
                EmptyVisualizationState(
                    hasActiveFilter = pinnedOnly || selectedTag != null,
                    onClearFilters = {
                        pinnedOnly = false
                        selectedTag = null
                        selectedNodeId = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                MemoryMeshCanvas(
                    graphData = graphData,
                    selectedNodeId = selectedNodeId,
                    zoomProvider = zoomProvider,
                    panProvider = panProvider,
                    onTransform = { zoomDelta, panDelta, centroid, viewport ->
                        if (
                            zoomDelta.isFinite() &&
                            panDelta.x.isFinite() && panDelta.y.isFinite() &&
                            centroid.x.isFinite() && centroid.y.isFinite() &&
                            viewport.x > 0f && viewport.y > 0f
                        ) {
                            val nextZoom = (zoomScale * zoomDelta).coerceIn(0.55f, 3f)
                            val (nextPanX, nextPanY) = MemoryGraphEngine.panAfterGesture(
                                panX = panOffset.x,
                                panY = panOffset.y,
                                zoom = zoomScale,
                                nextZoom = nextZoom,
                                centroidX = centroid.x,
                                centroidY = centroid.y,
                                panDeltaX = panDelta.x,
                                panDeltaY = panDelta.y,
                                centerX = viewport.x / 2f,
                                centerY = viewport.y / 2f
                            )
                            if (nextPanX.isFinite() && nextPanY.isFinite()) {
                                val panLimit = max(viewport.x, viewport.y).coerceAtLeast(1f) * 0.9f * nextZoom
                                zoomScale = nextZoom
                                panOffset = Offset(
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

                SelectedStarPulseOverlay(
                    selectedNode = selectedNode,
                    zoomProvider = zoomProvider,
                    panProvider = panProvider,
                    modifier = Modifier.fillMaxSize()
                )

                ZoomHintPill(
                    zoomProvider = zoomProvider,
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
        androidx.compose.animation.AnimatedVisibility(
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

private val GalaxyVoid = Color(0xFF070A16)
private val GalaxyTeal = Color(0xFF5EEAD4)
private val GalaxyPlum = Color(0xFFD4A5FF)
private val GalaxyGold = Color(0xFFF4C57A)
private val GalaxyStarWhite = Color(0xFFF7F8FF)
private val GalaxyMist = Color(0xFFC5D0E6)
private val GalaxyArmPalette = listOf(GalaxyTeal, GalaxyPlum, GalaxyGold, Color(0xFF9AADFF))
private val GalaxyOrbitDashEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 11f))
private const val MAX_IDLE_EDGES = 160
private const val MAX_DIMMED_EDGES = 80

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
    repeat(108) { index ->
        add(
            FieldStar(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radiusDp = if (index < 8) 1.35f + rng.nextFloat() * 0.7f else 0.35f + rng.nextFloat() * 0.85f,
                phase = rng.nextFloat(),
                brightness = 0.4f + rng.nextFloat() * 0.6f,
                spiked = index < 8,
                white = rng.nextFloat() < 0.74f,
                colorIndex = rng.nextInt(GalaxyArmPalette.size)
            )
        )
    }
}

private fun galaxyArmColor(armIndex: Int): Color =
    GalaxyArmPalette[armIndex.mod(GalaxyArmPalette.size)]

@Composable
private fun ZoomHintPill(
    zoomProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val zoomPercent by remember(zoomProvider) {
        derivedStateOf { (zoomProvider() * 100).toInt() }
    }
    Surface(
        color = Color(0xFF101628).copy(alpha = 0.82f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
            .border(0.5.dp, GalaxyTeal.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
    ) {
        Text(
            text = "$zoomPercent%  •  Drag, pinch, tap a star",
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
                    colors = listOf(Color(0xFF24315F), Color.Transparent),
                    center = Offset(w * 0.5f, h * 0.4f),
                    radius = (minDim * 0.78f).coerceAtLeast(1f)
                )
                val plumCenter = Offset(w * 0.2f, h * 0.26f)
                val plumRadius = (minDim * 0.4f).coerceAtLeast(1f)
                val plumNebula = Brush.radialGradient(
                    colors = listOf(Color(0xFF5B2A86).copy(alpha = 0.5f), Color.Transparent),
                    center = plumCenter,
                    radius = plumRadius
                )
                val tealCenter = Offset(w * 0.8f, h * 0.74f)
                val tealRadius = (minDim * 0.46f).coerceAtLeast(1f)
                val tealNebula = Brush.radialGradient(
                    colors = listOf(Color(0xFF145E66).copy(alpha = 0.42f), Color.Transparent),
                    center = tealCenter,
                    radius = tealRadius
                )
                onDrawBehind {
                    drawRect(GalaxyVoid)
                    drawRect(brush = centerNebula)
                    drawCircle(brush = plumNebula, radius = plumRadius, center = plumCenter)
                    drawCircle(brush = tealNebula, radius = tealRadius, center = tealCenter)
                    galaxyFieldStars.forEach { star ->
                        val alpha = (0.35f + 0.65f * star.phase) * star.brightness
                        val center = Offset(star.x * w, star.y * h)
                        val radius = star.radiusDp.dp.toPx()
                        val tint = if (star.white) GalaxyStarWhite else galaxyArmColor(star.colorIndex)
                        if (star.spiked) {
                            val spike = radius * 5.5f
                            val spikeColor = tint.copy(alpha = alpha * 0.75f)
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
private fun SelectedStarPulseOverlay(
    selectedNode: MemoryGraphNode?,
    zoomProvider: () -> Float,
    panProvider: () -> Offset,
    modifier: Modifier = Modifier
) {
    if (selectedNode == null) return
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(selectedNode.memory.id) {
        while (true) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(durationMillis = 1600, easing = LinearEasing))
        }
    }
    val accent = if (selectedNode.memory.pinned) GalaxyGold else galaxyArmColor(selectedNode.armIndex)
    val baseRadiusDp = 3.3f + selectedNode.degree.coerceAtMost(6) * 0.65f +
        if (selectedNode.memory.pinned) 1.5f else 0f

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val p = pulse.value
        if (p <= 0f) return@Canvas
        val zoom = zoomProvider()
        val pan = panProvider()
        val (x, y) = MemoryGraphEngine.projectGalaxyPoint(
            normalizedX = selectedNode.normalizedX,
            normalizedY = selectedNode.normalizedY,
            width = w,
            height = h,
            zoom = zoom,
            panX = pan.x,
            panY = pan.y
        )
        val radius = baseRadiusDp.dp.toPx() * zoom.coerceIn(0.8f, 1.55f)
        drawCircle(
            color = accent.copy(alpha = (1f - p) * 0.7f),
            radius = radius + (16.dp.toPx() * p),
            center = Offset(x, y),
            style = Stroke(width = 1.5.dp.toPx())
        )
    }
}

@Composable
private fun MemoryMeshCanvas(
    graphData: MemoryGraphData,
    selectedNodeId: String?,
    zoomProvider: () -> Float,
    panProvider: () -> Offset,
    onTransform: (zoomDelta: Float, panDelta: Offset, centroid: Offset, viewport: Offset) -> Unit,
    onSelectNode: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val labelStyle = remember {
        TextStyle(
            color = GalaxyStarWhite,
            fontSize = 11.sp
        )
    }
    val labelLayouts = remember(graphData.nodes, textMeasurer, labelStyle) {
        graphData.nodes.associate { node ->
            val rawTitle = node.memory.title.ifBlank { "Untitled" }
            val truncated = if (rawTitle.length > 16) rawTitle.take(15) + "…" else rawTitle
            node.memory.id to textMeasurer.measure(
                text = truncated,
                style = labelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    val nodeById = remember(graphData.nodes) {
        graphData.nodes.associateBy { it.memory.id }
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
    val edgesToDraw = remember(graphData.edges, selectedNodeId, nodeById) {
        if (selectedNodeId != null) {
            val highlighted = ArrayList<MemoryGraphEdge>()
            val background = ArrayList<MemoryGraphEdge>()
            graphData.edges.forEach { edge ->
                if (edge.fromId == selectedNodeId || edge.toId == selectedNodeId) {
                    highlighted.add(edge)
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
                            (if (nodeById[it.fromId]?.memory?.pinned == true) 1 else 0) +
                                (if (nodeById[it.toId]?.memory?.pinned == true) 1 else 0)
                        }
                        .thenBy { it.fromId }
                        .thenBy { it.toId }
                )
                .take(MAX_IDLE_EDGES)
        }
    }

    val scratchPath = remember { Path() }
    val baseHitRadiusPx = with(density) { 28.dp.toPx() }
    val latestNodes = rememberUpdatedState(graphData.nodes)
    val latestZoomProvider = rememberUpdatedState(zoomProvider)
    val latestPanProvider = rememberUpdatedState(panProvider)
    val latestOnTransform = rememberUpdatedState(onTransform)
    val latestOnSelectNode = rememberUpdatedState(onSelectNode)

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    latestOnTransform.value(
                        zoom,
                        pan,
                        centroid,
                        Offset(size.width.toFloat(), size.height.toFloat())
                    )
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    val zoom = latestZoomProvider.value()
                    val pan = latestPanProvider.value()
                    val hitRadiusPx = baseHitRadiusPx * zoom.coerceIn(0.85f, 1.45f)
                    var bestId: String? = null
                    var bestDist = hitRadiusPx
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    latestNodes.value.forEach { node ->
                        val (screenX, screenY) = MemoryGraphEngine.projectGalaxyPoint(
                            normalizedX = node.normalizedX,
                            normalizedY = node.normalizedY,
                            width = width,
                            height = height,
                            zoom = zoom,
                            panX = pan.x,
                            panY = pan.y
                        )
                        val dist = hypot(tapOffset.x - screenX, tapOffset.y - screenY)
                        if (dist <= bestDist) {
                            bestDist = dist
                            bestId = node.memory.id
                        }
                    }
                    latestOnSelectNode.value(bestId)
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val minDim = min(w, h)
        if (w <= 0f || h <= 0f || minDim <= 0f) return@Canvas

        val zoomScale = zoomProvider()
        val panOffset = panProvider()

        val project = { nx: Float, ny: Float ->
            val (x, y) = MemoryGraphEngine.projectGalaxyPoint(
                normalizedX = nx,
                normalizedY = ny,
                width = w,
                height = h,
                zoom = zoomScale,
                panX = panOffset.x,
                panY = panOffset.y
            )
            Offset(x, y)
        }

        val core = project(0.5f, 0.5f)
        drawGalaxyDisk(core, minDim, zoomScale)
        drawSpiralArms(graphData.arms, project, zoomScale, scratchPath)

        val projected = HashMap<String, Offset>(graphData.nodes.size)
        graphData.nodes.forEach { node ->
            projected[node.memory.id] = project(node.normalizedX, node.normalizedY)
        }

        edgesToDraw.forEach { edge ->
            val p1 = projected[edge.fromId] ?: return@forEach
            val p2 = projected[edge.toId] ?: return@forEach
            val isHighlighted = selectedNodeId != null &&
                (edge.fromId == selectedNodeId || edge.toId == selectedNodeId)
            val edgeAlpha = when {
                isHighlighted -> 0.92f
                selectedNodeId != null -> 0.08f
                else -> 0.45f
            }
            val accent = if (isHighlighted) {
                GalaxyGold
            } else {
                galaxyArmColor(nodeById[edge.fromId]?.armIndex ?: 0)
            }
            val strokePx = ((1.1f + edge.weight.coerceAtMost(3) * 0.55f) * (if (isHighlighted) 1.6f else 1f)).dp.toPx()
            val midX = (p1.x + p2.x) / 2f
            val midY = (p1.y + p2.y) / 2f
            val controlX = midX + (core.x - midX) * 0.22f
            val controlY = midY + (core.y - midY) * 0.22f
            scratchPath.reset()
            scratchPath.moveTo(p1.x, p1.y)
            scratchPath.quadraticBezierTo(controlX, controlY, p2.x, p2.y)
            drawPath(
                path = scratchPath,
                color = accent.copy(alpha = edgeAlpha * 0.28f),
                style = Stroke(width = strokePx * 3.4f, cap = StrokeCap.Round)
            )
            drawPath(
                path = scratchPath,
                color = accent.copy(alpha = edgeAlpha),
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        val labelPadH = 4.dp.toPx()
        val labelPadV = 1.5.dp.toPx()
        val labelCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        val labelGap = 4.dp.toPx()

        graphData.nodes.forEach { node ->
            val pos = projected[node.memory.id] ?: return@forEach
            val isSelected = node.memory.id == selectedNodeId
            val isDimmed = selectedNodeId != null && node.memory.id !in selectedNeighbors
            val alpha = if (isDimmed) 0.28f else 1f
            val accent = if (node.memory.pinned) GalaxyGold else galaxyArmColor(node.armIndex)
            val baseRadius = (
                3.3f + node.degree.coerceAtMost(6) * 0.65f + if (node.memory.pinned) 1.5f else 0f
                ).dp.toPx()
            val radius = baseRadius * zoomScale.coerceIn(0.8f, 1.55f)
            drawMemoryStar(
                center = pos,
                radius = radius,
                accent = accent,
                alpha = alpha,
                spiked = node.memory.pinned || isSelected
            )

            val layout = labelLayouts[node.memory.id]
            if (!isDimmed && layout != null) {
                val labelX = pos.x - layout.size.width / 2f
                val labelY = pos.y + radius + labelGap
                if (labelX < w && labelX + layout.size.width > 0f && labelY < h && labelY + layout.size.height > 0f) {
                    drawRoundRect(
                        color = GalaxyVoid.copy(alpha = 0.68f * alpha),
                        topLeft = Offset(labelX - labelPadH, labelY - labelPadV),
                        size = Size(
                            layout.size.width + labelPadH * 2f,
                            layout.size.height + labelPadV * 2f
                        ),
                        cornerRadius = labelCorner
                    )
                    drawText(
                        textLayoutResult = layout,
                        color = (if (isSelected) accent else GalaxyStarWhite).copy(alpha = alpha),
                        topLeft = Offset(labelX, labelY)
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawGalaxyDisk(core: Offset, minDim: Float, zoom: Float) {
    val disk = minDim * MemoryGraphEngine.GALAXY_DISK_FRACTION * zoom
    val coreRadius = (disk * 0.2f).coerceAtLeast(1f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                GalaxyGold.copy(alpha = 0.5f),
                GalaxyPlum.copy(alpha = 0.16f),
                Color.Transparent
            ),
            center = core,
            radius = coreRadius
        ),
        radius = coreRadius,
        center = core
    )
    drawCircle(
        color = GalaxyTeal.copy(alpha = 0.16f),
        radius = disk * 0.4f,
        center = core,
        style = Stroke(width = 1.dp.toPx())
    )
    drawCircle(
        color = GalaxyPlum.copy(alpha = 0.12f),
        radius = disk * 0.27f,
        center = core,
        style = Stroke(
            width = 1.dp.toPx(),
            pathEffect = GalaxyOrbitDashEffect
        )
    )
}

private fun DrawScope.drawSpiralArms(
    arms: List<GalaxyArmGuide>,
    project: (Float, Float) -> Offset,
    zoom: Float,
    scratchPath: Path
) {
    val glowWidth = (6.5f * zoom.coerceIn(0.75f, 1.8f)).dp.toPx()
    val coreWidth = 1.3.dp.toPx()
    arms.forEach { arm ->
        if (arm.points.size < 2) return@forEach
        scratchPath.reset()
        arm.points.forEachIndexed { index, point ->
            val projected = project(point.x, point.y)
            if (index == 0) scratchPath.moveTo(projected.x, projected.y)
            else scratchPath.lineTo(projected.x, projected.y)
        }
        val color = galaxyArmColor(arm.armIndex)
        drawPath(
            path = scratchPath,
            color = color.copy(alpha = 0.14f),
            style = Stroke(width = glowWidth, cap = StrokeCap.Round)
        )
        drawPath(
            path = scratchPath,
            color = color.copy(alpha = 0.34f),
            style = Stroke(width = coreWidth, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawMemoryStar(
    center: Offset,
    radius: Float,
    accent: Color,
    alpha: Float,
    spiked: Boolean
) {
    drawCircle(color = accent.copy(alpha = 0.09f * alpha), radius = radius * 3.8f, center = center)
    drawCircle(color = accent.copy(alpha = 0.22f * alpha), radius = radius * 2.4f, center = center)
    drawCircle(color = accent.copy(alpha = 0.42f * alpha), radius = radius * 1.55f, center = center)
    if (spiked) {
        val spike = radius * 3.6f
        val spikeColor = GalaxyStarWhite.copy(alpha = 0.82f * alpha)
        val stroke = 1.15.dp.toPx()
        drawLine(spikeColor, Offset(center.x - spike, center.y), Offset(center.x + spike, center.y), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(spikeColor, Offset(center.x, center.y - spike), Offset(center.x, center.y + spike), strokeWidth = stroke, cap = StrokeCap.Round)
    }
    drawCircle(color = accent.copy(alpha = 0.96f * alpha), radius = radius, center = center)
    drawCircle(color = GalaxyStarWhite.copy(alpha = 0.95f * alpha), radius = radius * 0.4f, center = center)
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
    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
    val updatedText = remember(node.memory.updatedAt) {
        dateFormatter.format(Date(node.memory.updatedAt))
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

            androidx.compose.animation.AnimatedVisibility(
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
