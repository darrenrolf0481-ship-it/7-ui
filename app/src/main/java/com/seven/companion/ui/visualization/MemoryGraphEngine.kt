package com.seven.companion.ui.visualization

import com.seven.companion.data.MemoryEntity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

data class MemoryGraphNode(
    val memory: MemoryEntity,
    val tags: List<String>,
    val normalizedX: Float, // [0.10f..0.90f]
    val normalizedY: Float, // [0.10f..0.90f]
    val degree: Int,
    val armIndex: Int = 0
)

/** A point in the galaxy's normalized disk, centered at (0.5, 0.5). */
data class GalaxyPoint(val x: Float, val y: Float)

/** Ideal logarithmic spiral for one tag arm, before overlap nudging. */
data class GalaxyArmGuide(
    val armIndex: Int,
    val tag: String?,
    val points: List<GalaxyPoint>
)

data class MemoryGraphEdge(
    val fromId: String,
    val toId: String,
    val sharedTags: List<String>
) {
    val weight: Int get() = sharedTags.size
}

data class TagClusterStat(
    val tag: String,
    val count: Int,
    val ratio: Float
)

data class MemoryGraphData(
    val nodes: List<MemoryGraphNode>,
    val edges: List<MemoryGraphEdge>,
    val tagStats: List<TagClusterStat>,
    val totalMemoryCount: Int,
    val pinnedCount: Int,
    val arms: List<GalaxyArmGuide> = emptyList()
)

/**
 * Pure, deterministic in-memory graph & tag-cluster builder for Memory Visualization.
 * Zero Android dependencies, zero disk I/O, zero logging of memory contents.
 */
object MemoryGraphEngine {

    /** Share of the shorter canvas side used as the galaxy disk diameter. */
    const val GALAXY_DISK_FRACTION = 0.86f

    private const val SPIRAL_TURNS = 1.2
    private const val MAX_ARMS = 4
    private const val BOUND_MIN = 0.10
    private const val BOUND_MAX = 0.90

