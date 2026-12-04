# MyTV 4.0: TVBox-style VOD entry migration

## Product decision

The self-built VOD movie catalogue is no longer a 4.0 product goal. Do not expand or populate the current small catalogue, and do not present metadata-only records as playable films.

Keep one TVBox-style **影视入口**. Live television and live movie channels remain separate first-class features and must not be folded into VOD.

## Target behavior

- One entry point for user-configured, compatible content-source APIs.
- Source configuration is user-controlled, editable, removable, and stored separately from live M3U channel lists.
- Search and category results are aggregated across configured sources, deduplicated by stable media identity, and retain source provenance.
- A result is playable only when a configured source supplies a usable playback route and the route passes the app's playback checks.
- Multiple routes for one title are alternatives, not duplicate titles. Select/fail over among routes without bypassing provider authentication, subscription, DRM, or access controls.
- Reuse the existing Media3 primary / LibVLC fallback playback lifecycle; do not create a second independent decoder owner.
- TV remote/D-pad navigation and Android 9 are baseline compatibility requirements.

## Migration sequence

1. **Entry replacement:** route the current 点播 entry to a dedicated TVBox-style source manager; stop expanding the legacy self-built movie catalogue.
2. **Source contract:** define and test a bounded adapter for compatible source configuration/API responses. Keep source URL, provider identity, category, media identity, and playback route separate.
3. **Search and aggregation:** fan out queries with deadlines/cancellation, merge duplicate titles, preserve route alternatives, and cache only complete successful snapshots.
4. **Playback handoff:** pass selected route through the existing playback session authority and health/failover pipeline.
5. **Legacy cleanup:** after the new path is connected and verified, remove unused Commons/CCTV VOD discovery, movie-only metadata/catalogue UI, and the obsolete commercial-platform directory. Do not delete shared playback, live-TV, or reusable source-health code.

## Safety and correctness gates

- A public URL is not proof of redistribution or aggregation permission. Only use sources and routes the user is entitled to access and that may lawfully be integrated.
- Never bypass paywalls, account checks, DRM, regional controls, or provider restrictions.
- Do not count a source config, metadata result, poster, trailer, or webpage as a playable feature film.
- Distinguish discovered, parsed, route-resolved, payload-validated, and sustained-playback-verified states.
- No real-device test or successful APK build may be claimed unless actually performed.

## Current implementation facts

At the time of this decision, `MainActivity` still routes the 点播 category to the legacy `vodDialog()`. Settings also expose both an official-platform directory and a separate global VOD catalogue. `OfficialMovieNavigation` contains 1905 and commercial subscription-platform links. These are legacy paths; they have **not** yet been removed or replaced by a working TVBox-compatible implementation.

This document records the migration target only. It does not claim that the TVBox entry, source adapter, or playback integration is already implemented.
