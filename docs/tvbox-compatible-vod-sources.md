# TVBox-style VOD source compatibility

## Product decision

Add a separate **影视源** entry. It is an adapter into MyTV's existing VOD experience,
not a second application or a second player stack.

## Reuse boundary

- Reuse the existing VOD grid, category/facet navigation, search UI, detail presentation,
  playback history, favorites, cache, Media3/VLC playback backends, and playback-session
  lifecycle.
- Add a source-provider adapter that translates supported source API responses into
  the app's existing VOD title/detail/playback models.
- Keep source configuration and source-specific request logic isolated from MainActivity.

## Initial compatibility contract

- Accept a user-provided JSON configuration URL or local JSON file.
- Import the common `sites` array and the type-0 CMS-style HTTP(S) API subset.
- Preserve source key, display name, API endpoint, ext metadata, and searchable,
  quickSearch, and filterable capability flags.
- Reject duplicate keys, invalid endpoints, unsupported source types, and oversized
  configuration files with a visible reason.
- Never execute downloaded jars, JavaScript, spider code, XPath rules, or arbitrary
  remote code. Do not silently treat a metadata/search URL as a playable media URL.
- HTTP is permitted for user-configured feeds for compatibility, but HTTPS should be
  preferred and insecure-source status should be visible.

## Required adapter flow

1. Fetch and validate the configuration with bounded response size, connect/read
   timeouts, redirect limits, and cancellation.
2. Store source definitions locally. Source list must appear immediately from cache.
3. Query categories and paged video lists using the supported CMS API contract.
4. Search only sources that declare search support; do not fan out to all sources
   without bounded concurrency and per-source timeouts.
5. Normalize list/detail responses into the existing VOD models.
6. Resolve a playback URL through the source API, then pass it to the existing
   playback coordinator. The resolver must not create a separate player.
7. Keep source-level failure isolated: skip or disable one broken source without
   blocking the rest of VOD or live TV.

## UI and interaction

- Add **影视源** beside the existing 点播 entry, not as a new live-channel category.
- The entry provides add-by-URL, import-local-JSON, refresh, enable/disable, reorder,
  and remove actions.
- TV remote and mouse focus must use the same high-contrast focus treatment as live TV.
- Source management must not show the retired/duplicate “正版平台” category.
- Preserve the current VOD categories and live catalogue while sources are loading.

## Acceptance tests before release

- Valid type-0 sources import; malformed JSON, duplicate keys, invalid schemes,
  unsupported types, and oversized configs are rejected safely.
- One unavailable source does not block other sources.
- Category/list/search/detail/play requests are cancellable and bounded.
- Results merge without duplicate titles while preserving provider/source provenance.
- Playable URLs route through the shared playback session and decoder lease manager.
- Existing VOD and live playback tests remain green.
- Phone and Dangbei D6 remote/mouse checks remain user-side; CI success is not device proof.

## Delivery staging

Stage A: config parser and unit tests.
Stage B: persistent source registry and management entry.
Stage C: CMS category/list/search/detail/play adapter.
Stage D: shared VOD UI integration, failure isolation, caching, and device acceptance.

Do not expose the entry as “complete” until stages B-D pass.
