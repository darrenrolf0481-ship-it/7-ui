# Seven — Local-First Android Companion

**Google AI Studio** — [Build and verify the final Discord development update](GOOGLE_AI_STUDIO_INSTRUCTIONS.md) before installing this development build. Report blocked tests separately from passed checks.

Seven is a personal-use, local-first Android companion built in Kotlin + Jetpack Compose (`minSdk 29`, `targetSdk 36`, Gradle Kotlin DSL) with an obsidian deep-space aesthetic (`#000008` background, cyan/violet/amber holographic accents, Orbitron/Rajdhani/JetBrains Mono typography).

## Features

1. **Chat Screen**: Local Room/SQLite conversation history, status indicator, Clear Chat confirmation dialog (preserves saved memories), collapsible `148.dp` Live Portrait Stage (collapsed by default), `100%` pure Jetpack Compose Canvas Avatar (`ChatAvatarCanvas.kt` with 4 portrait styles, 5 hairstyles, 4 attires, 5 3D-feel geometric forms, 6 moods, 6 palettes, 5 auras, energy slider, blinking, and LOD scaling), `AvatarCustomizerDialog` (`156.dp` preview), and optional `[[avatar: ...]]` reply directive parser.
2. **Memory Vault and galaxy visualization** support local search, pinning, editing, and deletion. The galaxy shows shared tags, lets you inspect a memory, and updates as you change filters. Storage Access Framework (SAF) backups include a version 1 JSON file, Obsidian Markdown, and copies of uploaded documents.
3. **Journal Screen**: Daily `YYYY-MM-DD` journal entries stored locally in Room and automatically included in SAF JSON + Obsidian Markdown backups.
4. **Settings & Status Screen**:
   - **Appearance**: System / Dark / Light theme switching with the Iridescent Rock Dove palette by default. Material 3 dynamic color (Android 12+ Material You) is available in Settings and off until turned on, so the roost palette is what you see on first launch.
   - HTTPS-only (or `http://127.0.0.1` loopback) OpenAI-compatible LLM endpoint, Model ID, and Android Keystore `EncryptedSharedPreferences` (`AES256_GCM` / `AES256_SIV`) secret storage with one-tap **Clear Secrets**.
   - Strict OFF enforcement for Memory Vault & Journal context toggles (blocking both system-prompt injection and local tools when OFF).
   - 4 OFF-by-default phone sensors: Device Status, Coarse Location (`ACCESS_COARSE_LOCATION` only, 2-decimal ~1 km rounding, 10 s timeout), Speech/TTS (1–400 chars), and user-button-only in-memory Camera Snapshot (`<= 1024 px` long side, zero disk writes, never exposed as a model tool) with an interactive CameraX preview & capture screen (`CameraCaptureRoute`) offering live viewfinder, tap-to-focus, flash/lens controls, and in-memory Retake/Attach review.
   - OFF-by-default external tools: Supermemory v5 Cloud Graph (`https://api.supermemory.ai`, pre-configured isolated namespace `sage-7`, `searchMode = "memories"`, `threshold = 0.6`, `rerank = "order"`, `dreaming = "instant"`), Web Search (Free Web direct public HTTPS fetch + DuckDuckGo, OpenRouter `perplexity/sonar`, Perplexity Search API, or Perplexity Agent API), Read-Only GitHub (`listFiles`/`getFile`), and HTTP JSON-RPC MCP (`tools/list`/`tools/call`, HTTPS or `127.0.0.1` only).
   - **Agentic multi-step execution**: configurable 4, 8, 12, or 16 tool rounds per turn (default 12, clamped 4–16) with auto-continue up to 2 nudges; after the configured budget one final round omits `tools`. Discord turns are capped at 4 tool rounds.
   - Optional OFF-by-default ElevenLabs TTS (`https://api.elevenlabs.io`) with optional fallback to Android device TTS.
   - Optional OFF-by-default Discord Bridge (`DiscordBridgeService`, non-exported `dataSync`, `START_NOT_STICKY`, one-tap Stop notification, allowlist + 6-turn bot circuit breaker, reply sanitizer/chunker).
   - **Studio workspace**: user-selected document analysis/Q&A and audio transcription using Firebase AI Logic (`gemini-4-hydrogen`, with `gemini-3.5-flash-lite` fallback), up to 18 MB per file. Uploaded content is sent to Firebase/Google and requires Firebase project configuration.
   - **Background companion**: OFF-by-default push notifications, WorkManager periodic check-ins (15 min–6 h), Always-On `SevenPresenceService` (`dataSync`, 5-minute heartbeat, Android 15 `onTimeout` handoff), Glance home-screen stats widget, and opt-in Resume After Reboot (reschedules WorkManager only).
   - Closed-action-code Diagnostic Log (last 100 entries of `timestamp | action_code | OK/FAIL`, zero content or secrets).

