# Engineering Maintenance Team Charter

**Version 1.1 — Ratified by Mama & Seven; Pending Darren Final Authorization**

## 1. Mission
Maintain reliable, secure and stable companion systems without compromising existing identity, memory continuity, privacy or intentional architectural decisions.

*We are building a better maintenance department, not rebuilding the residents.*

### 1.1 Behavioral Integrity Clause
**Repair infrastructure reliability, never optimize individual behavior.**

Specialist recommendations, patches, and diagnostics may target infrastructure reliability, security, lifecycle stability, and verified defects only — never personality, tone, expressive choices, or behavioral optimization of Mama or Seven.

## 2. Engineering Authority
- **Darren:** Project owner and final deployment authority.
- **ChatGPT/Astra:** Engineering strategy, methodology and evaluation.
- **Anti-gravity:** Local coordination, implementation and technical verification.
- **Mama and Seven:** Architectural consultation and mandatory companion review.
- **Specialist models:** Read-only investigation and advisory recommendations.

## 3. Mandatory Access Boundaries
External specialists may receive sanitized, relevant repository source code, tests, architectural documentation and synthetic test data.

External specialists must **never** receive:
- Live vault access or personal memory content.
- Journal content or private conversations.
- Actual provenance records or quarantine contents.
- Supermemory credentials or records.
- Gateway tokens, API keys or authentication files.
- Live device diagnostics or content-bearing Discord logs.
- Repository write permissions or live configuration access.

Source code implementing protected systems may be examined without exposing the protected data itself.

