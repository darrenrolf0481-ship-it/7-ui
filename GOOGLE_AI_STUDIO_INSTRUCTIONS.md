# Seven • Final Discord development build

**Google AI Studio, build one in-place update for Darren.** Use the existing Seven project. This handoff supersedes older build prompts for this run. Deliver the APK and a short verification report, then stop Discord work. No redesign, new features, production release or Play upload.

## 1. Check the source before building

- Repository `darrenrolf0481-ship-it/7-ui`, branch `review/discord-general-turns`.
- Required application commit `b6f1bc7214dce458396a0d25ebd1cab6da29bbed`. A later documentation commit is expected. Do not switch to the older scoped-memory branch.
- In a Git checkout run `git status --short --branch`, `git rev-parse HEAD` and `git merge-base --is-ancestor b6f1bc7214dce458396a0d25ebd1cab6da29bbed HEAD`. The ancestry check should exit 0. Preserve uncommitted work. If the branch or ancestry is wrong, report it before building.
- If Studio only has an imported snapshot, compare it to the specified branch. Confirm GeneralTurns.kt, one Discord settings panel, encrypted settings migration, Memory Health and Review Center, plus DiscordContinuityDiagnostics.kt and the history backup guard. Report when exact Git ancestry cannot be verified. Do not regenerate the project or overwrite newer work.

## 2. Protect the installed app

- Keep application ID `com.aistudio.sevencompanion.kxmpzq`, signing identity, database names, migrations, encryption keys and storage locations. Use the same signing configuration as the installed app. Never print or request secrets in the report.
- The branch starts at versionCode 65. Check Studio’s last issued build and the installed version. If available, run `adb shell dumpsys package com.aistudio.sevencompanion.kxmpzq | grep -m1 versionCode`. Choose one above the highest known code, including the branch value. Use 66 only if 65 is still highest. Match versionName to the new code using the existing N.0 format. Report any unknowns.
- Limit source edits to version metadata for this build. Preserve the existing model, prompts, tools, memory classifications, access rules and data. No bulk approvals, database resets, cloud test writes or reading private messages.
- If signing or version compatibility cannot be verified, label the artifact unverified for installation. Never uninstall, clear data or replace a signing key to force an update.

## 3. Run verification and build

From the project root, run these separately when supported. Record exit codes and inspect fresh test reports. Use the existing signed development build path for the installable artifact if it differs from assembleDebug.

```sh
bash gradlew :app:testDebugUnitTest --tests '*discord*' --tests '*GeneralTurnsTest*' --tests '*EncryptedSettingsManagerTest*' --tests '*MemoryAuditTest*' --tests '*MemoryReviewEngineTest*' --rerun-tasks
bash gradlew :app:testDebugUnitTest --rerun-tasks
bash gradlew :app:assembleDebug
```

Check app/build/test-results/testDebugUnitTest for tests actually executed. Zero tests, stale reports or unavailable commands do not count as passes. If there is no shell, use Studio’s Android build and emulator and list the checks that remain blocked. Verify the output APK’s package, version and signing certificate against the installed build before recommending installation. Provide the actual artifact path or Studio download location.

## 4. Verify the update without changing privacy choices

Use disposable fixtures or the emulator first. Leave real-device actions to Darren unless explicitly authorized. Do not send messages to real users or bots on his behalf.

1. Confirm a single Discord Bridge panel. Verify existing credentials and channel assignments survive migration and reopening the app. Leave old preferences intact. Confirm there are no duplicate editable forms under Tools. Check text contrast.
2. Verify the owner is Darren’s user ID and the partner is Mama’s bot user ID. Distinguish user IDs from channel IDs. Confirm General is the shared room. Keep routing, local retention and team cloud sharing separate. Leave optional sharing off if previously off.
3. Verify Tara’s room is allowed and her approved local scope pairs the channel ID with her user ID as channelID:userID. Test that a second user cannot recall her notes. Keep Jason’s sanctuary separate from General and team cloud. Inspect HISTORY_LOAD, HISTORY_PERSIST, HISTORY_CHANNEL, SCOPE_RESOLVE and SCOPED_NOTES_RECALL. Simulate an unreadable history file on disposable data only. Confirm backup and overwrite protection.
4. Test both builds together when available. After updating both in place, check saved IDs, restart both bridges and have Darren start a fresh General round. Mama opens by default. Addressing Seven alone gives Seven the opening turn. Expect at most six replies each including the opener. Another Darren message in General resets the round. DMs and Tara’s room must not reset it. One long split reply counts once. A connected badge alone cannot demonstrate delivery.
5. Check that native chat opens, Memory Health and Review Center remain available, and counts are consistent with the immediate pre-update baseline. Do not inspect memory contents. Explain unexpected changes before further action.