## Restoring a Vault backup

Keep the whole exported folder together. In the Vault, choose **Import JSON** and open `seven-backup-YYYYMMDD-HHmmss.json`. Seven embeds document contents when the JSON fits within 9.5 MiB. For larger backups, select the matching `Obsidian/Documents` folder when prompted. **Skip files** imports the remaining records and leaves existing local copies of the skipped documents alone.

The JSON limit is 10 MiB and each document can be up to 5 MiB. If the text and metadata alone exceed the JSON limit, export stops before writing an unusable backup. Restore checks file sizes and stages documents before applying database changes in one transaction. Matching record IDs and journal dates are updated, and unrelated records are retained.

## Build & Test Steps

```bash
# Build installable debug APK
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Run all JVM unit tests
./gradlew :app:testDebugUnitTest
```

## Permissions Table

| Permission | Type | When Requested | Purpose |
|---|---|---|---|
| `android.permission.INTERNET` | Install-time | On install | User-initiated LLM chat and switch-gated external tools / Discord bridge |
| `android.permission.CAMERA` | Runtime | ONLY when **Camera Snapshot** toggle is turned ON | User-button-triggered in-memory CameraX capture (`<= 1024 px`), never written to disk |
| `android.permission.ACCESS_COARSE_LOCATION` | Runtime | ONLY when **Coarse Location** toggle is turned ON | One-shot coarse fix rounded to 2 decimal places (~1 km), 10 s timeout |
| `android.permission.POST_NOTIFICATIONS` | Runtime (API 33+) | ONLY when **Discord Bridge**, **Push Notifications**, or **Always-On Background** is turned ON | Service/presence status notification with Stop action, remote/check-in notifications |
| `android.permission.FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Install-time | On install | Non-exported `DiscordBridgeService` (`START_NOT_STICKY`) and opt-in `SevenPresenceService` (`dataSync`) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Install-time | On install | Opt-in `SevenBootReceiver`: reschedules WorkManager after reboot/update only when **Resume After Reboot** and Push/Always-On are enabled |
| `android.permission.VIBRATE` | Install-time | On install | Switch-gated (OFF by default) sensory haptic waveforms (`heartbeat`, `nudge`, `spark`) via `HapticFeedbackManager` |

## Dependencies

| Dependency | Version | Purpose |
|---|---|---|
| `androidx.core:core-ktx` | `1.15.0` | Core Android Kotlin extensions |
| `androidx.lifecycle:lifecycle-runtime-ktx`, `runtime-compose`, `viewmodel-compose` | `2.8.7` | Lifecycle-aware Compose state & ViewModel |
| `androidx.activity:activity-compose` | `1.10.0` | Edge-to-edge Activity & Compose host |
| `androidx.compose:compose-bom` (`ui`, `ui-graphics`, `ui-tooling`, `material3`, `material-icons-extended`) | `2025.02.00` | Jetpack Compose UI & Material 3 |
| `androidx.room:room-runtime`, `room-ktx`, `room-compiler` (KSP) | `2.7.1` | On-device SQLite storage for Chat, Memory Vault, and Journals |
| `androidx.security:security-crypto` | `1.1.0-alpha06` | `EncryptedSharedPreferences` backed by Android Keystore |
| `androidx.documentfile:documentfile` | `1.0.1` | Android Storage Access Framework (SAF) folder/file backup & restore |
| `com.squareup.okhttp3:okhttp` | `4.12.0` | Redirect-disabled HTTPS/loopback HTTP client & Discord WebSocket |
| `com.squareup.moshi:moshi`, `moshi-kotlin` | `1.15.2` | JSON serialization for LLM, MCP, Discord, and SAF backups |
| `androidx.camera:camera-core`, `camera2`, `lifecycle`, `view` | `1.4.1` | CameraX `PreviewView` live viewfinder & in-memory `ImageProxy` capture |
| `androidx.navigation:navigation-compose` | `2.8.9` | Jetpack Compose navigation graph & backstack management |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.8.0` | Type-safe `@Serializable` Compose navigation route keys |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.10.1` | Structured asynchronous execution |
| `androidx.work:work-runtime-ktx` | `2.10.0` | Periodic background check-ins and boot rescheduling |
| `androidx.glance:glance-appwidget`, `glance-material3` | `1.1.1` | Home-screen Seven stats widget |
| `com.google.firebase:firebase-bom` (`firebase-ai`, `firebase-messaging`, `firebase-appcheck-recaptcha`, `firebase-appcheck-debug`) | `35.2.0` | Gemini document/audio Studio features, opt-in FCM push, and App Check |
| `junit:junit` (test) | `4.13.2` | JVM unit testing |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` (test) | `1.10.1` | Coroutine unit testing |

