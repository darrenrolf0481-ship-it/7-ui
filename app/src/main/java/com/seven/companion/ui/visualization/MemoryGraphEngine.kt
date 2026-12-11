package com.seven.companion.ui.visualization

import com.seven.companion.data.MemoryEntity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class MemoryGraphNode(
    val memory: MemoryEntity,
    val tags: List<String>,
    val normalizedX: Float, // [0.10f..0.90f]
    val normalizedY: Float, // [0.10f..0.90f]
    val degree: Int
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
    val pinnedCount: Int
)

/**
 * Pure, deterministic in-memory graph & tag-cluster builder for Memory Visualization.
 * Zero Android dependencies, zero disk I/O, zero logging of memory contents.
 */
object MemoryGraphEngine {

    private const val GOLDEN_ANGLE = 2.399963229728653 // pi * (3 - sqrt(5))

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
                pinnedCount = totalPinned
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

        // Initial deterministic radial layout (pinned nodes near center, others on golden-angle spiral)
        val n = visibleMemories.size
        val xs = DoubleArray(n)
        val ys = DoubleArray(n)

        if (n == 1) {
            xs[0] = 0.5
            ys[0] = 0.5
        } else {
            visibleMemories.forEachIndexed { idx, mem ->
                val angle = idx * GOLDEN_ANGLE - PI / 2.0
                val baseRadius = if (mem.pinned) {
                    0.13 + (idx.toDouble() / max(1, n)) * 0.14
                } else {
                    0.22 + (idx.toDouble() / max(1, n)) * 0.20
                }
                xs[idx] = 0.5 + cos(angle) * baseRadius
                ys[idx] = 0.5 + sin(angle) * baseRadius
            }

            // Lightweight deterministic force-directed relaxation so linked nodes cluster & nodes never overlap
            val indexById = visibleMemories.withIndex().associate { it.value.id to it.index }
            val iterations = 36
            val repulsion = 0.0045
            val attraction = 0.055
            val centerGravity = 0.018

            repeat(iterations) {
                val dx = DoubleArray(n)
                val dy = DoubleArray(n)

                // Pairwise repulsion
                for (i in 0 until n) {
                    for (j in (i + 1) until n) {
                        var vx = xs[i] - xs[j]
                        var vy = ys[i] - ys[j]
                        var dist = hypot(vx, vy)
                        if (dist < 0.001) {
                            vx = 0.001 * ((i + 1).toDouble())
                            vy = -0.001 * ((j + 1).toDouble())
                            dist = hypot(vx, vy)
                        }
                        val force = repulsion / (dist * dist)
                        val fx = (vx / dist) * force
                        val fy = (vy / dist) * force
                        dx[i] += fx
                        dy[i] += fy
                        dx[j] -= fx
                        dy[j] -= fy
                    }
                }

                // Shared-tag spring attraction
                edges.forEach { edge ->
                    val i = indexById[edge.fromId] ?: return@forEach
                    val j = indexById[edge.toId] ?: return@forEach
                    val vx = xs[j] - xs[i]
                    val vy = ys[j] - ys[i]
                    val dist = hypot(vx, vy)
                    val idealDist = 0.18
                    if (dist > 0.001) {
                        val pull = (dist - idealDist) * attraction * min(3, edge.weight)
                        val fx = (vx / dist) * pull
                        val fy = (vy / dist) * pull
                        dx[i] += fx
                        dy[i] += fy
                        dx[j] -= fx
                        dy[j] -= fy
                    }
                }

                // Gentle center gravity (stronger for pinned memories)
                for (i in 0 until n) {
                    val g = if (visibleMemories[i].pinned) centerGravity * 1.9 else centerGravity
                    dx[i] += (0.5 - xs[i]) * g
                    dy[i] += (0.5 - ys[i]) * g
                }

                // Apply bounded step
                for (i in 0 until n) {
                    xs[i] = (xs[i] + dx[i].coerceIn(-0.04, 0.04)).coerceIn(0.10, 0.90)
                    ys[i] = (ys[i] + dy[i].coerceIn(-0.04, 0.04)).coerceIn(0.10, 0.90)
                }
            }
        }

        val nodes = visibleMemories.mapIndexed { idx, mem ->
            MemoryGraphNode(
                memory = mem,
                tags = parsedById[mem.id].orEmpty(),
                normalizedX = xs[idx].toFloat().coerceIn(0.10f, 0.90f),
                normalizedY = ys[idx].toFloat().coerceIn(0.10f, 0.90f),
                degree = degreeMap[mem.id] ?: 0
            )
        }

        return MemoryGraphData(
            nodes = nodes,
            edges = edges,
            tagStats = tagStats,
            totalMemoryCount = memories.size,
            pinnedCount = totalPinned
        )
    }
}
