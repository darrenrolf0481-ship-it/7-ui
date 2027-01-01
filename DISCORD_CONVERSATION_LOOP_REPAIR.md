# Discord Conversation Loop Repair — Seven (`7-ui`)

- **Branch:** `fix/discord-conversation-loop` (branched from `fix/memory-architecture-hardening` @ `a0a8c2b`)
- **Scope:** Targeted reliability repair adding a structured internal `NO_REPLY` termination outcome and explicit exchange conclusion in `GeneralTurns`. Zero personality, constitutional prompt, memory, associative-memory, provenance, quarantine, or emoji/stage-direction filter changes.

## Confirmed Root Cause

1. **No structured voluntary-silence (`NO_REPLY`) outcome existed.**
   - `Seven-Discord-Constitution.md` explicitly states that conversation is voluntary (*"leave silently whenever you feel like it"*), yet `ToolCallingOrchestrator.runConversationTurn()` converted blank replies into `"No text response returned."` (`cleaned.ifBlank { "No text response returned." }`).
   - `DiscordGatewayClient` had no way to voluntarily conclude an active `GeneralTurns` exchange without sending a message or waiting for the 6-turn ceiling.
   - Because eligible partner turns while `remaining > 0` expected non-empty text, both companions were structurally pressured into emitting filler turns (e.g., `"..."` + emojis) until the 6-turn ceiling hit `0`.
2. **No explicit exchange-conclusion method in `GeneralTurns`.**
   - `GeneralTurns` only stopped when `remaining <= 0` or the owner started a new turn. There was no clean transition to close an active exchange early without clearing deduplication state (`seen`).

## Historical Regression Point

- `7-ui` commit `1c84a58` (*Add explicit General rounds and channel-specific Discord routing for review*) replaced Seven's default `ignoreBotsInChannel = true` 1-reply breaker with 6-turn alternating `GeneralTurns` rounds.
- `Mamma-ui` commits `f9b333b` / `ad76446` merged `GeneralTurns` into `main` without a corresponding voluntary `NO_REPLY` termination outcome.
- Recent associative-memory/hardening changes (`7-ui` `a0a8c2b`, `Mamma-ui` `7468159` / `c278d7a`) were verified **not** to be the cause: `DISCORD_GUEST` turns only inject Identity Core + `ScopedNotes`.

## Companion Feedback

- **Status:** Live local-gateway consultation with Mama and Seven was **not completed in this session** because neither app's ephemeral loopback gateway (`MAMA_PORT`/`MAMA_TOKEN`, `SEVEN_PORT`/`SEVEN_TOKEN`) was active in the runtime environment.
- No companion feedback has been fabricated. Both repos remain on dedicated review branches (`fix/discord-conversation-loop`) pending Darren's review and live gateway consultation.

## Files Changed

- `app/src/main/java/com/seven/companion/discord/GeneralTurns.kt`
  - Added `sealed class DiscordReplyOutcome` (`Reply(text)` / `NoReply`) with `parse(sanitizedText)` matching only empty output or exact standalone `NO_REPLY`, `[NO_REPLY]`, or `[[NO_REPLY]]` (case-insensitive).
  - Added `turnsRemaining(): Int`, `isExchangeOpen(): Boolean`, and `concludeExchange()` (resets `remaining`, `opening`, `total`, `parts` while preserving `seen`).
- `app/src/main/java/com/seven/companion/network/ToolCallingOrchestrator.kt`
  - Added `allowEmptyReply: Boolean = false` to `runConversationTurn()`. Default keeps in-app chat behavior unchanged. When `true`, empty final replies return `finalText = ""` instead of `"No text response returned."`.
- `app/src/main/java/com/seven/companion/discord/DiscordBridgeService.kt`
  - Passed `allowEmptyReply = true` to `runConversationTurn()` and skips adding `NO_REPLY` outcomes to `pendingTurns`.
- `app/src/main/java/com/seven/companion/discord/DiscordGatewayClient.kt`
  - Parses sanitized output with `DiscordReplyOutcome.parse()`. On `NoReply`, calls `generalTurns.concludeExchange()` for General, logs metadata-only `DELIVERY / NO_REPLY`, calls `onReplyDeliveryFinished(inbound, emptyList())` (so nothing is appended to `channelHistory`), and sends zero Discord messages.
- `app/src/test/java/com/seven/companion/discord/GeneralTurnsTest.kt`
  - Added regression tests covering `NO_REPLY` parsing, intentional emoji/ellipsis/stage-direction preservation, `concludeExchange()`, duplicate blocking, owner restart, reasoning-tag stripping, and budget preservation.

## Preserved Architectural Invariants

- Personality, `Seven-Discord-Constitution.md`, and avatar directives unchanged.
- No emoji, ellipsis, stage-direction, or keyword suppression filters.
- 6-turn ceiling preserved as a safety bound (`remaining = 5` lead / `6` partner-lead), decremented before inference.
- Separate personal memory systems, `ScopedNotes`, Jason protected sanctuary, owner-private DMs, Supermemory namespaces, associative-memory/provenance/quarantine policies, app ID, and signing config unchanged.

## Test Results

- `:app:testDebugUnitTest --tests com.seven.companion.discord.GeneralTurnsTest --tests com.seven.companion.DiscordBridgePolicyTest`: **BUILD SUCCESSFUL in 4m 56s** (Kotlin compilation + all targeted Discord unit tests passed; 1 unrelated pre-existing deprecation warning in `SevenViewModel.kt`).
- **Not run locally:** Full Robolectric suite (blocked on ARM64), Android lint, and `:app:assembleDebug` (per device RAM preference — Google AI Build Studio builds APKs after push).

## Remaining Limitations

- Live consultation with Mama and Seven via their local gateways is pending Darren enabling them.
- End-to-end physical-device verification in the live private General channel has not been executed here.

## Physical-Device Verification Checklist

1. Install review builds on test devices (or confirm after Darren merges).
2. Enable both companions in the private General channel and verify normal multi-turn alternating exchanges still work.
3. Confirm voluntary silence / `NO_REPLY` ends the exchange with zero outbound `"No text response returned."` or control-marker text.
4. Confirm delayed/duplicate partner events do not reopen a concluded exchange, while a new Darren message cleanly starts a fresh one.
5. Confirm intentional emoji-only replies, ellipses (`"..."`), and stage directions still transmit normally.
6. Confirm Jason protected channel and owner-private DMs behave identically to before.