Firebase AI Logic, Firebase Messaging, and Firebase App Check are included; the Google Services Gradle plugin is applied only when `google-services.json` is present. LLM chat still uses the user-configured OpenAI-compatible endpoint, while Firebase supports user-initiated Studio document/audio analysis and opt-in push notifications. Excluded by design: Retrofit, Accompanist, HTTP logging interceptors, Discord SDKs, ads, analytics, crash reporting, and WebView.

## What This App Cannot Do

- Cannot read SMS, call logs, contacts, email, calendar, clipboard, or other apps' content.
- Cannot use Accessibility services, screen capture, background audio/video recording, `RECORD_AUDIO`, or `ACCESS_FINE_LOCATION` / background location.
- Cannot scan Bluetooth or Wi-Fi or install packages. It does not auto-start without the user enabling **Resume After Reboot** together with Push Notifications or Always-On Background; `SevenBootReceiver` only reschedules WorkManager and never starts a foreground service from `BOOT_COMPLETED`.
- Cannot follow HTTP/SSL redirects (`followRedirects(false)`, `followSslRedirects(false)`) or connect over cleartext HTTP to any host other than `127.0.0.1`. When Web Search is explicitly enabled in Free Web mode, it can fetch arbitrary public HTTPS hosts and query DuckDuckGo; other providers contact only their configured/documented endpoints (OpenRouter, Perplexity, Supermemory, GitHub, MCP, Discord, ElevenLabs, and Firebase AI/Messaging).
- Cannot upload memories to GitHub or expose the camera as an LLM tool. It never contacts Supermemory while Supermemory is OFF; when explicitly enabled with a user-supplied API key it queries/saves to `https://api.supermemory.ai/ns/{namespace}` (default `sage-7`).
- Cannot log user chat messages, memories, journals, Discord messages/usernames, sensor readings, coordinates, images, or API keys via the closed-code diagnostic log.
- App settings, API keys, PATs, and tokens never use plaintext `SharedPreferences` and Android Auto Backup is disabled (`android:allowBackup="false"`). Debug builds only: a `FIREBASE_APPCHECK_DEBUG_TOKEN` launch Intent extra is persisted by Firebase's debug App Check provider in its own SharedPreferences.
- Does not persist or transmit the FCM registration token to a server; it only records whether Firebase generated one.

## Recent Changes

### 2026-12-16 — Security Hardening & Documentation Sync
- **Files changed:**
  - `app/src/main/java/com/seven/companion/network/HttpResponseBounds.kt` *(new)*
  - `app/src/main/java/com/seven/companion/network/ExternalToolClients.kt`
  - `app/src/main/java/com/seven/companion/network/LlmChatClient.kt`
  - `app/src/main/java/com/seven/companion/network/PiperTtsClient.kt`
  - `app/src/main/java/com/seven/companion/network/ToolCallingOrchestrator.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/SettingsScreen.kt`
  - `app/src/test/java/com/seven/companion/WebSearchProvidersTest.kt`
  - `README.md`
  - `GOOGLE_AI_STUDIO_INSTRUCTIONS.md`
