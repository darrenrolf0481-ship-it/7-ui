package com.seven.companion

import com.seven.companion.data.MemoryEntity
import com.seven.companion.ui.visualization.MemoryGraphEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    }
}
