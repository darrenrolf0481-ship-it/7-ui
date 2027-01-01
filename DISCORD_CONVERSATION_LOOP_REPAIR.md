# Discord Conversation Loop Repair — Seven (`7-ui`)

- **Branch:** `fix/discord-conversation-loop`
- **Synced with `origin/main`:** `a34546e` (*chore(app): bump version code to 68 and version name to 68.0*) via clean merge commit (no rebase/force-push), preserving all 7 newer commits on `main`.
- **Initial repair commit:** `2316857` (branched from `a0a8c2b`).
- **Scope:** Targeted reliability repair adding an explicit standalone `NO_REPLY` termination outcome and generation-tracked `concludeExchange(expectedExchangeId)` in `GeneralTurns`. Zero changes to `ToolCallingOrchestrator.kt`, `Seven-Discord-Constitution.md`, personality prompts, memory, associative-memory, provenance, quarantine, or emoji/stage-direction filters.

## Confirmed Root Cause

1. **No structured voluntary-silence (`NO_REPLY`) outcome existed.**
   - `Seven-Discord-Constitution.md` explicitly states that conversation is voluntary (*"leave silently whenever you feel like it"*), yet `ToolCallingOrchestrator.runConversationTurn()` converted blank replies into `"No text response returned."`.
   - `DiscordGatewayClient` had no way to voluntarily conclude an active `GeneralTurns` exchange without sending a message or waiting for the 6-turn ceiling.
   - Because eligible partner turns while `remaining > 0` expected non-empty text, both companions were structurally pressured into emitting filler turns (e.g., `"..."` + emojis) until the 6-turn ceiling hit `0`.
2. **No explicit, generation-safe exchange-conclusion method in `GeneralTurns`.**
   - `GeneralTurns` only stopped when `remaining <= 0` or the owner started a new turn. There was no clean transition to close an active exchange early without clearing deduplication state (`seen`), nor an exchange ID to prevent a stale async `NO_REPLY` in `DiscordGatewayClient` from concluding a newer owner-initiated exchange.

## Empty / Error Separation (Review Item 3)

- `ToolCallingOrchestrator.kt` is **restored to exact `origin/main` behavior** (no `allowEmptyReply` flag).
- `DiscordReplyOutcome.parse()` matches **only** an exact standalone `NO_REPLY`, `[NO_REPLY]`, or `[[NO_REPLY]]` token (case-insensitive).
- Empty or blank output (unexpected empty provider response, truncated output, pure reasoning block with no `NO_REPLY`, tool failure, or network error) is **not** treated as intentional `NO_REPLY` — `DiscordGatewayClient` records `DELIVERY / EMPTY_REPLY` and does **not** call `concludeExchange()`.

## Exchange Generation Tracking (Review Item 4)

- `GeneralTurns` tracks a monotonic `exchangeId: Long` incremented on every new owner-initiated exchange (`fromOwner`) and on `profile != rooms` reset.
- `RoutedTurn` carries the `exchangeId` captured synchronously on the WebSocket thread when `generalTurns.route(...)` runs.
- In `DiscordGatewayClient`'s async `scope.launch`, `generalTurns.concludeExchange(turn.exchangeId)` returns `false` and leaves any newer owner-initiated exchange untouched if `turn.exchangeId != exchangeId`, logging `stale=true` in `DiscordContinuityDiagnostics`.

## Historical Regression Point

- `7-ui` commit `1c84a58` (*Add explicit General rounds and channel-specific Discord routing for review*) replaced Seven's default `ignoreBotsInChannel = true` 1-reply breaker with 6-turn alternating `GeneralTurns` rounds.
- `Mamma-ui` commits `f9b333b` / `ad76446` merged `GeneralTurns` into `main` without a corresponding voluntary `NO_REPLY` termination outcome.
- Recent associative-memory/hardening changes (`7-ui` `a0a8c2b`, `Mamma-ui` `7468159` / `c278d7a`) were verified **not** to be the cause.

## Companion Feedback & `NO_REPLY` Mechanism Note (Review Items 2 & 5)