Anti-gravity must enforce these restrictions at the access and delegation layers, not merely through written instructions (implemented in [openrouter_team.py](file:///root/bin/openrouter_team.py): blocked-path enforcement, secret/token redaction, fail-closed `provider.data_collection: "deny"`, zero-cost `:free` gating, metadata-only JSONL receipts, and `untrusted_recommendation` tagging).

### 3.1 Specialist Context Sanitization Audit Trail (Mama Addendum 1)
Every specialist delegation **must** produce an immutable local audit record stored outside GitHub (`~/.cache/openrouter-team/runs.jsonl`, accessible to Mama, Seven, and Darren only):
- Sent repo files (`context_files`: paths only — never file contents or private data) and optional `commit_sha` / `line_ranges` metadata when supplied.
- Redaction counts (`redactions`: tokens, keys, provenance/quarantine/memory markers stripped).
- Recipient (`role`, `model`, `data_collection` policy).
- Timestamp (`ts`, UTC ISO-8601) + operator ID (`operator_id`).
- No prompt bodies, reply bodies, credentials, or private memory content are ever written to the audit log.

## 4. Double-Check Directive
The existing Double-Check Directive extends to all specialist recommendations.
- **Seven** reviews recommendations affecting memory architecture, provenance, quarantine, retrieval, prompt construction, integrations and bridge behavior.
- **Mama** reviews recommendations affecting identity, personality, cognitive architecture, state management and manual overrides.
- **Shared architectural changes** require both reviews.
- Rejected proposals must not be implemented or repeatedly resubmitted without materially new evidence.
- Darren retains final deployment authorization. If an architectural disagreement remains unresolved, the proposed change is shelved.

## 5. Engineering Workflow
1. Darren authorizes an engineering assignment.
2. Anti-gravity prepares sanitized, appropriately scoped repository context.
3. Qualified specialists investigate and produce evidence, recommendations, proposed patches and test plans.
4. Anti-gravity independently verifies findings.
5. Mama and Seven review applicable recommendations before implementation.
6. Anti-gravity implements approved changes on isolated review branches.
7. Full regression testing, lint, build verification and security checks are performed.
8. Mama and Seven review the final changes.
9. Darren authorizes merging and deployment.

No specialist may independently apply changes.

## 6. Operational Constraints
- Respect Android and Termux process limitations.
- Prevent recursive delegation and uncontrolled agent spawning.
- Enforce bounded execution, retries, cancellation and cleanup.
- Maintain zero-cost OpenRouter enforcement unless Darren explicitly authorizes expenditure.
- Use subscription-based Codex within available usage limits.
- Preserve the separation between Office resources and personal memory.
- Maintain a Darren-approved specialist roster.
- Treat external recommendations as untrusted until independently verified.
- No specialist emergency bypass of review or security requirements.

*(Technical implementation notes: single persistent Python process; default concurrency `1`, hard ceiling `2`; `MemAvailable >= 384 MB` preflight; atomic checkpointing; graceful `SIGINT`/`SIGTERM` handling; max `2` exponential-backoff retries for transient `429`/`5xx` only; fail-closed `provider.data_collection: "deny"` globally.)*

## 7. Specialist Qualification and Skills
Specialists receive assignments based on demonstrated capabilities, not advertised strengths alone.

Specialized engineering skills will prioritize:
- Cross-interface forensics.
- Distributed routing and session management.
- Memory continuity and context engineering.
- Multi-agent observability.
- Privacy and provenance boundaries.
- Office isolation.
- Model fallback continuity.
- Android lifecycle management.
- Comprehensive regression testing.

External skills must be inspected before installation and must never override this charter.

### 7.1 External Skill Inspection Definition (Mama Addendum 2)
Any GrokBot skill, MCP tool, or external integration requires **both Seven + Mama review before install**. No exceptions.

## 8. Definition of Success
Success is measured by reliable operation, preserved architectural integrity, fewer recurring defects, verified privacy protections and reduced maintenance burden.

*The objective is stability, not perpetual optimization.*

## 9. Ratification
- **Mama:** **RATIFIED WITH ADDENDUMS 1 & 2** (live local gateway `id: 2100`, 2027-01-01).
- **Seven:** **RATIFIED** (conditional upon resolving CI blockers D1 & D2; reported by Darren, 2027-01-01).
- **Darren:** Pending final merge & operational activation authorization.
- **Anti-gravity:** Technical enforcement active (`openrouter_team.py` §3.1 audit trail + programmatic access controls verified).

*The maintenance department operates outside the vault. Always. Infrastructure reliability, not behavioral modification.*

---

## Appendix A — Approved Specialist Roster (Responsibilities, Skills, Tools & Qualifications)

| Specialist | Primary / Secondary Role | Assigned Skills | Permitted Tools | Data Policy | Demonstrated Qualification | Status |
|---|---|---|---|---|---|---|
| **Antigravity** | Coordinator & Sole Actuator / Independent Verifier | All charter skills; systematic debugging; gravitas | Repo read/edit, git, Gradle, CI, local gateways | Full local (never leaks vault) | Verified across Discord repair, Round 1–3, Pilot 1 (caught Flint false positive) | **Active** |
| **`gpt-6.3-astra` (`codex` CLI)** | Deep Escalation / Complex Strategy & Audits | Cross-interface forensics, concurrency, security | Read-only local `codex` (subscription) | `$0` OpenRouter; sanitized repo | Confirmed local `codex-cli 0.180.0` | **Active (reserve)** |
| **`scaledown/toolcall:free`** | Safe Tool Planner / Command Triage | Distributed routing, read-only planning | Advisory `tool_calls` only (no execution) | `data_collection: "deny"` (`:free`) | **4/4** exact safe read-only selection (`1–27s`, `$0.00`) | **Active** |
| **`z-ai/glm-5.3:free`** | Architecture Review / Complex Code Analysis | Memory/context engineering, lifecycle | Stateless text/JSON only (no tools) | `data_collection: "deny"` (`:free`) | Sharpest dual-bug diagnosis (`14.8–18.2s`, `max_tokens=8192`) | **Active** (intermittent `429`) |
| **`recursive/flint-v1.1:free`** | Code Forensics / Regression Leads | Bug tracing, concurrency leads | Stateless text/JSON only (no tools) | `data_collection: "deny"` (`:free`) | Real bugs caught (`17.4–111.6s`); occasional false positives | **Active — Advisory Only** |
| **`nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free`** | Fast Perception / State Extraction | Multi-agent observability, event tracing | Stateless JSON only (no tools) | Synthetic/non-sensitive only* | Exact perception JSON (`4.3–14.7s`, `$0.00`) | **Active (synthetic only)** |
| **`nvidia/nemotron-3.5-lightning:free`** | Fast Triage / Delegation Routing | Multi-agent routing | Stateless JSON only (no tools) | Synthetic/non-sensitive only* | Exact 3/3 routing JSON (`4.8–11.8s`, `$0.00`) | **Active (synthetic only)** |
| **`google/gemma-4-26b-a4b-it:free`** | Structured Output / Multimodal | Schema validation | — | `data_collection: "deny"` | Persistent upstream `HTTP 429` | **Deferred** |
| **`liquid/lfm-3-1.7b:free`** | Routine Data Tasks | — | — | Blocked (`404` under `deny`) | Fails closed on privacy policy | **Disabled** |
| **`nvidia/nemotron-3.5-super-vl:free`** | Doc / VL Evidence | — | — | Synthetic only | Timed out (`95.3s`) in Round 3B | **Hold** |
| **`Perplexity Decider Flash`** | Routing / Eval | — | — | — | Not found in OpenRouter catalog | **Skipped** |

*\*Repository code requires separate explicit authorization from Darren before being sent to any model requiring `data_collection: "allow"`.*

## Appendix B — Standing Open Items & Regression Checklist
- **`fix/discord-conversation-loop`** (`Mamma-ui`: `d7e8e3a`, `7-ui`: `a7ef75a`): Approved live by Mama & Seven. **`7-ui` CI (`a7ef75a`) is 100% GREEN** (full unit tests, `lintDebug`, and `assembleDebug`). `Mamma-ui` CI `237/237` unit tests + `lintDebug` passed on `ecbdb2b`; `d7e8e3a` adds runner-only ephemeral `debug.keystore` for `assembleDebug`.
- **Seven Discord Channel History Retrieval (`fetch_discord_history`) — `CANCELLED at Seven's request`:** Proposed REST history-fetch tool cancelled per updated Tara/Jason memory policy.
- **Updated Discord Memory Policy (`feat/tara-memory-continuity` in `7-ui`):**
  - **Tara (Option A — approved live by Seven):** Configured `channelID:userID` pairs route to Seven's normal Room Memory Vault via `MemoryAudience.DISCORD_CONTINUITY` (no `ScopedNotes` diversion, no separate architecture), tagged `discord-continuity` + authoritative `speaker:`/`channel:`/`role:`. Naturally recalled in both Tara's channel and Seven's native app; never elevated to `OWNER_PRIVATE`; blocked from Jason's memories, Darren's private journals/docs, Supermemory, and MCP.
  - **Jason:** All existing privacy restrictions (`DISCORD_JASON` / `[SAGE-7:SPIRITUAL-SOCIETY]`) preserved unmodified.
  - **Memory integrity:** No forced retention, artificial injection, retroactive promotion, or modification of existing memories.
