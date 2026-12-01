# Replay provider failover plan

The resolver registry chooses the adapter for one provider. This policy independently creates a finite ordered attempt plan so provider failure cannot trigger an endless retry loop.

- Lower numeric priority is attempted first; equal priorities retain configuration order.
- Disabled, cooling-down, already-attempted and duplicate providers are excluded.
- The default attempt budget is 3; caller limits are capped at 8.
- The plan is immutable and deterministic for the same inputs.
- Empty plan means there is no eligible provider; the caller should surface a clear unavailable state rather than silently looping or changing channels.

Cooldown is evaluated against the caller-supplied clock. This policy does not persist health data, perform network calls, or decide whether a resolved stream is playable. A playback coordinator should record outcomes and supply the attempted-provider set on the next planning pass.