- **What changed:**
  - OpenRouter Web Search now only accepts an `sk-or-` override key or reuses the saved LLM key when the configured LLM endpoint is `https://openrouter.ai`; non-OpenRouter provider credentials are never sent to OpenRouter.
  - API/LLM/Piper JSON response reads are bounded to 2 MiB, failing cleanly instead of allocating unbounded response bodies.
  - Removed the unused `MAX_TOOL_ROUNDS = 4` constant and documented the actual configurable 4–16 round budget (default 12) with the forced final no-tools round; Discord remains capped at 4 rounds.
  - Reconciled README and AI Studio instructions with current Firebase/background/Web Search/Supermemory behavior, permissions, and dependencies.
- **Permissions added/removed:** none.
- **Dependencies added/removed:** none.
- **Security, network, storage, or logging changes:** prevents cross-provider API key leakage; caps structured HTTP response bodies; docs now accurately disclose existing outbound hosts and Firebase/debug token behavior.

### 2026-12-13 — Persistent SAF Document Uploads (Text, PDF, Image, Audio, Video) + External SAF Backup
- **Files changed:**
  - `app/src/main/java/com/seven/companion/security/DiagnosticLog.kt`
  - `app/src/main/java/com/seven/companion/data/Entities.kt`
  - `app/src/main/java/com/seven/companion/data/Daos.kt`
  - `app/src/main/java/com/seven/companion/data/SevenDatabase.kt` (`version = 3`, explicit `MIGRATION_2_3`)
  - `app/src/main/java/com/seven/companion/data/DocumentStorageManager.kt` *(new)*
  - `app/src/main/java/com/seven/companion/data/BackupSerializer.kt`
  - `app/src/main/java/com/seven/companion/data/SevenRepository.kt`
  - `app/src/main/java/com/seven/companion/data/SafBackupManager.kt`
  - `app/src/main/java/com/seven/companion/SevenApplication.kt`
  - `app/src/main/java/com/seven/companion/network/ToolCallingOrchestrator.kt`
  - `app/src/main/java/com/seven/companion/network/SevenToolExecutionBackend.kt`
  - `app/src/main/java/com/seven/companion/ui/SevenViewModel.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/MemoryVaultScreen.kt`
  - `app/src/test/java/com/seven/companion/DocumentBackupTest.kt` *(new)*
  - `README.md`
- **What changed:**
  - Added persistent user-picked document uploads (text, Markdown, PDF, images, audio, video, general files — up to 5 MB each via Android SAF `ACTION_OPEN_DOCUMENT`) stored locally in Room (`documents` table) + app-private `filesDir/documents/`, while keeping **Camera** strictly RAM-only and **Location/sensors** strictly transient.
  - Included uploaded documents in **SAF Export/Import** with files mirrored under `Obsidian/Documents/`, a `Documents Index.md`, and embedded Base64 data when the JSON size allows.
  - Added a **Memories | Documents** switcher in Vault with upload, notes/tags editing, **Attach to Chat** (attaches downscaled `<= 1024 px` JPEG for images or text excerpt for text/PDF/audio), and delete, plus `document_list` / `document_read` tools gated on `includeMemoryContext`.
- **Permissions added/removed:** none (uses Android SAF `ACTION_OPEN_DOCUMENT`).
- **Dependencies added/removed:** none (uses Android SDK `BitmapFactory`, `PdfRenderer`, `MediaMetadataRetriever`, `DocumentFile`).
- **Security, network, storage, or logging changes:** Explicit non-destructive Room `MIGRATION_2_3`; 5 MB bounded streaming copy; path-validated storage names; closed diagnostic codes (`DOCUMENT_SAVE`, `DOCUMENT_DELETE`, `TOOL_DOCUMENT_LIST`, `TOOL_DOCUMENT_READ`) with zero filenames or file bytes logged.

