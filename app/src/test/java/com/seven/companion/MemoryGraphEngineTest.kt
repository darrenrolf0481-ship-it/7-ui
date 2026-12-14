package com.seven.companion

import com.seven.companion.data.MemoryEntity
import com.seven.companion.ui.visualization.GalaxyDepthOrder
import com.seven.companion.ui.visualization.GalaxyProjection
import com.seven.companion.ui.visualization.MemoryGraphEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class MemoryGraphEngineTest {

    private fun memory(
        id: String,
        title: String,
        tags: String,
        pinned: Boolean = false,
        updatedAt: Long = 1000L
    ) = MemoryEntity(
        id = id,
        title = title,
        body = "Body for $title",
        tags = tags,
        pinned = pinned,
        createdAt = updatedAt,
        updatedAt = updatedAt
    )

    @Test
    fun parsesAndNormalizesTagsWithoutDuplicates() {
        assertEquals(
            listOf("work", "android", "ux"),
            MemoryGraphEngine.parseTags(" Work , android, WORK,  , UX ")
        )
        assertTrue(MemoryGraphEngine.parseTags("   ").isEmpty())
    }

    @Test
    fun connectsMemoriesSharingTagsWithAccurateWeightsAndBounds() {
        val list = listOf(
            memory("m1", "Alpha", "design, compose", pinned = true, updatedAt = 3000L),
            memory("m2", "Beta", "compose, design, camera", updatedAt = 2000L),
            memory("m3", "Gamma", "camera", updatedAt = 1000L),
            memory("m4", "Delta", "isolated", updatedAt = 500L)
        )

        val graph = MemoryGraphEngine.buildGraph(list)

        assertEquals(4, graph.nodes.size)
        assertEquals(4, graph.totalMemoryCount)
        assertEquals(1, graph.pinnedCount)
        assertEquals(2, graph.edges.size)

        val alphaBetaEdge = graph.edges.first {
            setOf(it.fromId, it.toId) == setOf("m1", "m2")
        }
        assertEquals(2, alphaBetaEdge.weight)
        assertEquals(listOf("compose", "design"), alphaBetaEdge.sharedTags)

        graph.nodes.forEach { node ->
            assertTrue(node.normalizedX in 0.10f..0.90f)
            assertTrue(node.normalizedY in 0.10f..0.90f)
            assertTrue(node.normalizedX.isFinite())
            assertTrue(node.normalizedY.isFinite())
        }
    }

    @Test
    fun filtersByTagAndPinnedWhilePreservingGlobalTagStats() {
        val list = listOf(
            memory("m1", "Alpha", "core, kotlin", pinned = true),
            memory("m2", "Beta", "core, ui", pinned = false),
            memory("m3", "Gamma", "notes", pinned = true)
        )

        val pinnedGraph = MemoryGraphEngine.buildGraph(list, pinnedOnly = true)
        assertEquals(2, pinnedGraph.nodes.size)
        assertEquals(0, pinnedGraph.edges.size)
        assertEquals(3, pinnedGraph.totalMemoryCount)
        assertEquals(4, pinnedGraph.tagStats.size)

        val coreGraph = MemoryGraphEngine.buildGraph(list, selectedTag = "CORE")
        assertEquals(2, coreGraph.nodes.size)
        assertEquals(1, coreGraph.edges.size)
        assertEquals("core", coreGraph.tagStats.first().tag)
        assertEquals(2, coreGraph.tagStats.first().count)
    }

    @Test
    fun handlesEmptyAndSingleMemoryVaultCleanly() {
        val empty = MemoryGraphEngine.buildGraph(emptyList())
        assertTrue(empty.nodes.isEmpty())
        assertTrue(empty.edges.isEmpty())
        assertTrue(empty.tagStats.isEmpty())

        val single = MemoryGraphEngine.buildGraph(listOf(memory("only", "Solo", "solo")))
        assertEquals(1, single.nodes.size)
        assertEquals(0.5f, single.nodes.first().normalizedX, 0.001f)
        assertEquals(0.5f, single.nodes.first().normalizedY, 0.001f)
        assertTrue(single.arms.isEmpty())
    }

    @Test
    fun groupsDominantTagsOntoSeparateSpiralArms() {
        val list = listOf(
            memory("a1", "A1", "alpha", updatedAt = 5),
            memory("a2", "A2", "alpha, extra", updatedAt = 4),
            memory("b1", "B1", "beta", updatedAt = 3),
            memory("b2", "B2", "beta", pinned = true, updatedAt = 2)
        )

        val graph = MemoryGraphEngine.buildGraph(list)
        assertEquals(2, graph.arms.size)
        val armOf = graph.nodes.associate { it.memory.id to it.armIndex }
        assertEquals(armOf.getValue("a1"), armOf.getValue("a2"))
        assertEquals(armOf.getValue("b1"), armOf.getValue("b2"))
        assertNotEquals(armOf.getValue("a1"), armOf.getValue("b1"))

        val core = graph.nodes.first { it.memory.id == "b2" }
        val outer = graph.nodes.first { it.memory.id == "b1" }
        val coreDist = hypot(core.normalizedX - 0.5f, core.normalizedY - 0.5f)
        val outerDist = hypot(outer.normalizedX - 0.5f, outer.normalizedY - 0.5f)
        assertTrue(coreDist < outerDist)

        graph.nodes.forEach { node ->
            assertTrue(node.normalizedX in 0.10f..0.90f)
            assertTrue(node.normalizedY in 0.10f..0.90f)
        }
        graph.arms.forEach { arm ->
            assertTrue(arm.points.size >= 8)
            arm.points.forEach { point ->
                assertTrue(point.x in 0.10f..0.90f)
                assertTrue(point.y in 0.10f..0.90f)
            }
        }
    }

    @Test
    fun keepsACrowdOfStarsInsideTheDisk() {
        val list = (0 until 18).map { index ->
            memory(
                id = "m$index",
                title = "Star $index",
                tags = "arm${index % 3}",
                pinned = index % 5 == 0,
                updatedAt = index.toLong()
            )
        }
        val graph = MemoryGraphEngine.buildGraph(list)
        assertEquals(18, graph.nodes.size)
        assertEquals(3, graph.arms.size)
        graph.nodes.forEach { node ->
            assertTrue(node.normalizedX.isFinite() && node.normalizedY.isFinite())
            assertTrue(node.normalizedX in 0.10f..0.90f)
            assertTrue(node.normalizedY in 0.10f..0.90f)
        }
    }

    @Test
    fun projectsACircularDiskAndAnchorsPinchZoom() {
        val (centerX, centerY) = MemoryGraphEngine.projectGalaxyPoint(
            normalizedX = 0.5f,
            normalizedY = 0.5f,
            width = 200f,
            height = 100f,
            zoom = 2f,
            panX = 0f,
            panY = 0f
        )
        assertEquals(100f, centerX, 0.01f)
        assertEquals(50f, centerY, 0.01f)

        val (right, mid) = MemoryGraphEngine.projectGalaxyPoint(
            normalizedX = 1f,
            normalizedY = 0.5f,
            width = 200f,
            height = 100f,
            zoom = 1f,
            panX = 0f,
            panY = 0f
        )
        val disk = 100f * MemoryGraphEngine.GALAXY_DISK_FRACTION
        assertEquals(100f + disk / 2f, right, 0.01f)
        assertEquals(50f, mid, 0.01f)

        val (panX, panY) = MemoryGraphEngine.panAfterGesture(
            panX = 0f,
            panY = 0f,
            zoom = 1f,
            nextZoom = 2f,
            centroidX = 160f,
            centroidY = 50f,
            panDeltaX = 10f,
            panDeltaY = 0f,
            centerX = 100f,
            centerY = 50f
        )
        assertEquals(-40f, panX, 0.01f)
        assertEquals(0f, panY, 0.01f)
        val worldOffset = 50f
        assertEquals(160f, 100f + worldOffset * 2f + panX, 0.01f)

        val (purePanX, purePanY) = MemoryGraphEngine.panAfterGesture(
            panX = 12f,
            panY = -4f,
            zoom = 1.5f,
            nextZoom = 1.5f,
            centroidX = 40f,
            centroidY = 20f,
            panDeltaX = 3f,
            panDeltaY = -2f,
            centerX = 50f,
            centerY = 40f
        )
        assertEquals(15f, purePanX, 0.01f)
        assertEquals(-6f, purePanY, 0.01f)
    }

    @Test
    fun builds3DGalaxyForFiveHundredMemoriesRapidlyWithBoundedEdgesAndDepth() {
        val topics = listOf("cosmos", "journal", "dreams", "code", "music", "family")
        val memories = (0 until 500).map { i ->
            val primary = topics[i % topics.size]
            val secondary = topics[(i / 7) % topics.size]
            memory(
                id = "mem_$i",
                title = "Memory Star #$i",
                tags = "$primary, $secondary, shared_all",
                pinned = i % 15 == 0,
                updatedAt = 1_000_000L + i
            )
        }

        val startNanos = System.nanoTime()
        val graph = MemoryGraphEngine.buildGraph(memories)
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertEquals(500, graph.nodes.size)
        assertEquals(4, graph.arms.size)
        assertEquals(4, graph.armCount)
        assertEquals(graph.pinnedCount, graph.visiblePinnedCount)
        // Must avoid O(N^2) K_N = 124,750 clique explosion
        assertTrue("Expected bounded edges, got ${graph.edges.size}", graph.edges.size in 50..480)
        assertTrue("Expected fast 500-memory layout (<1500ms), took ${elapsedMs}ms", elapsedMs < 1500L)

        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        graph.nodes.forEach { node ->
            assertTrue(node.normalizedX.isFinite() && node.normalizedX in 0.10f..0.90f)
            assertTrue(node.normalizedY.isFinite() && node.normalizedY in 0.10f..0.90f)
            assertTrue(node.normalizedZ.isFinite() && node.normalizedZ in -0.14f..0.14f)
            assertTrue(node.radialFraction in 0f..1f)
            if (node.normalizedZ < minZ) minZ = node.normalizedZ
            if (node.normalizedZ > maxZ) maxZ = node.normalizedZ
        }
        // Genuine 3D vertical thickness across bulge and spiral disk
        assertTrue("Expected positive and negative 3D Z dispersion, got [$minZ, $maxZ]", minZ < -0.03f && maxZ > 0.03f)

        // Filtering by tag updates visiblePinnedCount accurately without exceeding visible stars
        val filtered = MemoryGraphEngine.buildGraph(memories, selectedTag = "cosmos")
        assertTrue(filtered.nodes.size < 500)
        assertTrue(filtered.visiblePinnedCount <= filtered.nodes.size)
        assertTrue(filtered.visiblePinnedCount < filtered.pinnedCount)

        // Deterministic layout across repeated invocations
        val repeatGraph = MemoryGraphEngine.buildGraph(memories)
        assertEquals(graph.nodes.map { it.normalizedX }, repeatGraph.nodes.map { it.normalizedX })
        assertEquals(graph.nodes.map { it.normalizedZ }, repeatGraph.nodes.map { it.normalizedZ })
    }

    @Test
    fun drawsEachStarOnceAfterRemovingAndRestoringFilters() {
        val order = GalaxyDepthOrder()
        val depths = floatArrayOf(3f, 2f, 1f, 0f)
        assertEquals(listOf(3, 2, 1, 0), order.sort(depths, 4).take(4))
        assertEquals(listOf(1, 0), order.sort(depths, 2).take(2))
        assertEquals(listOf(3, 2, 1, 0), order.sort(depths, 4).take(4))
        depths[0] = -1f
        assertEquals(listOf(0, 3, 2, 1), order.sort(depths, 4).take(4))
    }

    @Test
    fun projects3DPerspectiveDepthTiltAndSlowSwirlCleanly() {
        val proj = GalaxyProjection(
            width = 1000f,
            height = 1000f,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            rotationDegrees = 0f,
            tiltDegrees = 60f,
            positionAngle = 0f
        )

        val nearOut = FloatArray(4)
        val farOut = FloatArray(4)
        val topBulgeOut = FloatArray(4)
        val bottomBulgeOut = FloatArray(4)

        // Near edge of tilted disk (y = 0.85) should be closer to camera than far edge (y = 0.15)
        proj.projectInto(0.5f, 0.85f, 0f, nearOut)
        proj.projectInto(0.5f, 0.15f, 0f, farOut)
        assertTrue("Near side depth (${nearOut[2]}) should exceed far side (${farOut[2]})", nearOut[2] > farOut[2])
        assertTrue("Near side perspective scale (${nearOut[3]}) should exceed far side (${farOut[3]})", nearOut[3] > farOut[3])
        assertTrue(GalaxyProjection.depthBrightness(nearOut[2]) > GalaxyProjection.depthBrightness(farOut[2]))

        // Positive Z altitude above core projects higher on screen (smaller Y) than negative Z below core
        proj.projectInto(0.5f, 0.5f, 0.10f, topBulgeOut)
        proj.projectInto(0.5f, 0.5f, -0.10f, bottomBulgeOut)
        assertTrue("Positive Z should project higher on screen", topBulgeOut[1] < bottomBulgeOut[1])

        // Perspective disk quad corners are finite and form a non-degenerate trapezoid
        val quad = FloatArray(8)
        proj.projectDiskQuad(quad)
        quad.forEach { assertTrue(it.isFinite()) }
        val farEdgeWidth = abs(quad[2] - quad[0])
        val nearEdgeWidth = abs(quad[4] - quad[6])
        assertTrue("Near edge ($nearEdgeWidth) should be wider than far edge ($farEdgeWidth)", nearEdgeWidth > farEdgeWidth)

        // Continuous slow galactic swirl advances smoothly and wraps within [0..360)
        val a0 = GalaxyProjection.swirlAngleDegrees(0f, 0f)
        val a1 = GalaxyProjection.swirlAngleDegrees(10f, 0f)
        val aWrap = GalaxyProjection.swirlAngleDegrees(200f, -45f)
        assertTrue(a1 > a0 && a1 < 90f) // slow swirl (< 9 deg/sec)
        assertTrue(aWrap in 0f..360f)

        // Ambient 3D particle field exhibits faster inner Keplerian swirl than outer rim
        val ambient = MemoryGraphEngine.buildAmbientField(armCount = 3, particleCount = 200)
        assertEquals(200, ambient.count)
        val innerAvgSpeed = (0 until ambient.count).filter { ambient.radius[it] < 0.12f }
            .map { ambient.differentialDegPerSec[it] }.average()
        val outerAvgSpeed = (0 until ambient.count).filter { ambient.radius[it] > 0.30f }
            .map { ambient.differentialDegPerSec[it] }.average()
        assertTrue("Inner dust ($innerAvgSpeed) should swirl faster than outer rim ($outerAvgSpeed)", innerAvgSpeed > outerAvgSpeed)
    }
}
