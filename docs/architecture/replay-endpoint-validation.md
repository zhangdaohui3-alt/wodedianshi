# Replay endpoint validation boundary

## Goal

A replay provider adapter may return an endpoint, but playback must not receive an unchecked string. This small pure-Java policy validates the shape of a concrete endpoint without network access.

## Rules

- Only absolute HTTP or HTTPS URLs are accepted.
- A host is mandatory; embedded username/password credentials are rejected.
- Endpoint length is capped at 8,192 characters.
- Input is trimmed; accepted endpoint is preserved otherwise (including query tokens).
- Rejected results expose an empty endpoint so callers cannot accidentally forward invalid input.
- This is syntax validation only; it does not establish reachability, authorization, stream format, or playback success.

## Integration

Provider resolver -> endpoint validation -> replay PlaybackCoordinator session. If rejected, report replay unavailable with a specific diagnostic and preserve the live-session route for one-action return-live. Do not silently fall back to unrelated live content or claim replay is playable before validation and player admission.