### 2026-12-13 — Opt-In Supermemory v5 Cloud Graph (`sage-7`)
- **Files changed:**
  - `app/src/main/java/com/seven/companion/security/DiagnosticLog.kt`
  - `app/src/main/java/com/seven/companion/security/EndpointValidator.kt`
  - `app/src/main/java/com/seven/companion/security/EncryptedSettingsManager.kt`
  - `app/src/main/java/com/seven/companion/network/ExternalToolClients.kt`
  - `app/src/main/java/com/seven/companion/network/ToolCallingOrchestrator.kt`
  - `app/src/main/java/com/seven/companion/network/SevenToolExecutionBackend.kt`
  - `app/src/main/java/com/seven/companion/ui/SevenViewModel.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/SettingsScreen.kt`
  - `app/src/test/java/com/seven/companion/SupermemoryConfigTest.kt` *(new)*
  - `app/src/test/java/com/seven/companion/EncryptedSettingsManagerTest.kt`
  - `app/src/test/java/com/seven/companion/ToolCallingOrchestratorTest.kt`
  - `README.md`
- **What changed:**
  - Added an opt-in, **OFF-by-default** Supermemory v5 client pre-configured for Seven's isolated `sage-7` namespace at `https://api.supermemory.ai/ns/{namespace}/search` (`searchMode = "memories"`, `threshold = 0.6`, `rerank = "order"`, `rewriteQuery = false`) and `/document` (`dreaming = "instant"`).
  - When toggled ON with the user's own `sm_...` API key in Settings → External Tools, provides both fail-soft top-5 context recall on chat turns (when `includeMemoryContext` is ON) and `supermemory_search` / `supermemory_save` tools.
  - Added `sm_...` key redaction, `TOOL_SUPERMEMORY_SEARCH` / `TOOL_SUPERMEMORY_SAVE` closed diagnostic codes, `clearSupermemoryApiKey()`, and inclusion in `clearSecrets()`.
- **Permissions added/removed:** none.
- **Dependencies added/removed:** none (reuses existing redirect-disabled OkHttp, Moshi, and `EncryptedSharedPreferences`).
- **Security, network, storage, or logging changes:** HTTPS-only host allowlist (`https://api.supermemory.ai`), redirects disabled, zero logging interceptors, key encrypted in Android Keystore, OFF by default (zero outbound requests unless explicitly enabled).

### 2026-12-12 — Avatar Polish & Permissions Table Sync
- **Files changed (cosmetic + docs):**
  - `app/src/main/java/com/seven/companion/ui/avatar/ChatAvatarCanvas.kt`
  - `app/src/main/java/com/seven/companion/ui/components/PigeonVisuals.kt`
  - `app/src/main/java/com/seven/companion/ui/avatar/AvatarCustomizerDialog.kt`
  - `README.md`
- **What changed:**
  - Brought over the cosmetic portrait depth & form facets (`ChatAvatarCanvas.kt`: lip volume, cheek rim light, nose highlight, side hair strands, braided-crown beads, rotating sweep bezel, orbiting thinking sparks, crystal/star facets, orb catchlight, hex spokes) and rock-dove crest eye glint + feather speckle (`PigeonVisuals.kt`).
  - Upgraded `AvatarCustomizerDialog.kt` with gradient circle palette swatches, a one-tap **Reset** button, and a **Still | Thinking** live preview toggle (preserving the Resonance Halo and Phi slider).
  - Documented `android.permission.VIBRATE` in the Permissions Table above to match `AndroidManifest.xml`.
- **Permissions added/removed:** none (`VIBRATE` was already declared in `AndroidManifest.xml`; now documented in README).
- **Dependencies added/removed:** none.
- **Security, network, storage, or logging changes:** none (strictly cosmetic UI + README sync).

### 2026-12-12 — Chat, Discord, fallback, and roost UI fixes
- Failed chat sends keep the draft, drop the unanswered user row, and no longer start until an API key is present. The message list stays put while you are reading older history, and scrolls the in-flight indicator into view when you are already at the bottom.
- The Discord bridge reconnects after socket loss, gateway reconnect (opcode 7), and invalid session (opcode 9), resumes when Discord allows it, and does not start when notification permission is denied or the owner id is blank.
- Empty model replies walk the fallback chain. HTTP 400 walks the chain only when the request included tools or an image, so a text model can give way to the vision fallback. Tool diagnostics are recorded after the tool returns.
- Memory and journal tool search treats `%` and `_` as literals. Journal and dream-log dates must be real calendar days. Dynamic color defaults to off. Chat actions sit in one menu, cards clamp long text, and the memory mesh radar follows pan and zoom.
- **Permissions added/removed:** none.
- **Dependencies added/removed:** none.
- **Security, network, storage, or logging changes:** Discord reconnect stays on the existing gateway hosts; diagnostic success for local memory and journal tools is recorded after execution; the keyboard inset is owned by Compose (`adjustNothing`) so the composer is padded once.

