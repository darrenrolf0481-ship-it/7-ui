package com.seven.companion

import com.seven.companion.data.MemoryEntity
import com.seven.companion.ui.visualization.MemoryGraphEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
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
}
