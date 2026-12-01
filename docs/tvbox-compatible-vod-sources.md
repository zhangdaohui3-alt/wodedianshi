# TVBox-style VOD source compatibility

## Product decision

Add a separate **影视源** capability as an adapter into MyTV's existing VOD experience. It is not a second application, a second VOD catalogue, or a second player stack. Compatibility should be broad and extensible; implementation should be modular so one source or extension cannot destabilize live TV or the rest of VOD.

## Reuse boundary

- Reuse the existing VOD grid, category/facet navigation, search UI, detail presentation, playback history, favorites, cache, Media3/VLC playback backends, and playback-session lifecycle.
- Add source-provider adapters that translate source responses into the app's existing VOD title/detail/playback models.
- Keep configuration, network requests, script runtimes, and source-specific logic outside MainActivity and outside the live playback path.
- All adapters converge on one normalized content model and the shared playback coordinator. Never create a parallel player implementation.

## Layered compatibility contract

Compatibility is a product goal, not a reason to execute arbitrary code inside the main app process. Implement capabilities in independent layers:

1. **Native CMS API engine (first priority).** Support common type-0 CMS-style JSON APIs, including categories, paged lists, search, detail, and play resolution. This is the lightweight default path.
2. **JavaScript extension engine.** Add a dedicated, versioned runtime interface for JS-based source adapters. Use a restricted runtime with explicit host APIs, execution deadlines, memory/instruction quotas, cancellation, and no ambient filesystem, process, reflection, or unrestricted network access. Do not run source scripts on the UI thread.
3. **XPath/rule adapter.** Support common declarative extraction rules for webpage-based sources through a constrained parser/selector layer. Bound document size, selector complexity, redirects, and request timeouts. Keep XPath parsing separate from arbitrary script execution.
4. **Spider compatibility adapter.** Define a stable adapter contract for spider-style category/search/detail/play operations. Prefer a documented bridge or reviewed adapter package; isolate source-specific work and enforce the same quotas and cancellation contract.
5. **JAR compatibility.** Do not load arbitrary downloaded JARs into the main application classloader. First inspect format, provenance, permissions, and compatibility; then support only reviewed packages through an isolated process or a narrowly scoped bridge. Unsupported packages must fail with a clear diagnostic rather than crash the app.

The staged order is deliberate: deliver useful CMS compatibility early, then expand coverage through replaceable extension modules. It is not a permanent ban on JS, XPath, spider, or JAR support.

## Security, stability, and source boundaries

- Treat imported configuration, scripts, rule sets, JARs, API responses, and resolved media URLs as untrusted input.
- Keep extension execution off the UI thread and outside the live-TV/player control path. Apply per-source timeouts, bounded concurrency, memory/response-size limits, cancellation, and circuit breaking.
- Expose only explicit host capabilities to extensions. No unrestricted file access, shell/process execution, dynamic code loading into the main process, or access to app secrets.
- Require clear user consent before importing or enabling an extension; show source identity, capability level, and any insecure HTTP status.
- Prefer HTTPS, but allow user-configured HTTP feeds for compatibility with a visible insecure-source indicator.
- Validate redirects and final hosts. Do not silently convert a metadata, category, search, or detail endpoint into a playable media URL.
- A play URL is accepted only from the source's play-resolution result, then validated and passed to the shared playback coordinator. Preserve provider provenance for diagnostics.
- A failed or malicious source must be disabled or quarantined independently; it must not block other sources, VOD browsing, live playback, or app startup.

## Initial compatibility contract (Stage A)

- Accept a user-provided JSON configuration URL or local JSON file.
- Import the common `sites` array and type-0 CMS-style HTTP(S) API subset.
- Preserve source key, display name, API endpoint, ext metadata, and searchable, quickSearch, and filterable capability flags.
- Reject duplicate keys, invalid endpoints, unsupported source types, and oversized configuration files with a visible reason.
- This parser stage does not yet execute extension code; it establishes the normalized registry contract for later engines.

## Required adapter flow

1. Fetch and validate configuration with bounded response size, connect/read timeouts, redirect limits, and cancellation.
2. Store source definitions locally. The source list must appear immediately from cache, then refresh in the background.
3. Query categories and paged video lists using the appropriate provider engine.
4. Search only sources that declare search support; use bounded concurrency and per-source timeouts.
5. Normalize list/detail responses into existing VOD models; deduplicate titles without losing provider/source provenance.
6. Resolve playable media through the source's play adapter, validate the resolved URL, then pass it to the existing playback coordinator and decoder lease manager.
7. Isolate source failures: skip, quarantine, or disable one broken source without blocking other sources or live TV.

## UI and interaction

- Add **影视源** within the existing 点播 experience, not as a new live-channel category and not as a separate “正版入口”.
- Provide add-by-URL, import-local-JSON, refresh, enable/disable, reorder, and remove actions.
- TV remote and mouse focus must use the same high-contrast focus treatment as live TV.
- Preserve current VOD categories and live catalogue while sources are loading.
- Keep source management and extension diagnostics simple for ordinary users; advanced details remain optional.

## Acceptance tests before release

- Valid type-0 sources import; malformed JSON, duplicate keys, invalid schemes, unsupported types, and oversized configs are rejected safely.
- A slow, unavailable, malformed, or crashing source cannot block other sources.
- JS/rule/spider adapters obey execution deadlines, quotas, cancellation, and explicit host-capability boundaries.
- JAR packages cannot load into the main process; only reviewed isolated packages can run.
- Category/list/search/detail/play requests are cancellable and bounded.
- Results merge without duplicate titles while preserving provider/source provenance.
- Only a resolved and validated media URL reaches the shared playback session and decoder lease manager.
- Existing VOD and live playback tests remain green.
- Phone and Dangbei D6 remote/mouse checks remain user-side; CI success is not device proof.

## Delivery staging

- **Stage A:** config parser and unit tests (current PR).
- **Stage B:** persistent source registry and source-management entry.
- **Stage C:** CMS category/list/search/detail/play adapter.
- **Stage D:** JS runtime interface and restricted execution host.
- **Stage E:** XPath/rule and spider compatibility adapters.
- **Stage F:** reviewed isolated JAR bridge, where technically and legally supportable.
- **Stage G:** shared VOD UI integration, failure isolation, caching, and device acceptance.

Do not expose the feature as complete until the applicable stages pass. Keep the engines modular so later compatibility can be added without rewriting the VOD UI or player.