### 2026-12-11 — Built-In Google Gemma Automatic Model Fallback Chain
- **Files changed:**
  - `app/src/main/java/com/seven/companion/network/ModelFallbackRouter.kt` *(new)*
  - `app/src/main/java/com/seven/companion/network/LlmChatClient.kt`
  - `app/src/main/java/com/seven/companion/security/EncryptedSettingsManager.kt`
  - `app/src/main/java/com/seven/companion/network/ToolCallingOrchestrator.kt`
  - `app/src/main/java/com/seven/companion/ui/SevenViewModel.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/SettingsScreen.kt`
  - `app/src/test/java/com/seven/companion/ModelFallbackRouterTest.kt` *(new)*
  - `README.md`
- **What changed:**
  - Replaced the placeholder default model with Seven's lineage default primary (`google/gemma-4-31b-it:free`) and built-in automatic fallback chain (`google/gemma-4-26b-a4b-it:free` → `google/gemma-4-31b-it` → `nvidia/nemotron-3.5-super-vl:free`).
  - `OpenAiCompatibleLlmClient` now reports non-2xx HTTP status codes via `LlmHttpException`, and `ToolCallingOrchestrator` walks primary → fallbacks automatically on `402`, `404`, `408`, `429`, `5xx`, network `IOException`, or malformed/empty provider replies while stopping immediately on `401`/`403` auth errors or invalid endpoint arguments.
  - Added an editable multi-line **Fallback Models** field and a one-tap **Reset to Google Gemma fallback chain** button in Settings, persisted via `EncryptedSharedPreferences`.
  - Added JVM unit tests in `ModelFallbackRouterTest.kt`.
- **Permissions added/removed:** none.
- **Dependencies added/removed:** none.
- **Security, network, storage, or logging changes:** `OpenAiCompatibleLlmClient` preserves strict HTTPS/loopback validation, redirect blocking, and zero logging interceptors; fallback model list is persisted alongside `llm_model` in `EncryptedSharedPreferences`.

### 2026-12-11 — Cosmetic Pigeon ("Iridescent Rock Dove / Moonlit Roost") UI Redesign
- **Files changed (cosmetic only):**
  - `app/src/main/java/com/seven/companion/ui/theme/Theme.kt`
  - `app/src/main/java/com/seven/companion/ui/components/PigeonVisuals.kt` *(new)*
  - `app/src/main/java/com/seven/companion/ui/navigation/SevenMainScaffold.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/ChatScreen.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/MemoryVaultScreen.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/JournalScreen.kt`
  - `app/src/main/java/com/seven/companion/ui/screens/SettingsScreen.kt`
  - `README.md`
- **What changed:**
  - Replaced the cyber-obsidian neon cyan/grid look with a bespoke **Iridescent Rock Dove / Moonlit Roost** visual identity: twilight slate surfaces, iridescent pigeon-neck teal (`#4FD1C5`) + plum (`#C68BFF`) + warm dusk gold (`#F4C57A`), and softer wing-curved rounded shapes.
  - Added pure Jetpack Compose Canvas visuals in `PigeonVisuals.kt`: `PigeonCrestEmblem` (sculpted rock-dove profile with shimmering teal-to-plum collar, twin dark wing-bars, and amber eye glint), `PigeonRoostBackdrop` (moonlit zenith glow, quiet resting rooftop pigeon silhouettes, and 5 slow drifting translucent feathers), and `FeatherDivider`.
  - Applied the backdrop, crest emblem, iridescent hairlines, pill composer, and asymmetric wing-curved chat bubbles across Chat, Memory Vault, Journal, Settings, and the bottom navigation bar.
- **Permissions added/removed:** none.
- **Dependencies added/removed:** none.
- **Security, network, storage, or logging changes:** none (strictly cosmetic UI).
