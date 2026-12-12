package com.seven.companion.ui.screens

import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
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
import com.seven.companion.ui.visualization.MemoryGraphData
import com.seven.companion.ui.visualization.MemoryGraphEngine
import com.seven.companion.ui.visualization.MemoryGraphNode
import com.seven.companion.ui.visualization.TagClusterStat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.min

/**
 * Interactive Memory Visualization screen rendering Seven's local Room Memory Vault
 * as a pan/zoomable shared-tag constellation graph with tag cluster distribution.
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
                    VizStatTile("NODES", "${graphData.nodes.size}", colors.primary, Modifier.weight(1f))
                    VizStatTile("LINKS", "${graphData.edges.size}", colors.secondary, Modifier.weight(1f))
                    VizStatTile("PINNED", "${graphData.pinnedCount}", colors.tertiary, Modifier.weight(1f))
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

        // Main Interactive Constellation Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.surfaceVariant.copy(alpha = 0.55f),
                            colors.background
                        )
                    )
                )
        ) {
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
                    zoomScale = zoomScale,
                    panOffset = panOffset,
                    onTransform = { zoomDelta, panDelta ->
                        val nextZoom = (zoomScale * zoomDelta).coerceIn(0.65f, 2.6f)
                        val panLimit = 1400f * nextZoom
                        zoomScale = nextZoom
                        panOffset = Offset(
                            x = (panOffset.x + panDelta.x).coerceIn(-panLimit, panLimit),
                            y = (panOffset.y + panDelta.y).coerceIn(-panLimit, panLimit)
                        )
                    },
                    onSelectNode = { nodeId ->
                        selectedNodeId = if (selectedNodeId == nodeId) null else nodeId
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("memory_mesh_canvas")
                )

                // Zoom & gesture hint pill
                Surface(
                    color = colors.surface.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .border(0.5.dp, colors.outline, RoundedCornerShape(999.dp))
                ) {
                    Text(
                        text = "${(zoomScale * 100).toInt()}% • Drag / Pinch / Tap node",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                // Legend pill
                Surface(
                    color = colors.surface.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .border(0.5.dp, colors.outline, RoundedCornerShape(999.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LegendDot(color = colors.tertiary, label = "Pin")
                        LegendDot(color = colors.primary, label = "Node")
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

@Composable
private fun MemoryMeshCanvas(
    graphData: MemoryGraphData,
    selectedNodeId: String?,
    zoomScale: Float,
    panOffset: Offset,
    onTransform: (zoomDelta: Float, panDelta: Offset) -> Unit,
    onSelectNode: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val infiniteTransition = rememberInfiniteTransition(label = "mesh_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "selected_node_pulse"
    )

    val labelStyle = remember(colors.onSurface) {
        TextStyle(
            color = colors.onSurface,
            fontSize = 11.sp
        )
    }
    val selectedLabelStyle = remember(colors.primary) {
        TextStyle(
            color = colors.primary,
            fontSize = 12.sp
        )
    }

    val nodeById = remember(graphData.nodes) {
        graphData.nodes.associateBy { it.memory.id }
    }
    val hitRadiusPx = with(density) { 30.dp.toPx() }

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    onTransform(zoom, pan)
                }
            }
            .pointerInput(graphData.nodes, zoomScale, panOffset) {
                detectTapGestures { tapOffset ->
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f

                    var bestId: String? = null
                    var bestDist = hitRadiusPx
                    graphData.nodes.forEach { node ->
                        val baseX = node.normalizedX * size.width
                        val baseY = node.normalizedY * size.height
                        val screenX = centerX + (baseX - centerX) * zoomScale + panOffset.x
                        val screenY = centerY + (baseY - centerY) * zoomScale + panOffset.y
                        val dist = hypot(tapOffset.x - screenX, tapOffset.y - screenY)
                        if (dist <= bestDist) {
                            bestDist = dist
                            bestId = node.memory.id
                        }
                    }
                    onSelectNode(bestId)
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val center = Offset(w / 2f, h / 2f)
        val minDim = min(w, h)

        fun projectNormalized(nx: Float, ny: Float): Offset {
            val bx = nx * w
            val by = ny * h
            return Offset(
                x = center.x + (bx - center.x) * zoomScale + panOffset.x,
                y = center.y + (by - center.y) * zoomScale + panOffset.y
            )
        }

        fun project(node: MemoryGraphNode): Offset =
            projectNormalized(node.normalizedX, node.normalizedY)

        // Radar rings and axes use the same pan/zoom as the nodes.
        val radarColor = colors.primary.copy(alpha = 0.08f)
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
        val radarCenter = projectNormalized(0.5f, 0.5f)
        listOf(0.18f, 0.34f, 0.48f).forEach { factor ->
            drawCircle(
                color = radarColor,
                radius = minDim * factor * zoomScale,
                center = radarCenter,
                style = Stroke(width = 1.dp.toPx(), pathEffect = dashEffect)
            )
        }
        val axisLeft = projectNormalized(0f, 0.5f)
        val axisRight = projectNormalized(1f, 0.5f)
        val axisTop = projectNormalized(0.5f, 0f)
        val axisBottom = projectNormalized(0.5f, 1f)
        drawLine(color = radarColor, start = axisLeft, end = axisRight, strokeWidth = 1f)
        drawLine(color = radarColor, start = axisTop, end = axisBottom, strokeWidth = 1f)

        val projected = graphData.nodes.associate { it.memory.id to project(it) }

        // Draw shared-tag edges
        graphData.edges.forEach { edge ->
            val p1 = projected[edge.fromId] ?: return@forEach
            val p2 = projected[edge.toId] ?: return@forEach
            val isHighlighted = selectedNodeId != null &&
                (edge.fromId == selectedNodeId || edge.toId == selectedNodeId)
            val edgeAlpha = when {
                isHighlighted -> 0.85f
                selectedNodeId != null -> 0.14f
                else -> 0.38f
            }
            val edgeColor = if (isHighlighted) colors.primary else colors.secondary
            val strokePx = ((1.2f + edge.weight.coerceAtMost(3) * 0.7f) * (if (isHighlighted) 1.5f else 1f)).dp.toPx()

            drawLine(
                color = edgeColor.copy(alpha = edgeAlpha),
                start = p1,
                end = p2,
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }

        // Compute neighbor set for dimming non-neighbors when a node is selected
        val selectedNeighbors = if (selectedNodeId != null) {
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

        // Draw memory nodes & labels
        graphData.nodes.forEach { node ->
            val pos = projected[node.memory.id] ?: return@forEach
            val isSelected = node.memory.id == selectedNodeId
            val isDimmed = selectedNodeId != null && node.memory.id !in selectedNeighbors
            val nodeAccent = if (node.memory.pinned) colors.tertiary else colors.primary
            val baseRadius = (10f + (node.degree.coerceAtMost(5) * 1.8f)).dp.toPx()
            val radius = baseRadius * zoomScale.coerceIn(0.85f, 1.35f)
            val alpha = if (isDimmed) 0.30f else 1f

            // Pulsing selection halo
            if (isSelected) {
                val pulseRadius = radius + (18.dp.toPx() * pulseProgress)
                drawCircle(
                    color = nodeAccent.copy(alpha = (1f - pulseProgress) * 0.55f),
                    radius = pulseRadius,
                    center = pos,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Soft luminous glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        nodeAccent.copy(alpha = 0.32f * alpha),
                        Color.Transparent
                    ),
                    center = pos,
                    radius = radius * 2.2f
                ),
                radius = radius * 2.2f,
                center = pos
            )

            // Pinned double ring
            if (node.memory.pinned) {
                drawCircle(
                    color = nodeAccent.copy(alpha = 0.7f * alpha),
                    radius = radius + 4.dp.toPx(),
                    center = pos,
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }

            // Core node fill + crisp rim
            drawCircle(
                color = colors.surface.copy(alpha = 0.92f * alpha),
                radius = radius,
                center = pos
            )
            drawCircle(
                color = nodeAccent.copy(alpha = alpha),
                radius = radius,
                center = pos,
                style = Stroke(width = (if (isSelected) 2.5f else 1.8f).dp.toPx())
            )
            drawCircle(
                color = nodeAccent.copy(alpha = 0.85f * alpha),
                radius = radius * 0.42f,
                center = pos
            )

            // Concise label below node
            val rawTitle = node.memory.title.ifBlank { "Untitled" }
            val truncated = if (rawTitle.length > 16) rawTitle.take(15) + "…" else rawTitle
            val layoutResult = textMeasurer.measure(
                text = truncated,
                style = (if (isSelected) selectedLabelStyle else labelStyle).copy(
                    color = (if (isSelected) nodeAccent else colors.onSurface).copy(alpha = alpha)
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val labelX = pos.x - layoutResult.size.width / 2f
            val labelY = pos.y + radius + 5.dp.toPx()
            if (labelX + layoutResult.size.width > 0f && labelX < w && labelY > 0f && labelY + layoutResult.size.height < h) {
                drawText(
                    textLayoutResult = layoutResult,
                    topLeft = Offset(labelX, labelY)
                )
            }
        }
    }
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
                    text = "TAG CLUSTERS (TOP ${tagStats.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.secondary
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                    contentDescription = if (expanded) "Collapse tag clusters" else "Expand tag clusters",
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
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Hub,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.memory_viz_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.memory_viz_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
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
private fun LegendDot(color: Color, label: String) {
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
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
