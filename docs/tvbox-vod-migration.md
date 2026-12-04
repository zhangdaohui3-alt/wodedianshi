# MyTV 4.0: two-feature product scope

## Final product boundary

The user has explicitly narrowed the product to exactly two user-facing functions:

1. **直播** — live television, including live movie channels as a live-TV category.
2. **TVBox 式影视入口** — one unified on-demand entry based on compatible, user-configured content sources.

Everything else as a standalone product feature is out of scope and should be removed from the 4.0 user experience and, after dependency checks, from the codebase.

This supersedes earlier plans for a self-built VOD catalogue, metadata movie browser, official-platform directory, and separate global movie catalogue.

## Keep

- Live channel browsing, search, categories, favorites, channel lists/import/export, and live playback.
- Live movie channels, within the live channel model.
- One TVBox-style VOD entry: compatible source configuration, source list management, search, category browsing supplied by sources, result aggregation/deduplication, route selection, and playback.
- Shared playback infrastructure required by both retained functions: Media3/ExoPlayer primary, LibVLC fallback, single decoder ownership, playback session authority, release barriers, health monitoring, bounded recovery, and source failover.
- Shared platform plumbing required for reliability: networking, persistence, background scheduling, logging, crash protection, and Android 9 / D-pad compatibility.
- Only minimal settings necessary to configure the two retained functions and maintain playback reliability.

## Remove from product scope

- Self-built movie/series catalogue and its curated movie categories.
- Metadata-only movie discovery, poster catalogues, movie recommendation shelves, and legacy Commons/CCTV VOD harvesting.
- Separate official streaming-platform navigation and commercial platform shortcut pages, including 1905.
- Standalone “global genuine movie VOD” catalogue.
- Any other independent entertainment, content, or navigation module unrelated to live TV or the TVBox-style entry.
- Redundant settings, menus, screens, background jobs, dependencies, and storage that exist only for removed features.

Do not remove a shared library or infrastructure component merely because it is used by a removed screen. First prove by call-graph/reference search that it is not needed by live TV, the TVBox entry, or shared playback.

## TVBox-style entry contract

- A single visible entry called **影视入口** (or **TVBox** if the UI needs the explicit name).
- Source configuration is distinct from live M3U channel lists.
- Support only documented/compatible source formats and APIs; source configuration is user-controlled.
- Search and categories are driven by configured sources, not hard-coded empty movie genres.
- Aggregate across configured sources, deduplicate titles, preserve provider provenance and multiple legitimate playback routes.
- Validate route resolution and playback payload; do not show metadata-only or trailer-only records as playable.
- Reuse the existing playback coordinator and Media3/LibVLC ownership model; never create a parallel player lifecycle.
- Do not bypass subscriptions, login, DRM, geo-controls, or provider restrictions. Publicly reachable does not automatically mean authorized for integration.

## Migration / deletion order

1. Map all current top-level navigation, settings, screens, jobs, storage, and dependencies into **keep / remove / shared** groups.
2. Build the TVBox source adapter and connect one entry to it; keep live TV untouched.
3. Verify the TVBox entry uses the existing playback handoff and that live playback still owns the decoder correctly when switching.
4. Remove old VOD catalogue screens, metadata discovery, legacy movie harvesting, official-platform shortcuts, and their now-unused settings/jobs/storage.
5. Remove any remaining standalone feature outside the two-feature boundary, only after confirming no shared dependency.
6. Run unit/CI/build checks. Real-device playback on the Android 9 target remains a separate user-confirmed test; never claim it was performed without evidence.

## Current implementation status (honest baseline)

The repository's current MainActivity still routes the 点播 category to legacy vodDialog(). Settings still expose official-platform navigation and a separate global VOD catalogue. OfficialMovieNavigation still contains 1905 and commercial streaming shortcuts. These are known removal targets, not completed deletions.

A migration note/branch is not a functional implementation. No TVBox-compatible source adapter, replacement UI, cleanup, APK build, or real-device validation is claimed by this document.
