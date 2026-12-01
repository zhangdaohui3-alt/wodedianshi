# Replay request contract

Provider resolver adapters receive a bounded, validated request—not raw channel/programme fields or guessed replay availability.

## Rules
- Provider, stable channel, and programme identity are mandatory and trimmed.
- Programme interval and current time must be valid; future programmes are rejected.
- Retention must be positive. Cutoff is calculated without timestamp addition overflow.
- Requests are clipped to the retention window and current time, and never extend beyond the programme interval.
- Rejected requests expose zero timestamps to prevent accidental dispatch.
- This policy has no network, persistence, or player dependencies.

## Integration
Capability metadata -> ReplayRequestPolicy -> provider adapter -> ReplayEndpointPolicy -> PlaybackCoordinator REPLAY session. Resolver adapters must not substitute a different programme or live URL silently.