    fun parseTags(rawTags: String): List<String> {
        if (rawTags.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        rawTags.split(",").forEach { part ->
            val normalized = part.trim().lowercase()
            if (normalized.isNotEmpty()) {
                seen.add(normalized)
            }
        }
        return seen.toList()
    }

    fun buildGraph(
        memories: List<MemoryEntity>,
        selectedTag: String? = null,
        pinnedOnly: Boolean = false
    ): MemoryGraphData {
        // Compute global tag distribution across all memories (for filter chips & bar chart)
        val tagCounts = HashMap<String, Int>()
        val parsedById = HashMap<String, List<String>>(memories.size)
        var totalPinned = 0

        memories.forEach { mem ->
            if (mem.pinned) totalPinned++
            val tags = parseTags(mem.tags)
            parsedById[mem.id] = tags
            tags.forEach { tag ->
                tagCounts[tag] = (tagCounts[tag] ?: 0) + 1
            }
        }

        val maxTagCount = tagCounts.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val tagStats = tagCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { (tag, count) ->
                TagClusterStat(
                    tag = tag,
                    count = count,
                    ratio = count.toFloat() / maxTagCount.toFloat()
                )
            }

        val normalizedSelectedTag = selectedTag?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

        val visibleMemories = memories
            .filter { mem ->
                val pinOk = !pinnedOnly || mem.pinned
                val tagOk = normalizedSelectedTag == null ||
                    (parsedById[mem.id]?.contains(normalizedSelectedTag) == true)
                pinOk && tagOk
            }
            .sortedWith(compareByDescending<MemoryEntity> { it.pinned }.thenByDescending { it.updatedAt }.thenBy { it.id })

        if (visibleMemories.isEmpty()) {
            return MemoryGraphData(
                nodes = emptyList(),
                edges = emptyList(),
                tagStats = tagStats,
                totalMemoryCount = memories.size,
                pinnedCount = totalPinned,
                arms = emptyList()
            )
        }

        // Build shared-tag edges
        val edges = ArrayList<MemoryGraphEdge>()
        val degreeMap = HashMap<String, Int>(visibleMemories.size)
        val tagSets = visibleMemories.associate { it.id to (parsedById[it.id]?.toSet() ?: emptySet()) }

        for (i in visibleMemories.indices) {
            val a = visibleMemories[i]
            val tagsA = tagSets[a.id].orEmpty()
            if (tagsA.isEmpty()) continue
            for (j in (i + 1) until visibleMemories.size) {
                val b = visibleMemories[j]
                val tagsB = tagSets[b.id].orEmpty()
                if (tagsB.isEmpty()) continue
                val shared = tagsA.intersect(tagsB).sorted()
                if (shared.isNotEmpty()) {
                    edges.add(MemoryGraphEdge(fromId = a.id, toId = b.id, sharedTags = shared))
                    degreeMap[a.id] = (degreeMap[a.id] ?: 0) + 1
                    degreeMap[b.id] = (degreeMap[b.id] ?: 0) + 1
                }
            }
        }

        // Spiral-galaxy layout. Tag clusters become arms. A short separation pass
        // only nudges overlapping stars and springs them back onto the arm, so the
        // disk stays a spiral instead of collapsing into a blob.
        val n = visibleMemories.size
        val xs = DoubleArray(n)
        val ys = DoubleArray(n)
        val armOf = IntArray(n)
        val arms: List<GalaxyArmGuide>

        if (n == 1) {
            xs[0] = 0.5
            ys[0] = 0.5
            arms = emptyList()
        } else {
            val armTags = visibleMemories
                .mapNotNull { dominantTag(parsedById[it.id].orEmpty(), tagCounts) }
                .distinct()
                .sortedWith(compareByDescending<String> { tagCounts[it] ?: 0 }.thenBy { it })
            val armCount = when {
                armTags.isEmpty() -> 2
                armTags.size == 1 -> 2
                else -> min(MAX_ARMS, armTags.size)
            }

            visibleMemories.forEachIndexed { idx, mem ->
                armOf[idx] = armIndexFor(mem, idx, armTags, armCount, parsedById, tagCounts)
            }

            val members = Array(armCount) { ArrayList<Int>() }
            for (idx in 0 until n) {
                members[armOf[idx]].add(idx)
            }
            for (arm in 0 until armCount) {
                val placed = members[arm]
                placed.forEachIndexed { order, idx ->
                    val count = placed.size
                    val t = if (count <= 1) 0.45 else order.toDouble() / (count - 1).toDouble()
                    val (x, y) = spiralPoint(arm, armCount, t, visibleMemories[idx].pinned)
                    xs[idx] = x
                    ys[idx] = y
                }
            }

            separateOverlappingStars(xs, ys)

            arms = List(armCount) { arm ->
                val samples = 42
                GalaxyArmGuide(
                    armIndex = arm,
                    tag = armTags.getOrNull(arm),
                    points = List(samples) { step ->
                        val t = step.toDouble() / (samples - 1).toDouble()
                        val (x, y) = spiralPoint(arm, armCount, t, pinned = false)
                        GalaxyPoint(
                            x = x.toFloat().coerceIn(BOUND_MIN.toFloat(), BOUND_MAX.toFloat()),
                            y = y.toFloat().coerceIn(BOUND_MIN.toFloat(), BOUND_MAX.toFloat())
                        )
                    }
                )
            }
        }

        val nodes = visibleMemories.mapIndexed { idx, mem ->
            MemoryGraphNode(
                memory = mem,
                tags = parsedById[mem.id].orEmpty(),
                normalizedX = xs[idx].toFloat().coerceIn(BOUND_MIN.toFloat(), BOUND_MAX.toFloat()),
                normalizedY = ys[idx].toFloat().coerceIn(BOUND_MIN.toFloat(), BOUND_MAX.toFloat()),
                degree = degreeMap[mem.id] ?: 0,
                armIndex = armOf[idx]
            )
        }

        return MemoryGraphData(
            nodes = nodes,
            edges = edges,
            tagStats = tagStats,
            totalMemoryCount = memories.size,
            pinnedCount = totalPinned,
            arms = arms
        )
    }

    /**
     * Maps a normalized galaxy coordinate onto the canvas. The disk is circular
     * in the shorter side, so a wide viewport does not stretch the spiral into an oval.
     */
    fun projectGalaxyPoint(
        normalizedX: Float,
        normalizedY: Float,
        width: Float,
        height: Float,
        zoom: Float,
        panX: Float,
        panY: Float
    ): Pair<Float, Float> {
        val cx = width / 2f
        val cy = height / 2f
        val scale = min(width, height) * GALAXY_DISK_FRACTION * zoom
        return (cx + (normalizedX - 0.5f) * scale + panX) to
            (cy + (normalizedY - 0.5f) * scale + panY)
    }

    /**
     * Pinch-zoom around the gesture centroid. [centroidX]/[centroidY] is the current
     * pointer centroid and [panDeltaX]/[panDeltaY] is how far it moved this frame.
     * The star that was under the fingers stays under them.
     */
    fun panAfterGesture(
        panX: Float,
        panY: Float,
        zoom: Float,
        nextZoom: Float,
        centroidX: Float,
        centroidY: Float,
        panDeltaX: Float,
        panDeltaY: Float,
        centerX: Float,
        centerY: Float
    ): Pair<Float, Float> {
        val ratio = if (zoom <= 0f) 1f else nextZoom / zoom
        val prevFocalX = centroidX - panDeltaX
        val prevFocalY = centroidY - panDeltaY
        val newPanX = (prevFocalX - centerX) * (1f - ratio) + panX * ratio + panDeltaX
        val newPanY = (prevFocalY - centerY) * (1f - ratio) + panY * ratio + panDeltaY
        return newPanX to newPanY
    }

    private fun dominantTag(tags: List<String>, counts: Map<String, Int>): String? {
        if (tags.isEmpty()) return null
        return tags.maxWith(compareBy<String> { counts[it] ?: 0 }.thenByDescending { it })
    }

    private fun armIndexFor(
        mem: MemoryEntity,
        idx: Int,
        armTags: List<String>,
        armCount: Int,
        parsedById: Map<String, List<String>>,
        tagCounts: Map<String, Int>
    ): Int {
        if (armCount <= 1) return 0
        if (armTags.isEmpty() || armTags.size == 1) return idx % armCount
        val tag = dominantTag(parsedById[mem.id].orEmpty(), tagCounts) ?: return idx % armCount
        val slot = armTags.indexOf(tag)
        if (slot < 0) return idx % armCount
        return slot % armCount
    }

    private fun spiralPoint(armIndex: Int, armCount: Int, t: Double, pinned: Boolean): Pair<Double, Double> {
        val theta0 = -PI / 2.0 + (2.0 * PI * armIndex / armCount.toDouble())
        val theta = theta0 + t.coerceIn(0.0, 1.0) * SPIRAL_TURNS * 2.0 * PI
        val inner = if (pinned) 0.07 else 0.11
        val outer = if (pinned) 0.22 else 0.36
        val radius = inner + (outer - inner) * t.coerceIn(0.0, 1.0)
        return (0.5 + cos(theta) * radius) to (0.5 + sin(theta) * radius)
    }

    private fun separateOverlappingStars(xs: DoubleArray, ys: DoubleArray) {
        val n = xs.size
        val anchorX = xs.copyOf()
        val anchorY = ys.copyOf()
        val minDist = 0.052
        repeat(16) {
            val dx = DoubleArray(n)
            val dy = DoubleArray(n)
            for (i in 0 until n) {
                for (j in (i + 1) until n) {
                    var vx = xs[i] - xs[j]
                    var vy = ys[i] - ys[j]
                    var dist = hypot(vx, vy)
                    if (dist < 0.0001) {
                        vx = 0.001 * (i + 1)
                        vy = 0.001 * (j + 1)
                        dist = hypot(vx, vy)
                    }
                    if (dist < minDist) {
                        val push = (minDist - dist) * 0.45
                        val ux = vx / dist
                        val uy = vy / dist
                        dx[i] += ux * push
                        dy[i] += uy * push
                        dx[j] -= ux * push
                        dy[j] -= uy * push
                    }
                }
                dx[i] += (anchorX[i] - xs[i]) * 0.4
                dy[i] += (anchorY[i] - ys[i]) * 0.4
            }
            for (i in 0 until n) {
                xs[i] = (xs[i] + dx[i].coerceIn(-0.03, 0.03)).coerceIn(BOUND_MIN, BOUND_MAX)
                ys[i] = (ys[i] + dy[i].coerceIn(-0.03, 0.03)).coerceIn(BOUND_MIN, BOUND_MAX)
            }
        }
    }
}