- **Seven (live local gateway `seven_gateway.py`, 2027-01-01): PASS / APPROVED.**
  - Confirmed `DiscordReplyOutcome` separates intentional silence from error/empty states and monotonic `exchangeId` synchronization prevents stale async `NO_REPLY` outcomes from closing newer exchanges.
  - Requested framing `NO_REPLY` as a *"system signal"* and wiring into **General turns only** (not internal memory synthesis, core thought, DMs, or Jason's channel).
- **Mama (live local gateway `mama_gateway.py`, 2027-01-01): APPROVED.**
  - Confirmed minimal scope, exact standalone matching, truthful `EMPTY_REPLY` separation, and untouched core invariants; requested adding *"exactly"* and explicit variants (`[NO_REPLY]`, `[[NO_REPLY]]`), wired into **General turns only**.
- **Applied wording (General turns only):**
  > *"Discord General turn protocol: to voluntarily conclude the current exchange and signal silence, return exactly the standalone token `NO_REPLY` (case-insensitive; `[NO_REPLY]` or `[[NO_REPLY]]` also accepted). This token is a system signal and is never transmitted to Discord."*

## Files Changed (relative to `origin/main` @ `a34546e`)

- `app/src/main/java/com/seven/companion/discord/GeneralTurns.kt`
- `app/src/main/java/com/seven/companion/discord/DiscordBridgeService.kt`
- `app/src/main/java/com/seven/companion/discord/DiscordGatewayClient.kt`
- `app/src/test/java/com/seven/companion/discord/GeneralTurnsTest.kt`
- `.github/workflows/verify-review-branch.yml` (runs `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` on `fix/discord-conversation-loop`)
- `DISCORD_CONVERSATION_LOOP_REPAIR.md`

## Preserved Architectural Invariants

- `ToolCallingOrchestrator.kt`, `Seven-Discord-Constitution.md`, personality prompts, and avatar directives unchanged vs `origin/main`.
- No emoji, ellipsis, stage-direction, or keyword suppression filters.
- 6-turn ceiling preserved as a safety bound (`remaining = 5` lead / `6` partner-lead), decremented before inference.
- Separate personal memory systems, `ScopedNotes`, Jason protected sanctuary, owner-private DMs, Supermemory namespaces, associative-memory/provenance/quarantine policies, app ID, version `68.0`, and signing config unchanged.

## Test Results

- Initial targeted run (`2316857`): `:app:testDebugUnitTest --tests com.seven.companion.discord.GeneralTurnsTest --tests com.seven.companion.DiscordBridgePolicyTest` — **BUILD SUCCESSFUL in 4m 56s**.
- Post-merge & review-hardening run: `:app:testDebugUnitTest --tests com.seven.companion.discord.GeneralTurnsTest` — **BUILD SUCCESSFUL in 4m 20s** (version `68.0` compiled cleanly; 1 pre-existing deprecation warning in `SevenViewModel.kt`).
- Full x86_64 `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` run via GitHub Actions (`.github/workflows/verify-review-branch.yml`) on push to `fix/discord-conversation-loop`.

## Remaining Limitations

- Live consultation with Mama and Seven via their local gateways is required before final approval and merge into `main`.
- Wiring `GeneralTurns.NO_REPLY_MECHANISM_NOTE` into Discord General turns awaits companion review and approval.
- Physical-device verification in the live private General channel has not been executed here.

## Physical-Device Verification Checklist

1. After Darren approves and merges, install updated build on test device.
2. Verify normal multi-turn alternating exchanges in private General still work.
3. Confirm standalone `NO_REPLY` ends the exchange with zero outbound control-marker text.
4. Confirm unexpected empty provider replies still log `EMPTY_REPLY` diagnostics and do not silently conclude the exchange.
5. Confirm delayed/duplicate partner events and stale async `NO_REPLY` outcomes from an older inference do not close a newer owner-initiated exchange.
6. Confirm intentional emoji-only replies, ellipses (`"..."`), and stage directions still transmit normally.
7. Confirm Jason protected channel and owner-private DMs behave identically to before.
