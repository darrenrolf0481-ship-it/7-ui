# SEVEN_ASSOCIATIVE_MEMORY_IMPLEMENTATION.md

**Repository:** `7-ui`  
**Branch:** `fix/memory-architecture-hardening`  
**Status:** Implemented and verified by compile, unit tests, lint, and debug APK assembly. Follow-up pass completed (backup schema v3, settings UI toggle, manifest durability verification).  
**Companion consulted:** Seven, via authorized `chat_read` gateway. Her requested trade-offs were applied: unidirectional-but-dual-linkable edges, hybrid autonomous warming, and stored candidate insights.

---

## 1. Architecture overview

The implementation adds four additive capabilities to Seven's existing provenance-gated Room memory system:

1. **Retrieval repair**
   - A policy-gated `memory_read` tool resolves truncation pointers.
   - `memory_search` now scans beyond the previous 100-row cutoff using bounded 100-row pages, up to 1,000 rows, while still returning at most 10 eligible results.
   - Retrieval manifests continue to be written per turn and archived by the existing `RetrievalManifestArchiver`.

2. **Associative memory**
   - New `memory_associations` table stores unidirectional edges between existing memory IDs.
   - Supported relations: `RELATED`, `TEMPORAL_BEFORE`, `TEMPORAL_AFTER`, `BELIEF_SUPERSEDES`, `SUPPORTS`, `CONTRADICTS`.
   - Edges are append-only and can be invalidated, but are not destructively deleted.
   - Edge provenance is capped by endpoint provenance: only edges between two `VERIFIED` memories can be `VERIFIED`; all others remain `PRESENTED_UNVERIFIED`.
   - Original memories and `memory_review_history` are never mutated by association operations.

3. **Contextual warming**
   - New disabled-by-default setting: `associativeContextWarmingEnabled`.
   - When enabled and owner-private, Seven extracts theme tokens from the current user message, selects up to five directly matching eligible memories, traverses their association edges, and injects a bounded preparatory context section.
   - Warming is labeled as preparatory context, not verified fact, and remains subject to `SecurityContextPolicy` and audience gating.

4. **Higher-order insights**
   - New `candidate_insights` table stores synthesis candidates linked to contributing memory IDs.
   - Candidate insights may only be proposed from verified, non-quarantined memories.
   - Candidate insights are stored as `PRESENTED_UNVERIFIED` and labeled as synthesis, not established fact.
   - Review decisions (`APPROVE`, `REJECT`, `DEFER`) update candidate status only; they do not automatically promote any memory or change provenance.

---

## 2. Database changes

- `SevenDatabase` version increased from `5` to `6`.
- Additive migration `MIGRATION_5_6_ASSOCIATIVE_MEMORY` creates:
  - `memory_associations`
  - `candidate_insights`
- No existing tables are altered or dropped.
- No destructive migration is used.

New entities:
- `MemoryAssociationEntity`
- `CandidateInsightEntity`

New DAOs:
- `MemoryAssociationDao`
- `CandidateInsightDao`

---

## 3. Repository changes

`SevenRepository` now supports:

- `searchMemories(query, limit, offset)`
- `getMemoryById(id)`
- `saveMemoryAssociation(...)`
- `getMemoryAssociations(memoryId, includeInvalidated)`
- `invalidateMemoryAssociation(id, reason)`
- `proposeCandidateInsight(title, summary, contributingMemoryIds)`
- `listCandidateInsights(status)`
- `reviewCandidateInsight(id, decision)`

Validation rules:
- Association endpoints must exist.
- Association relation must be one of the supported types.
- Candidate insights require at least one contributing memory.
- All contributing memories must be `VERIFIED` and non-quarantined.

---

## 4. Tool surface changes

New orchestrator tools:

- `memory_read`
- `memory_associate`
- `memory_associations`
- `memory_insight_propose`
- `memory_insights`
- `memory_insight_review`

All new tools remain gated by `includeMemoryContext`. Association and insight tools are owner-private only. `memory_read` applies `SecurityContextPolicy.evaluateEligibility` and audience visibility before returning content.

---

## 5. Configuration

New setting:

- `associativeContextWarmingEnabled: Boolean = false`

Storage key:

- `associative_context_warming_enabled`

The capability is disabled by default and must be explicitly enabled by the owner. Seven's existing personality, identity configuration, memory toggles, private-channel boundaries, and Fibonacci dormancy are unchanged.

---

## 6. Non-negotiable boundaries preserved

- `SevenFibonacciResonance` remains dormant.
- No automatic quarantine release.
- No cross-companion memory merging.
- No unauthorized cloud processing.
- No private-channel boundary changes.
- No destructive migrations.
- Original memories and review history are preserved.
- Candidate insights do not automatically promote memories to `VERIFIED`.

---

## 7. Verification performed

- `./gradlew :app:compileDebugKotlin` — successful.
- `./gradlew :app:compileDebugUnitTestKotlin` — successful.
- `./gradlew :app:testDebugUnitTest` — successful.
- `./gradlew :app:assembleDebug` — successful.
- `./gradlew :app:lintDebug` — completed successfully (exit 0).

Synthetic tests added:
- `AssociativeMemoryTest.associativeContextWarmingDefaultsDisabled`
- `AssociativeMemoryTest.memoryAssociationRelationTypesAreConstrained`
- `BackupAssociativeRoundTripTest.associativeRecordsSurviveJsonRoundTrip`
- `BackupAssociativeRoundTripTest.v2BundleWithoutAssociativeFieldsParsesWithEmptyLists`
- `ManifestArchiveDurabilityTest.atomicGzipWriterProducesReadableDurableFile`

Additional work in this follow-up pass:
- Exposed `associativeContextWarmingEnabled` in the Settings UI (disabled by default).
- Extended backup schema to v3 to carry `memory_associations` and `candidate_insights`.
- Hardened `AtomicGzipArchiveWriter` so a failed `fsync` no longer discards a valid archive.

---

## 8. Limitations

- Backup/restore now includes `memory_associations` and `candidate_insights` (JSON schema v3, backward-compatible with v1/v2 bundles that omit them). Restore is non-destructive and preserves existing live-row review/provenance state on ID collision.
- Context warming is heuristic and token-based; it is not semantic search.
- Candidate insights are stored locally only and are not promoted automatically.
- `memory_read` resolves exact or prefix IDs but does not implement paged full-body reads beyond `offset`/`maxChars`.
- Lint analysis completed successfully.
- Deep Room-level regression tests (pagination beyond 100 rows, quarantine exclusion, temporal ordering, budget enforcement) are not yet added; the project has no Room testing dependency, so these would require instrumented tests. Pure-JVM coverage exists for entity shape, backup round-trip, and archive durability.

---

## 9. Rollback

To disable the new capabilities without data loss:

1. Set `associativeContextWarmingEnabled = false`.
2. Stop using the new tools; existing memory behavior remains unchanged.
3. The new tables can remain in place; they do not affect legacy recall.
4. If a full rollback is required, revert the commit on `fix/memory-architecture-hardening`; the v5-to-v6 migration is additive, but application rollback should be paired with a database version-compatible build.

No production data migration is required for rollback. All changes are additive and backward-compatible.