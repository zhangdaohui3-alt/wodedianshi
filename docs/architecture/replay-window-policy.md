# Replay window policy

## Purpose

Replay is a first-class live-TV capability, but programme metadata alone is not
proof that a channel can be replayed. This module deliberately separates
**time eligibility** from **provider capability and endpoint availability**.

## Current stage

ReplayWindowPolicy is a pure, deterministic policy with no Android, database,
network, or player dependency. It resolves the playable portion of a programme
against the channel's declared retention duration:

- completed programmes inside retention are eligible;
- ongoing programmes are clipped at the current time;
- programmes crossing the retention cutoff are clipped to the cutoff;
- programmes fully older than retention are rejected;
- future, malformed, or explicitly unsupported channel windows are rejected.

Intervals are half-open: [startMillis, endMillis).

## Required integration stages

1. **EPG adapter** normalizes provider programme times and stable channel IDs.
2. **Channel replay capability** records whether replay is supported and the
   provider's retention duration; unknown capability must remain unavailable,
   not guessed.
3. **Replay resolver** maps a channel + programme + eligible interval to a
   provider-specific replay request. It must report unsupported or unresolved
   endpoints explicitly.
4. **Playback coordinator** starts a REPLAY session using the existing
   playback engines, isolates replay failures from the live route, and offers
   a deterministic return-to-live action.
5. **UI** exposes programme timeline/date selection only when EPG data exists,
   and marks replay as playable only after the resolver confirms an endpoint.

## Non-goals

This policy does not scrape replay URLs, infer provider support from EPG data,
create a second player, or claim that any channel currently has working replay.
