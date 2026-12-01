# Replay capability contract

## Purpose

Replay must be a standard channel capability, not a UI guess or a time-window
feature bolted onto a channel. This pure Java policy defines the explicit
metadata contract before provider adapters or persistence are introduced.

## Contract

- Provider ID, stable channel ID, resolver ID, enabled flag, and retention
  duration must be explicit.
- Unknown or disabled capability is unavailable (fail closed).
- Provider/channel/resolver identifiers are trimmed and blank identifiers are
  rejected.
- Enabled capability requires positive retention and a non-empty resolver ID.
- Capability metadata does not prove that an endpoint exists or is playable.
  Resolver validation remains a separate stage.
- This policy has no Android, database, network, or player dependencies.

## Integration sequence

1. Persist capability metadata alongside provider/channel identity.
2. Use ReplayWindowPolicy to clip a programme to its retention window.
3. Resolver adapter produces a concrete provider request and validates the
   returned media endpoint.
4. PlaybackCoordinator starts a distinct REPLAY session and preserves the live
   route for one-action return-to-live.
5. UI only marks a programme replay-ready after endpoint resolution succeeds.

Unknown provider capability must never be inferred from an EPG programme listing.
