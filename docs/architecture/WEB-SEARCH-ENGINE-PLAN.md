# Web Search Engine: Strength and Quality Plan

This document expands ADR-004 into concrete product and engineering requirements. It does not authorize bypassing access controls or treating arbitrary pages as playable.

## Product promise

The feature must behave like a **multi-source Chinese-first media discovery engine**, not a single search box. Its job is to discover, understand, group, rank, and verify useful public results. It must never promise that every title on the public web is legally or technically playable.

## Search coverage: independent lanes

Run independent, replaceable adapters and merge their results:

1. **General web search lane** — compliant search-provider APIs for broad web discovery. Support provider fallback; do not bind the app to one search vendor.
2. **Media/catalogue lane** — public movie/TV metadata and catalogue APIs for identity, aliases, year, people, artwork, and category. Metadata is for identification, not proof of playback rights or availability.
3. **Structured-source lane** — existing TVBox-like supported CMS/API sources. Keep source protocol and credentials separate from web search.
4. **Public-index lane** — curated, allowlisted public indexes and repository metadata (including GitHub indexes) where access and redistribution terms permit. Treat repositories as discovery leads, not automatically trusted playable sources.
5. **Known-site lane** — user-visible, explicitly configured public sites with site-specific adapters only where their terms permit automated access. Do not build stealth scraping, CAPTCHA bypass, anti-bot evasion, or login/session extraction.

Each lane has independent enablement, timeout, error state, provenance, and health statistics. One failing provider must not cancel all other lanes.

## Chinese-first query understanding

Normalize every query into a structured intent:
- Simplified and Traditional Chinese variants.
- Common Chinese title, original title, international title, aliases, and known transliterations.
- Optional year, region, director, cast, genre, episode/season, and quality constraints.
- Typo-tolerant matching and tokenized Chinese phrase matching.
- Search suggestions and query expansion, but never silently change the user's intent.

Use catalogue metadata to resolve identity where possible. When two works share a title, retain separate identities using year, region, cast, and type. Do not merge unrelated works merely because their names are similar.

## Search execution

- Fan out a bounded number of queries across independent providers concurrently.
- Use per-provider connect/read timeouts, cancellation, retry backoff, and circuit breakers.
- Cancel or deprioritize obsolete queries as soon as the user types a newer query.
- Fence every request and response with a query generation; stale responses cannot replace current results.
- Cache query results and metadata with explicit freshness/expiry; allow refresh without blocking the UI.
- Paginate and load more on demand. Do not fetch an unbounded web corpus or block startup.
- Background discovery must yield to active live/VOD playback and other high-priority work.
- Keep API keys server-side or in secure user configuration where required; never commit secrets.

## Result model and provenance

Every result should retain:
- canonical work identity (if resolved), title, aliases, year, region, type, season/episode;
- source/provider name, original page URL, result title/snippet, discovery time;
- whether the page is reachable and when that was last checked;
- capability classification and evidence, including media MIME/container hints when available;
- quality evidence (resolution, codec, audio, subtitles) only when observed, never inferred from marketing text;
- legal/access status when known, including login, subscription, DRM, region, and provider restrictions;
- failure reason and last successful observation.

Never discard provenance during deduplication. Group multiple independent results under one work while allowing the user to inspect which source supplied each result.

## Capability states: do not overclaim

Use explicit states:
- **可直接交给播放器** — a supported direct media URL is identified and passes technical preflight; actual playable status is confirmed only after normal player preparation and output/first-frame health checks.
- **网页内播放候选** — a page may be opened in the in-app browser, but playback is not guaranteed until the page's own player actually produces output.
- **仅可浏览** — informational or unsupported page; do not display as a playable item.
- **不可用** — unreachable, removed, expired, blocked, or otherwise unavailable at last check.
- **需登录/会员/DRM** — clearly label restrictions; do not bypass them.

A HEAD request, HTTP 200, page title, manifest text, or parser success alone is not proof of playback. Do not label an item “可播放” until a real playback session reports first-frame and required audio/video output. A previous successful observation should decay in confidence and be rechecked.

## Ranking

Rank by a transparent weighted score, not a single opaque “AI” guess:
1. exact work identity match;
2. user intent match (film/series/episode/year/language);
3. current availability and recent successful playback evidence;
4. technical compatibility with this device and current network;
5. verified resolution/audio/subtitle evidence;
6. source reliability and freshness;
7. user preference and previous successful choices.

Apply penalties for duplicate pages, stale links, misleading titles, excessive redirects, unsupported formats, forced app handoffs, and login/DRM requirements. Do not rank unauthorized or access-restricted material as a preferred route.

## Playback and session integration

- Direct media candidates must enter the existing unified VOD playback session; no new player manager.
- Web pages must enter an exclusive web-playback session after the existing playback authority has released conflicting decoder/output ownership.
- WebView must use safe browsing defaults, restrict file/content access, validate navigation targets, and avoid exposing app credentials or local files to remote pages.
- Back/exit must tear down page playback and restore the previous live channel only if its saved session is still current and no newer user action superseded it.
- Keep a visible way to return to search results without restarting the entire search.

## UX requirements

