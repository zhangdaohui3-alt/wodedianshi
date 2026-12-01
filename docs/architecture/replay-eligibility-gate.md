# Replay eligibility gate

This integration stage joins three previously independent foundations:
normalized EPG programme rows, explicit per-channel/provider replay capability,
and the retention-clipped replay window.

A programme becomes eligible only when:
- its stable channel ID matches the explicit capability channel ID;
- capability is enabled and has provider, resolver and positive retention metadata;
- the EPG row carries a provider programme ID (no title/time-derived guess);
- the programme overlaps the channel's declared retention window.

The output retains provider ID and resolver ID separately, original programme
bounds, and the clipped replay bounds. It does not claim a URL exists and does
not start playback. The next integration stage consumes a collection of these
provider-specific eligibility results, applies the bounded failover plan, then
hands a validated endpoint to the shared REPLAY playback session.
