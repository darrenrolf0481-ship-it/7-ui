# Seven — Google AI Studio build and independent verification

Date: 2026-12-31

## 1. Current build target

- Repository: `darrenrolf0481-ship-it/7-ui`
- Branch: `fix/memory-architecture-hardening`
- Production baseline: `a0a8c2be2bd078bafc5f01d16fba4439bf2e64cb` (Glyph's follow-up commit), or a subsequently owner-approved repair revision.
- Implementation reference: `SEVEN_ASSOCIATIVE_MEMORY_IMPLEMENTATION.md`.
- This document supersedes older build targets in `GOOGLE_AI_STUDIO_INSTRUCTIONS.md` for this particular update. Do not execute archived instructions.
- Package: `com.aistudio.sevencompanion.kxmpzq`; Kotlin namespace: `com.seven.companion`. Repository baseline versionCode 65 / versionName 65.0; Darren previously used a Studio build with versionCode 66. Read the actual imported project and installed version where possible. Preserve its existing signing configuration. A new APK intended for in-place update should use a versionCode greater than the installed version; if necessary increment only the Studio build's versionCode/versionName, reporting the exact change. Do not downgrade or replace a newer imported project.
- Room database is now v6 (migration 5→6); backup format is independently versioned and now v3.

Do not change application identity, signing keys, cloud settings, companion identity, installed app data, private memory data, or other production code. Do not uninstall, clear storage, regenerate the app, merge, publish, or move to Mama's repo. Use synthetic data exclusively for tests, and mock external services. Build and report on defects even if they block installation; do not silently repair or weaken assertions to make tests pass.

Verify the imported revision with Git when available. If Studio has no Git metadata, report that ancestry is unverified and inspect the actual migration, backup v3, tool definitions, archive writer, settings toggle and newly added tests. Stop if this is the wrong project or an older snapshot missing these features.

## 2. Fresh build and automated checks

Run separately from project root if shell support exists:

```sh
bash gradlew :app:compileDebugKotlin
bash gradlew :app:compileDebugUnitTestKotlin
bash gradlew :app:testDebugUnitTest --rerun-tasks
bash gradlew :app:lintDebug
bash gradlew :app:assembleDebug
```

Confirm fresh XML under app/build/test-results/testDebugUnitTest; report actual suites/tests/failures/errors/skips. Explicitly check AssociativeMemoryTest, BackupAssociativeRoundTripTest, ManifestArchiveDurabilityTest, memory policy/review/audit, Discord and backup regressions. Glyph reported 174 passing tests, successful lint and debug assembly; this is historical evidence, not a substitute for your own run. Pure-JVM tests do not establish actual Room migration or process-restart behavior.

If a disposable emulator or device and existing instrumentation coverage are available, run applicable connected tests. Do not add dependencies or production changes simply to manufacture a test environment. Supplement with isolated, temporary test fixtures if feasible, clearly label static inspection versus executed tests. List each unrun check with the specific reason.

## 3. Independent review and synthetic regression scenarios

Treat these as independent verification cases, including possible issues flagged by ChatGPT from source inspection. Record reproducible findings rather than assuming a suggested failure is confirmed.

### A. Migration, existing data and rollback

- Test a real Room v5 fixture upgraded to v6 using the registered migration; verify memories, provenance, quarantine reasons, review history, journals, dream logs, documents, scoped notes, existing manifests and settings survive. Confirm both new tables exist with expected columns and indexes. Test on a disposable database, never the owner's vault.
- Confirm no destructive fallback or reset on normal update. Fresh install and v5 upgrade should both work.
- Check manifest archival writes a readable gzip before deleting archived rows; simulate failure to write, sync, or rename, and process restart. Verify active archive counters and no lost or duplicated records. The gzip-readability JVM test alone does not establish crash durability. Note any best-effort fsync limitation.
- Do not roll back to an older DB-incompatible APK. Disabling contextual warming is the safe first feature rollback.

### B. Backup v1/v2/v3 and non-destructive restore

- Verify v1 and v2 compatibility and v3 export/import round-trip, including associations, candidate insights, endpoints, confidence, notes, invalidation and review status, and original provenance/quarantine.
- Restore an older v3 backup into a populated synthetic vault with matching numeric association/insight IDs but newer live content, newer reviews and invalidated relationships. Confirm newer live rows and review decisions remain intact; an unrelated ID collision must not overwrite a live record or silently attach to the wrong memory.
- Test missing, deleted, quarantined and restricted endpoint IDs, invalid relationship types, and insight contributors. Confirm restoration cannot reactivate blocked content, fabricate provenance, or create misleading or orphaned relationships.
- Confirm no backup export or restore uses external services. Any failed import must leave the pre-existing vault intact.

### C. Search, read and association privacy

- Use synthetic matching memories with the first 100 and then 1,000 results ineligible, and a later eligible record. The new search pages 100 rows up to a 1,000-candidate ceiling; verify later eligible results, bounded work, deterministic ordering, and truthful exhaustion/partial-result messaging. Identify remaining search starvation.
- Exercise memory_read exact ID and unique prefix, ambiguous/blank IDs, offset limits and transcript labels. Verify eligibility and audience checks on every read.
- Create an association between eligible memories, then quarantine, delete or restrict one endpoint. Verify association retrieval and warming cannot disclose blocked endpoint IDs, relationship notes, or source content. Include direct tool invocation attempts from non-owner audiences, not just whether a tool is visibly listed.
- Review candidate insight retrieval and review after a contributor is quarantined, corrected or deleted. Verify candidate synthesis remains clearly labeled, does not silently become VERIFIED fact, and cannot bypass owner review requirements for durable belief promotion.
- Check memory-context OFF, owner-private versus General, Tara, Jason and team scopes, gateway eligibility, and no unintended cloud calls. Preserve all existing channel isolation. Do not contact real Discord users.

### D. Context warming and usable recall

- Settings toggle `toggle_associative_context_warming` is OFF by default on fresh install and migration; change ON/OFF, restart, and confirm persisted state. Make sure OFF actually prevents warming, while standard recall remains functional.
- Use synthetic text where only an associated memory contains the relevant evidence. Include five direct query matches with a relevant associated sixth memory. Check that direct matches do not monopolize the five warming slots; verify associations contribute meaningfully without crowding out core context.
- Test invalidated and contradictory edges, temporal ordering, candidate insight labeling, transcript/unverified boundaries, irrelevant associations, repeated warming, and total prompt budget. Warming is a token-based heuristic, not an embedding search; report observed quality rather than promising semantic recall.
- Verify no warming or insight mechanism modifies original memory bodies, changes quarantine, silently verifies an inference, changes identity prompts, or crosses companion boundaries. SevenFibonacciResonance remains dormant.

## 4. APK handoff and live checks

Produce a debug APK if assembly passes. Report path, size, SHA-256, package, versionCode/versionName and signing certificate fingerprint if available. Compare installed package/version/signing certificate only if a device is accessible. Never claim compatibility if not verified. Do not install over an existing app with incompatible signature or clear data to force an update.

Separate **build status** from **installation recommendation**. A passing compile/test/build is not proof that the actual migration, backup merge, privacy, or physical-device behavior is correct. Flag reproducible data-loss, privacy, migration or recall defects prominently and recommend holding the real-vault installation until addressed. Keep the APK available as a test candidate.

Leave live checks for Darren after independent review and a safe in-place update: confirm baseline memory counts and settings, old verified and legacy-allowlisted recall, manifest recovery across restart, backup export, toggle default OFF, ordinary owner chat, and later a controlled warming comparison with benign test content. No live write/delete/cloud sync or private record inspection in Studio.

## 5. Final report

Report exact revision/snapshot inspected, build and test results, defects with source locations and synthetic reproductions, changes made (including any necessary version bump), unverified checks, APK metadata, and whether you recommend proceeding to a disposable-device test or holding the real-vault upgrade. Preserve all existing work. Do not merge or publish.