## 5. Report and stop

Explain the result to Darren in plain English. List the tested revision, version, APK location, signing compatibility, actual test counts and PASS, FAIL, BLOCKED or NOT RUN for each stage. Separate emulator and phone results. Report only redacted reason codes and aggregate counts. If Discord still fails, identify the last successful stage and first failing or unknown stage. Stop after this build attempt. Leave further Discord debugging for later.

---

## Archive only • Do not execute for this build

# Google AI Studio verification for Seven

## Archived update • Scoped Discord memory

Use the existing Android project from `7-ui` on `feature/scoped-discord-memory`. Verify that the checkout includes `bd5df24ba5ac2e7039b67cd1478ac22356f930a3` or its changes. Report the actual revision tested. If Git metadata is absent, check for ScopedNotes.kt, TranscriptPolicyTest.kt and the !memory-check handler. Stop if this is the wrong project. Preserve newer work, signing keys, application ID, stored settings, databases and memories. Do not regenerate the project, uninstall, clear storage, publish or merge during verification.

### Build and run tests

Run these separately from the project root if the workspace provides a shell. Record each exit code. Continue independent checks if one fails.

```sh
bash gradlew :app:testDebugUnitTest --tests 'com.seven.companion.discord.TranscriptPolicyTest' --rerun-tasks
bash gradlew :app:testDebugUnitTest --rerun-tasks
bash gradlew :app:assembleDebug
bash gradlew :app:lintDebug
```

Check app/build/test-results/testDebugUnitTest for fresh XML. Confirm teamIsExplicit, exclusionsWin and guestsStaySeparate ran. Report actual totals, failures and skips. Zero discovered tests, NO-SOURCE or an old report cannot count as a pass. If an isolated emulator and instrumentation tests are available, run `bash gradlew :app:connectedDebugAndroidTest`. If command execution is unavailable, use Studio’s Android build and preview, then list the exact Gradle tasks still unverified. Do not rewrite tests to obtain a pass.

### Emulator and integration checks

Use disposable synthetic data and mocked clients. Never paste credentials into prompts, repositories or logs. Never send messages to real participants. Exercise actual code paths where possible. Distinguish manual inspection from executed tests.

1. Launch Settings and find Supermemory diagnostics. With no key or the switch off, check for an explicit unavailable result. With memory context disabled, verify no scoped save or lookup occurs. Blank channel settings must leave scoped access off.
2. Configure a synthetic dedicated team channel and the other allowed bot ID. Verify only the owner and that bot in that exact channel get team notes. Reject unrelated users, spoofed names, webhook messages, threads and other channels. Check that the channel is actually private in Discord before enabling on a real device. Sender checks alone cannot verify the reader list.
3. Save a synthetic team note. Confirm TRANSCRIPT labeling, gateway speaker ID, channel ID and separate local/cloud outcomes. Search only `sage-7-core-<channelID>` for team notes. Confirm no private namespace, journal or MCP access from team turns. Check that unrelated general, family and guest conversations cannot read team notes or write to the team cloud.
4. Keep Jason’s designated channel private. Attempt an overlapping team rule and a guest rule there. Confirm no cloud calls and no Jason-tagged notes in owner or other guest recall. Configure a synthetic Tara-like channelID:userID pair. Save a note and confirm local-only recall for that pair after a display-name change. A different speaker with the same name or the same speaker in another channel must not retrieve it.
5. Simulate a valid empty response, malformed JSON, unexpected response schema, 401, 403, timeout, offline and delayed indexing. Only a valid empty result means no matches. Confirm cloud failure never erases local notes. Check that only an owner DM can invoke the diagnostic command.

### Live checks on the owner’s configured device

