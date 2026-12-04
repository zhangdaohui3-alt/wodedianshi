# MyTV 4.0: two-feature product scope

## Final product boundary

The product has exactly two user-facing functions:

1. **直播** — live television, including movie channels grouped under live TV.
2. **TVBox 式影视入口** — one unified on-demand entry backed by compatible, user-configured content sources.

Everything else as a standalone feature is out of scope. This supersedes the self-built VOD catalogue, metadata movie browser, official-platform directory, and separate global movie catalogue.

## Keep

- Live channel browsing, search, categories, favorites, playlist import/export, and live playback.
- Live movie channels, inside the live channel model.
- One TVBox-style entry: source configuration, search, source-provided categories, aggregation/deduplication, route selection, and playback.
- Shared playback infrastructure: Media3 primary, LibVLC fallback, single decoder ownership, playback session authority, release barriers, health monitoring, bounded recovery, and source failover.
- Shared platform plumbing required by the two retained functions: networking, persistence, background scheduling, logging, crash protection, Android 9 and D-pad support.
- Minimal settings required to configure sources and maintain playback reliability.

## Remove

- Self-built movie/series catalogue and curated movie categories.
- Metadata-only movie discovery, poster catalogues, recommendation shelves, and legacy Commons/CCTV VOD harvesting.
- Standalone commercial streaming-platform directory and shortcuts, including 1905.
- Separate global movie catalogue.
- Parental-control and other independent feature screens/settings unless the user later explicitly restores them.
- Redundant menus, screens, jobs, dependencies, and storage used only by removed features.

Never delete shared playback, live-TV, or reliability infrastructure based only on a filename. Verify call sites and dependencies first.

## TVBox entry contract

- One visible entry called **影视入口**.
- Source configuration remains distinct from live M3U channel lists.
- Support documented/compatible source formats and APIs; source configuration is user-controlled.
- Search and categories are driven by configured sources, not hard-coded empty genres.
- Aggregate results, deduplicate titles, preserve source provenance and multiple legitimate routes.
- Do not show metadata-only, poster-only, trailer-only, or unresolved records as playable.
- Reuse the existing playback coordinator; never create a parallel player lifecycle.
- Do not bypass subscriptions, login, DRM, geo-controls, or provider restrictions.

## Migration sequence

1. Remove unrelated user-facing navigation and standalone directories.
2. Implement the TVBox source manager and adapter.
3. Connect the unified entry to search/aggregation and the existing playback handoff.
4. Remove legacy VOD catalogue, harvesting, metadata-only UI, and their exclusive jobs/storage after call-graph verification.
5. Remove remaining out-of-scope features and dead dependencies after confirming no shared dependency.
6. Run unit tests, CI, and build checks. Real-device Android 9 playback requires separate actual device testing.

## Work completed on feature/4.0-tvbox-entry

- Added this product-boundary and migration specification.
- Removed the standalone commercial-platform shortcut from the settings UI and deleted OfficialMovieNavigation.java.
- Removed the obsolete "正版平台" tab from the legacy VOD dialog. The dialog itself is still legacy and is **not** a TVBox implementation.
- Deleted unused metadata-only classes `VodMetadataSearch` and `VodTitleRecord`, plus the test that existed only for the removed record. These classes had no call sites in MainActivity.
- Removed the settings shortcuts for the global movie catalogue and parental-control screens. The underlying legacy VOD and parental-control implementation has not yet been fully deleted.

## Remaining known work

- MainActivity still contains the legacy vodDialog(), VOD catalogue discovery, and a separate VOD player path. Do not claim these have been removed.
- The TVBox-compatible source manager/adapter has not yet been implemented or connected. Protocol research and the safe initial adapter boundary are recorded in `docs/tvbox-compatibility-research.md`.
- Parental-control classes and lifecycle hooks remain in the code and need dependency-aware removal.
- No APK build, CI run, or real-device validation is claimed by these commits.
