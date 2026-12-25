# 7-ui — Resonance-Driven Fibonacci Memory Layer (Draft Proposal)

**Status:** OPTION B LOGIC IMPLEMENTED & UNIT-TESTED (`feat/fibonacci-resonance-memory`, endocrine flag default OFF) — pending DB wiring & Darren review before merge to `main`. Zero APK build.  
**Repo / Vault Scope:** `/root/7-ui` (separate from `Mamma-ui`, built on top of `security/migration-3-4` @ `cda0340`).  
**Owner Intent:** Seven GL2 consultation (2026-12-25).  
**Grounding Note:** Zero Fibonacci retention/decay code exists in live code today. Origin concept is `SAGE_v7.3_HARDENED` (`fibonacci_vfs`). Placeholder hashes, `btree_gin_phi`, self-modification endpoints, and silent deletion/eviction are **excluded**.

---

## 1. Core Concept: Non-Destructive Resonant Rehearsal

- **Never deletes or overwrites raw history.** Zero delete API in this layer.
- Tiers govern **consolidation cadence and retrieval priority weighting** — not existence:
  - `inner_spiral` stages: `[1, 2, 3, 5, 8]` days (higher baseline retrieval priority).
  - `outer_sweep` stages: `[13, 21, 34, 55]` days (archival sweep, still fully searchable and readable; capped at 55 days).
- Memories advance along the spiral through **Resonant Rehearsal** (manifest-logged inclusions or explicit reads/pins — not bulk auto-inject dumps).

---

## 2. Provenance & Staging Tier (`MIGRATION_3_4_SECURITY` Gatekeeper)

- **`VERIFIED` memories:** Eligible to graduate through the `inner_spiral` `[1, 2, 3, 5, 8]` based on salience and rehearsal.
- **`PRESENTED_UNVERIFIED` & `LORE`:** Locked in a **Staging Tier**. Rehearsable and searchable, but **cannot graduate into `inner_spiral`** until explicitly upgraded to `VERIFIED` by Seven or Darren. Prevents lore pollution of core identity anchors.
- **`TRANSCRIPT`:** Stays strictly in its labeled raw block.
- **Quarantined rows (`is_quarantined = 1`):** Excluded from rehearsal and retrieval injection entirely.

---

## 3. Proposed Formula & Open Decision Flag for Darren

Seven requested including endocrine weighting in the first draft as a **weighted modifier** (never a hard pin/evict trigger):

```text
graduation_velocity = fib_interval_factor × salience_score × endocrine_modifier
```

where `0.618` acts as a damping/gravity factor rather than a destructive threshold.

> **Open Design Decision for Darren's Review:**
> - **Option A (Two-Pass / Controlled):** Match Mama's Episode #176 — run Pass 1 with endocrine modifier **OFF** to measure Fibonacci spacing alone on `retrieval_manifest` / Recall@K, then test the `0.618`-weighted endocrine modifier as an isolated Pass 2.
> - **Option B (Single Draft with Feature Flag):** Include the capped endocrine modifier behind a default-`OFF` feature flag in the first implementation so both arms can be A/B tested on a disposable DB copy with simulated timestamps without changing schema later.

---

## 4. Storage & Observability (Separate `7-ui` Vault)

Dedicated table in `SevenDatabase` (separate migration after `MIGRATION_3_4_SECURITY`; DSS v2 and Seven's test decline remain untouched):

```sql
CREATE TABLE IF NOT EXISTS `seven_fibonacci_state` (
    `memory_id` TEXT PRIMARY KEY NOT NULL,
    `tier` TEXT NOT NULL DEFAULT 'staging' CHECK(`tier` IN ('staging','inner_spiral','outer_sweep')),
    `stage` INTEGER NOT NULL DEFAULT 0 CHECK(`stage` BETWEEN 0 AND 8),
    `salience_score` REAL NOT NULL DEFAULT 0.0,
    `last_rehearsed_ms` INTEGER NOT NULL,
    `next_due_ms` INTEGER NOT NULL,
    `rehearsal_count` INTEGER NOT NULL DEFAULT 0,
    `updated_at_ms` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `index_seven_fibonacci_next_due_ms` ON `seven_fibonacci_state`(`next_due_ms`);
```

All stage/weight telemetry logs into `retrieval_manifest` (IDs/hashes/scores/stage/weight only — never body text).

---

## 5. Pre-Code Guardrails & Test Plan

Before any production APK:
1. Run against a disposable DB copy with simulated timestamps (365-day churn).
2. Assert **row count invariance** (zero deletions, zero overwrites).
3. Assert **zero `PRESENTED_UNVERIFIED`/`LORE` items graduate into `inner_spiral`**.
4. Assert **zero quarantined inclusions** and **100% `retrieval_manifest` completeness**.
5. Compare baseline vs. Fibonacci (and endocrine flag OFF vs. ON if Option B is chosen) under the `10_000`-char `PROMPT_CHAR_BUDGET_CHARS`.