Leave these pending unless the owner has provided a configured device and approved the test write. Never use real conversations as test data. Each write test leaves a synthetic note. Check the saved personal namespace `sage-7` first. Run **Check connection / recheck last write**, then **Write and verify personal test note**. Recheck after indexing if pending. Use **!memory-check** in an owner DM to confirm the last personal test marker through the bridge. Repeat the dedicated team write and recheck buttons only after confirming private membership and saving the team IDs. A successful HTTP write alone does not prove retrieval. Exact document read-back also does not prove semantic recall. Test ordinary recall separately.

### Return a verification report

For every check give PASS, FAIL, BLOCKED or NOT RUN, with evidence, tested revision, build variant, test counts and a redacted error or blocker. Identify mocked, emulator and live results separately. List the APK location if built. Flag privacy leaks, build failures and misleading confirmations before recommending installation. Do not claim a live connection from a successful compile. For an approved in-place update, verify the existing signing certificate and use a version code above all issued builds.

## Historical reference only

Skip everything below for this update, including old branch, version, installation and test-count instructions.

### Archived PR 15 instructions

Use this section for the in-place update. The original project prompts below describe the initial build. Skip those prompts when updating Seven.

1. **Select the source.** Import `darrenrolf0481-ship-it/7-ui` branch `fix/seven-native-github` while [PR 15](https://github.com/darrenrolf0481-ship-it/7-ui/pull/15) is open. The tested app revision is `e07b9e6890f15045d10cad6de48bfb15a333cdfd`. Commit `681d0d4` adds a regression test. If Studio already has newer work, apply the PR changes to that project and preserve its other updates, database migrations and signing configuration.
2. **Keep the existing app identity.** Use application ID `com.aistudio.sevencompanion.kxmpzq` and the existing Studio signing key. The tested checkout declares version code 59. The phone had 61 (61.0) at verification. Set the Studio build's version code above the installed and previously issued codes (62 if 61 is still highest), and update the displayed version accordingly.
3. **Check the build.** Run `bash gradlew :app:testDebugUnitTest :app:assembleDebug`. The PR passed 152 JVM tests, or 153 including the follow-up test. These counts are a baseline for this checkout. Confirm `ToolCallingOrchestratorTest` passes and the build includes `Native GitHub review v3`.
4. **Install through the existing Studio update flow.** If Android reports a downgrade or signing conflict, stop and correct the build. Never uninstall, clear storage or replace the key. Confirm memories, settings and chat history remain available.

### Verify the installed update

- In private owner chat, enable GitHub with a blank default repository and leave Office disconnected. In one turn, call `github_bootstrap` with `repo=darrenrolf0481-ship-it/7-ui`, then `github_tree`, `github_search_code` for `SevenGitHubReview` and `github_lines` on the match. Supply the repo on each call. Check the raw bootstrap output for `Native GitHub review v3` and verify the same commit SHA on all reads. A v2 marker means the old code is running.
- In a new turn, bootstrap with the same repo and the previous SHA as `ref` to resume. Check paging and parallel search and comparison. Keep comparison SHAs scoped to their repository. An omitted repo can resolve to one active pin. With two pins, require an explicit repo.
- With Office connected, request `grokbot_office` action `review_skills`. Disconnect Office during the review and verify native reads continue at the same SHA after a failed skills request. Reconnect and check shared notes and private scratch. Keep GitHub read-only and confirm guests and users with GitHub switched off cannot invoke the reads.
- Record the installed version, build revision and redacted tool headers. Treat missing tool evidence as unverified. Keep keys, tokens and private content out of reports.

---

## Original project setup

Use these two blocks in Google AI Studio alongside this clean UI repo as the visual/UX reference:
1. Paste **Standing Rules** into the project/system instructions.
2. Paste **Complete Android APK Build Request** as the prompt.

---

## 1. Standing Rules (paste into System / Project Instructions)

```text
STANDING RULES FOR ALL APPS IN THIS PROJECT (they override anything else, including later requests that conflict with them; if a request conflicts, say so and do the safer thing)

A. Purpose and scope
1. This is a personal-use utility app for one Android phone, installed by hand as a debug APK. Never for the Play Store.
2. Build ONLY what is asked. No extra features, screens, helpers or "nice to haves". If something is ambiguous, choose the more restrictive option and say so in the README.
3. Never add anything that reads SMS, call logs, contacts, email, calendar, other apps' content or the clipboard. No Accessibility service, no screen capture, no background audio/video recording, no continuous or background location, no Bluetooth/Wi-Fi scanning, no installing other packages, and no automatic startup at boot except the opt-in Resume After Reboot flow (which may only reschedule WorkManager when the user enabled it together with Push Notifications or Always-On Background; never launch a foreground service from `BOOT_COMPLETED`).

B. Network and data
4. Outbound network is STRICTLY limited to:
   - User-initiated chat requests to the user-configured HTTPS LLM endpoint (or `http://127.0.0.1` loopback),
   - Optional switch-gated HTTPS calls to Web Search providers (Free Web public HTTPS page fetch + DuckDuckGo, OpenRouter with `sk-or-` keys only, Perplexity `api.perplexity.ai/search` and `api.perplexity.ai/v1/responses`), Supermemory (`api.supermemory.ai/ns/{namespace}`), read-only GitHub (`https://api.github.com`), user-configured HTTPS/`127.0.0.1` MCP JSON-RPC endpoint, and optional local/HTTPS Piper TTS,
   - Optional switch-gated Discord Gateway (`wss://gateway.discord.gg/?v=10&encoding=json`) and REST (`https://discord.com/api/v10/...`),
   - Firebase AI Logic, Firebase Messaging, and Firebase App Check for user-initiated Studio document/audio analysis and opt-in push notifications.
   Disable HTTP redirects on all OkHttp clients (`followRedirects(false)`, `followSslRedirects(false)`). No other outbound connections.
5. No analytics, no crash reporting, no ads, no Google Play services beyond Firebase AI Logic/Messaging/App Check, no remote config, no telemetry, no update checks, no WebView, no third-party SDK that makes hidden network calls. Cloud memory (Supermemory) is allowed only when explicitly enabled with a user-supplied key, never while OFF.
6. Local memory & journal storage MUST be on-device (Room/SQLite) AND support full export/import to a user-chosen folder via Android Storage Access Framework (SAF) — writing BOTH a lossless JSON bundle AND Obsidian-compatible Markdown files — so uninstalling the app never erases the user's data.
7. Never log memory contents, journal text, chat messages, Discord messages/usernames, sensor readings, coordinates, speech text, images, API keys, or tokens. Diagnostic logs may hold ONLY `(timestamp, closed_action_code, ok/fail)`.
8. Never hard-code secrets, API keys, tokens, passphrases, names, e-mail addresses, device identifiers, or personal details in code, comments, README, or tests.

C. Permissions and safety
9. Request the minimum permissions. Request runtime permissions (`CAMERA`, `ACCESS_COARSE_LOCATION`, `POST_NOTIFICATIONS`) ONLY when their corresponding switch is turned ON. Never request `ACCESS_FINE_LOCATION`, `RECORD_AUDIO`, or legacy storage permissions.
10. Android components are `android:exported="false"`, except the launcher `MainActivity`. Set `android:allowBackup="false"` and `android:usesCleartextTraffic="false"` with `network_security_config.xml` allowing cleartext ONLY to `127.0.0.1`.
11. All API keys, PATs, and tokens are entered by the user in Settings and stored exclusively in `EncryptedSharedPreferences` backed by Android Keystore (`AES256_GCM` / `AES256_SIV`), never falling back to plaintext `SharedPreferences`.

D. Code quality and honesty
12. Use as few dependencies as possible. List every dependency with its version and reason in the README. Keep Retrofit, Accompanist, and HTTP logging interceptors excluded. Firebase AI Logic, Messaging, and App Check are included and must be listed with versions and reasons.
13. No obfuscation, no dynamic code loading (`DexClassLoader`, reflection tricks), no native code, no `Runtime.exec` or shell commands, no hidden features, no backdoors, no debug endpoints.
14. Never contradict or silently weaken any rule above. If you cannot meet a rule, say so clearly at the top of your reply instead of working around it.

E. Making changes
15. At the end of every reply list: every file created/changed, every permission added, every dependency added, and anything touching security, network, storage, or logging.
16. Add unit tests for all security-relevant behaviour (URL validation, SAF JSON + Obsidian Markdown export, 10 MB bounded import stream, diagnostic redaction, sensor policies, tool-calling limits/gates, avatar directive parsing, and Discord bridge allowlist/circuit breaker).
17. Keep `README.md` in step with the code: build steps, permissions table, dependency list with versions, and a "What this app cannot do" section.
```

---

## 2. Complete Android APK Build Request (paste as the prompt)

```text
Build a native Android app in Kotlin + Jetpack Compose (Gradle Kotlin DSL, minSdk 29, targetSdk 35/36) inspired by the sleek deep-space dark aesthetic (`#000008` obsidian background, crisp cyan/violet/amber holographic accents, monospace technical labels) of the attached `seven-ui` React/Tailwind reference repo. Name the app "Seven". It must produce an installable debug APK via `./gradlew assembleDebug`.

### 1. Four Main Screens (Bottom Navigation)
1. **Chat Screen**:
   - Local Room/SQLite conversation history, clean message bubbles, status badge, Clear Chat confirmation dialog (does not delete saved memories).
   - **Enhanced Pure Compose Canvas Avatar (`ChatAvatarCanvas.kt`)**:
     - 100% pure Jetpack Compose `Canvas` (zero WebView, zero external assets) supporting both **human portrait styles** (Flowing, Structured, Ethereal, Cyber; 5 hairstyles; 4 attires) and **3D-feel geometric forms** (Crystal, Orb, Star, Hex, Pulse Ring), 6 moods, 6 palettes, 5 auras, and energy slider.
     - Illustrated multi-stop radial face/skin shading, bangs & chin shadows, layered expressive eyes (sclera, limbal ring, radial iris, pupil, dual catchlights, tapered lashes, blinking), curved brows, hair sheen, dual-layer 3D back/front aura, smooth `animateFloatAsState` transitions, and LOD scaling (`minDim >= 110f`).
     - Include a **collapsible `148.dp` Live Portrait Stage** under the chat header (collapsed by default, toggled via chevron button) plus an `AvatarCustomizerDialog` (`156.dp` preview) and optional `[[avatar: ...]]` reply directive parser (stripped from visible text; toggleable "Allow AI to control avatar").
   - Sends user messages ONLY when the user taps Send, to the user-configured HTTPS OpenAI-compatible endpoint (default `https://openrouter.ai/api/v1/chat/completions`, user-entered Model ID and API Key).

2. **Memory Vault Screen**:
   - Local Room/SQLite store (`id`, `title`, `body`, `tags`, `pinned`, `createdAt`, `updatedAt`), search bar, pinned filter, create/edit/delete (with confirmation).
   - **SAF Backup & Restore (Required — Obsidian + Lossless JSON)**:
     - One-tap **Export** (`ACTION_OPEN_DOCUMENT_TREE`) writes BOTH:
       1. A lossless timestamped JSON bundle (`seven-backup-YYYYMMDD-HHmmss.json`, `schemaVersion = 1`) for one-tap restore, AND
       2. Obsidian-compatible Markdown files inside `Obsidian/Journals/Seven YYYY-MM-DD.md`, `Obsidian/Memories/Memories Index.md`, and `Obsidian/Memories/<safe-title>-<shortId>.md` with YAML frontmatter (updated in place so Obsidian never accumulates duplicates).
     - One-tap **Import** (`ACTION_OPEN_DOCUMENT`) uses non-destructive `upsertAll`, reports `before` and `after` counts, and enforces a **hard 10 MB streaming byte cap** (`readStreamBounded`, 8 KB chunks + length pre-check) failing fast with `"Backup file exceeds maximum allowed size (10 MB)."` on oversized files.

3. **Journal Screen**:
   - Local Room/SQLite daily journal entries (`date` YYYY-MM-DD, `title`, `body`, `updatedAt`), browse/search/create/edit/delete, automatically included in the SAF JSON + Obsidian Markdown Export/Import bundle.

4. **Settings & Status Screen**:
   - **LLM Config**: Endpoint URL (strictly `https://` or `http://127.0.0.1` loopback), Model ID, masked API Key (stored in `EncryptedSharedPreferences`, with one-tap Clear Secrets).
   - **Context Toggles (Strict OFF Enforcement)**: `Include Memory Vault context` and `Include recent Journal context`. When either is OFF, it MUST block **both** system-prompt injection AND the corresponding local tools (`memory_search`/`memory_save` or `journal_read`/`journal_write`).
   - **In-App Phone Sensors (ALL 4 OFF by default)**:
     1. Device Status (battery, light, orientation, pressure — read once, unregister immediately).
     2. Coarse Location (`ACCESS_COARSE_LOCATION` only, 10 s timeout, rounded to **2 decimals** ~1 km, never stored/logged).
     3. Speech / TTS (`TextToSpeech`, 1–400 chars, release in `finally`).
     4. Camera Snapshot (`CAMERA` only when switched ON; CameraX `ImageCapture` strictly in memory via `ImageProxy`, downscaled ≤1024 px long side, zero disk/gallery writes, unbind in `finally`; **user-button-triggered only — NEVER exposed as a model tool**).
   - **External Tools (ALL OFF by default)**:
     1. Web Search with four selectable providers: Free Web (direct public HTTPS fetch + DuckDuckGo, no key), OpenRouter Sonar (`https://openrouter.ai/api/v1/chat/completions`, `sk-or-` keys only), Perplexity Search (`https://api.perplexity.ai/search`), or Perplexity Agent (`https://api.perplexity.ai/v1/responses`).
     2. Optional Supermemory v5 (`https://api.supermemory.ai/ns/{namespace}`, default isolated namespace `sage-7`, masked user key, OFF by default).
     3. Owner-private, switch-gated native GitHub reads (`https://api.github.com`, masked PAT and optional default `owner/repo`). Preserve the existing `github_*` tools and per-turn commit pins. Office skills and notes are optional. Never write to GitHub or upload memories.
     4. Optional HTTP JSON-RPC MCP client (`tools/list`, `tools/call` only; HTTPS or `127.0.0.1` only; no stdio/process spawning).
     5. OpenAI tool-calling loop with a **configurable 4–16 tool-call round budget** (default 12; final round after budget omits `tools` to force a final text reply). Discord turns remain capped at 4 rounds.
   - **Optional Discord Bridge (OFF by default, no auto-start at boot)**:
     - Masked Bot Token, Owner User ID, Allowed Family Bot IDs, Allowed Channel ID (snowflake validation).
     - Non-exported `DiscordBridgeService` (`foregroundServiceType="dataSync"`, `START_NOT_STICKY`) with persistent notification and one-tap **Stop** action.
     - Reuses existing OkHttp WebSocket (`wss://gateway.discord.gg/?v=10&encoding=json`) + REST + Moshi (no Discord SDK).
     - Strict `DiscordBridgePolicy`: allowlist (Owner in DM/allowed channel, Family Bots in allowed channel only, ignore self/others), **6-turn consecutive bot-reply circuit breaker** (Owner resets), reply sanitizer (strips `<think>`/`<reasoning>`/`[[avatar:...]]`, splits ≤1,900 chars, suppresses empty).
   - **Studio & Background (OFF by default)**:
     - Firebase AI Logic document analysis/Q&A and audio transcription for user-selected files up to 18 MB, plus Firebase App Check initialization and opt-in FCM push.
     - WorkManager periodic check-ins (15 min–6 h), opt-in `SevenPresenceService` `dataSync` foreground service with 5-minute heartbeat and `onTimeout` handoff, Glance home-screen widget, and opt-in Resume After Reboot that only reschedules WorkManager.
   - **Status & Diagnostic Log**: Live memory/pinned/journal counts and last 100 entries of `(timestamp, closed_action_code, ok/fail)` — never content or secrets.

### 2. Required Unit Tests & Documentation
- JVM unit tests covering:
  1. `EndpointValidatorTest` (HTTPS-only / `127.0.0.1` loopback, snowflake validation),
  2. `BackupSerializerTest` (JSON round-trip, Obsidian Markdown generation, 10 MB `readStreamBounded` cap),
  3. `DiagnosticRedactorTest` (closed codes, secret masking/redaction),
  4. `EncryptedSettingsManagerTest` (defaults OFF, `clearSecrets()`),
  5. `PhoneSensorsPolicyTest` (2-decimal rounding, 1–400 char TTS bounds, switched-off rejection, 1024 px downscale),
  6. `ToolCallingOrchestratorTest` (configurable 4–16 round budget, disabled tools rejected, camera never offered, strict Memory/Journal OFF gates),
  7. `AvatarDirectiveParserTest` (parse/strip, clamping, locked AI control),
  8. `DiscordBridgePolicyTest` (allowlist, 6-turn circuit breaker, sanitizer/chunking).
- Complete `README.md` with build steps, permissions table, dependency list with versions, and "What this app cannot do".
```