- One search box supports title, person, year, genre, and natural-language combinations.
- Filters: film/series/variety/documentary/anime; year; region; language; resolution; subtitles; source type; playback capability.
- Quality filters (e.g. 4K/1080p) appear only when supported evidence exists. Never fabricate resolution.
- Results are grouped by work; expand to see independent sources and variants.
- Remote control: predictable D-pad focus, visible focus state, back behavior, and paging. Phone: touch, keyboard, and scroll.
- Explain why a result cannot play and offer a safe alternative such as opening the source page.
- Keep the web-search lane distinct from TVBox/CMS sources in the UI, but share identity, deduplication, history/favorites, and session services.

## Observability and acceptance

Track per provider and per stage:
- request latency, timeout/error/cancel rates, result yield, duplicate rate;
- identity-match precision sampled against a test corpus;
- stale/dead page rate;
- direct-media preflight success versus actual first-frame success;
- web-page playback success;
- exit/restore correctness and stale callback rejection;
- D-pad and touch navigation defects.

Required test corpus should include Chinese simplified/traditional titles, aliases, same-title different-year works, TV episodes, no-result queries, provider outages, stale URLs, login/DRM pages, and mixed supported/unsupported media formats.

Release gates:
- Provider failure isolation and query cancellation tests pass.
- No stale response can overwrite a newer query.
- No result is marked playable from metadata/page reachability alone.
- One and only one playback output owns the active session.
- Live playback remains unaffected when web search is disabled or fails.
- Android 9 compatibility is verified in build/instrumented tests, then separately on physical Dangbei D6 and phones.
- Mainland-China network availability is measured on mainland networks; US-network results are not used as a proxy.
- Report build, emulator, and physical-device results separately.

## Delivery order

1. Search contract, normalized work/result models, and deterministic unit tests.
2. Provider adapter framework, bounded parallel search, cancellation, generation fencing, caching.
3. Chinese query expansion and work identity resolution.
4. Result grouping, source provenance, filters, and transparent ranking.
5. Technical preflight and playback-evidence state machine.
6. Direct-media handoff through existing VOD session.
7. Isolated WebView playback session and safe navigation.
8. Telemetry, failure recovery, remote/phone UX, and mainland network/device validation.

Do not jump to WebView playback before search/result quality and session contracts are proven. Do not modify the current player-cleanup stage just to make this feature appear sooner.


## VOD rebuild and compatibility-first requirement

The previous VOD presentation may have been removed from the current app experience. Treat this work as rebuilding the VOD capability, not merely adding a search button to an assumed-existing VOD screen. Reuse surviving, verified backend primitives where appropriate; do not assume that old UI wiring or end-to-end flows still exist.

The current feature branch contains residual VOD-related source files, including `VodTitleRecord`, `VodSearchPlan`, `VodResultMergePolicy`, `VodMediaPreflight`, `VodPlaybackBackend`, `LibVlcVodBackend`, and `TvBoxConfigParser`, plus corresponding tests for several policies. Their presence is evidence of reusable code, not proof that the VOD UI or complete playback flow is currently connected. Audit call sites and lifecycle before reuse; avoid creating duplicate models, parsers, playback backends, or coordinators.

Compatibility is a coverage objective implemented through explicit adapters and capability reporting:

| Input / source family | Intended handling |
|---|---|
| TVBox-style JSON descriptors | Parse site metadata and standard CMS endpoints; keep each source isolated |
| Common CMS JSON and XML APIs | Native adapters for supported query/detail/play-url conventions |
| M3U / M3U8 catalogues | Parse entries and classify live versus on-demand; do not assume every M3U item is a VOD title |
| Direct HTTP(S) media | Preflight supported containers and manifests, then hand off to the existing unified playback session |
| HLS / DASH | Use supported Media3 paths where compatible with Android 9 and the device |
| Progressive MP4 and common media files | Use Media3 or LibVLC according to measured device compatibility |
| Public web pages | Search and display as web-page candidates; use an isolated browser session only when safe and technically supported |
| Public indexes and Git repositories | Discover and normalize metadata/index leads; never execute arbitrary downloaded code |
| T4 / Spider / JAR / script-based sources | Detect and report the required runtime. Do not silently execute scripts or claim compatibility; consider an isolated, explicitly reviewed optional runtime only if it can be safely supported |
| Login, subscription, DRM, CAPTCHA, geo/access restrictions | Respect the restriction and report the capability state; no bypass |

Every adapter must declare: accepted input shape, search/detail/play-url capabilities, authentication requirements, supported pagination/filtering, timeout/cancellation behavior, provenance, and known limitations. Unsupported features must be visible as unsupported rather than silently misinterpreted.

The rebuilt VOD experience must provide two distinct discovery entry points—TVBox/CMS sources and broad web search—while sharing title identity, source grouping, favorites/history, quality evidence, and the existing single playback-session authority. Rebuild the user-facing VOD navigation and result experience only after the core contracts are audited; do not assume removed screens still exist.

Compatibility is measured by a maintained fixture corpus and per-adapter tests, not by a marketing claim of supporting everything. Include malformed descriptors, missing fields, duplicate titles, same-title/different-year works, pagination, stale links, unsupported codecs, redirects, and Android 9 limitations. A source format is “supported” only when parsing, search, playback handoff, failure reporting, and relevant tests all work.
