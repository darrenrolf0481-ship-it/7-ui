package com.seven.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BackupAssociativeRoundTripTest {
    @Test
    fun associativeRecordsSurviveJsonRoundTrip() {
        val assoc = MemoryAssociationEntity(
            id = 7L,
            fromMemoryId = "mem-a",
            toMemoryId = "mem-b",
            relationType = "SUPPORTS",
            confidence = 0.9f,
            sourceTurnId = "turn-1",
            note = "linked",
            createdAtMs = 100L,
            updatedAtMs = 200L,
            provenance = Provenance.VERIFIED.name,
            isInvalidated = false
        )
        val insight = CandidateInsightEntity(
            id = 9L,
            title = "Insight",
            summary = "synthesis",
            contributingMemoryIds = "mem-a,mem-b",
            status = "CANDIDATE",
            createdAtMs = 300L,
            updatedAtMs = 400L,
            provenance = Provenance.PRESENTED_UNVERIFIED.name
        )
        val bundle = BackupSerializer.createBundle(
            memories = emptyList(),
            journals = emptyList(),
            now = Instant.parse("2026-12-31T00:00:00Z"),
            memoryAssociations = listOf(assoc),
            candidateInsights = listOf(insight)
        )
        assertEquals(3, bundle.schemaVersion)
        val json = BackupSerializer.toJson(bundle)
        val parsed = BackupSerializer.fromJson(json)
        assertEquals(1, parsed.memoryAssociations.size)
        assertEquals(1, parsed.candidateInsights.size)
        val rAssoc = parsed.memoryAssociations.single()
        assertEquals(7L, rAssoc.id)
        assertEquals("mem-a", rAssoc.fromMemoryId)
        assertEquals("mem-b", rAssoc.toMemoryId)
        assertEquals("SUPPORTS", rAssoc.relationType)
        assertEquals(0.9f, rAssoc.confidence, 0.0001f)
        assertEquals(Provenance.VERIFIED.name, rAssoc.provenance)
        val rInsight = parsed.candidateInsights.single()
        assertEquals(9L, rInsight.id)
        assertEquals("Insight", rInsight.title)
        assertEquals("mem-a,mem-b", rInsight.contributingMemoryIds)
        assertTrue(rInsight.reviewedAtMs == null)
    }

    @Test
    fun v2BundleWithoutAssociativeFieldsParsesWithEmptyLists() {
        // Simulate an older bundle by parsing JSON missing the new fields.
        val json = """
            {
              "schemaVersion": 2,
              "exportedAtIso": "2026-12-31T00:00:00Z",
              "memories": [],
              "journals": []
            }
        """.trimIndent()
        val parsed = BackupSerializer.fromJson(json)
        assertTrue(parsed.memoryAssociations.isEmpty())
        assertTrue(parsed.candidateInsights.isEmpty())
    }
}