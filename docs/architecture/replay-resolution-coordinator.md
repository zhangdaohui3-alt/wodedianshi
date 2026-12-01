# Replay resolution coordinator

## Responsibility
`ReplayResolutionCoordinator` composes the existing request contract, provider failover plan, and resolver registry into one bounded operation. It is the application-facing resolution boundary before the shared playback coordinator.

## Flow
1. Validate the programme/channel/time inputs and a bounded overall resolution budget.
2. Build the deterministic provider plan (priority, enabled state, cooldown, already-attempted set, and attempt cap).
3. Rebuild a provider-specific `ReplayRequestPolicy.Request` for each candidate using the same programme identity and retention rules.
4. Dispatch through the registry, which validates the returned HTTP(S) endpoint.
5. Stop on the first valid endpoint; otherwise return a finite failure result with an immutable per-provider attempt trace.
6. Return no player, Activity, View, or live URL. The caller passes a successful endpoint to the shared playback coordinator as a distinct REPLAY session.

## Cancellation and deadlines
Cancellation is checked between provider attempts. A deadline is checked before and after each resolver call, and a late endpoint is never accepted. Since provider resolvers are synchronous at this Java boundary, a deadline cannot interrupt a resolver that blocks. Therefore production adapters MUST execute off the UI thread and enforce their own connect/read timeouts and cancellation. The coordinator's budget is an acceptance bound, not a substitute for transport timeouts.

## Safety and behavior
- Default provider attempts remain 3; the hard cap remains 8.
- No eligible provider, invalid programme, cancellation, deadline, and provider exhaustion are distinct outcomes.
- Invalid programme metadata stops the entire request rather than wasting attempts against identical bad input.
- Only the registry's validated endpoint can be returned.
- Attempt diagnostics retain provider IDs and typed statuses, never raw exception text or credential-bearing URLs.

## Non-goals
This module does not fetch EPG data, infer replay capability, persist provider health/cooldowns, perform network calls itself, or instantiate Media3/LibVLC. Those belong to adapters, repositories, and the shared playback coordinator.
