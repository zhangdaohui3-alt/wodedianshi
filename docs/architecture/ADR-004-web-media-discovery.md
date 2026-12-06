# ADR-004: Web media discovery as a companion to TVBox-style sources

- Status: Accepted for implementation
- Target branch: `feature/mytv-4.0-web-media-discovery`
- Base: `architecture/mytv-4.0`
- Scope: MyTV 4.0 follow-up; does not alter the current player-cleanup work

## Decision

Add **智能网页影视搜索** as a second, independent discovery path alongside the existing TVBox-style/CMS source path.

Both paths are presented inside the existing **点播** area as sibling entry points. They are not mixed into the live channel catalogue and are not treated as the same source protocol.

- **影视源**: structured catalogues supplied by supported CMS/API adapters (the existing TVBox-like direction).
- **网页搜索**: search-provider results and supported public web pages, normalized into the same title/result model where possible.

The two paths share title normalization, duplicate grouping, playability evidence, user history/favorites where appropriate, and the existing playback-session authority. They retain separate adapters, provenance, failure states, and capability handling.

## Evidence from the current 4.0 branch

The inspected branch already contains:

- `VodItem` and a VOD catalogue/search dialog in `MainActivity`.
- Existing categories including films, series, variety, documentaries, animation, favorites, history, and official-platform entry.
- Existing VOD playback using Media3 with LibVLC fallback.
- Existing live-to-VOD handoff logic that revokes live requests, releases the live engine, and tracks whether live playback should be restored.
- Existing playback/session generation checks and decoder ownership protections.
- No `WebView` integration in the inspected `MainActivity`.

This makes the VOD area the correct integration point. Do not add a parallel top-level channel category or a second player manager.

## User experience

Within 点播, show two clear sibling entry points:

1. **影视源** — browse/search structured source catalogues.
2. **网页搜索** — search public web pages for a title, then choose a supported result.

Keep the distinction visible to the user. A web page is not automatically a playable media source. Result cards must communicate whether the result is:
- a verified direct media stream supported by the current player;
- a page that can be opened in the in-app web playback mode;
- unsupported or unavailable (not shown as a playable result).

China-first search defaults and Chinese title matching are required. Do not assume US network availability represents mainland-China availability.

## Architecture constraints

1. Preserve the single intelligent-control principle: one playback-session authority arbitrates every transition.
2. Reuse the current Media3/LibVLC playback ownership and release barriers. Do not create another player coordinator or decoder manager.
3. A direct stream may be handed to the existing playback path only after URL/type validation and normal playback health confirmation.
4. A page-playback session must acquire exclusive playback ownership before WebView playback begins. No live/VOD decoder may remain active concurrently.
5. On exit, restore the prior live channel only if the saved session is still valid and the user has not superseded it with a newer tune/request.
6. Search/network work must be cancellable or bounded, generation-fenced, and must yield to active playback.
7. Search adapters must preserve source URL, title, provider, timestamp, and capability evidence for diagnostics and deduplication.
8. Never label a search result playable solely because its title or page exists. Require successful capability evidence; a real first-frame/output check remains stronger than a parser's claim.
9. Do not bypass login, subscriptions, DRM, paywalls, anti-bot protections, or access controls. Do not expose or redistribute unauthorized streams. Respect provider terms and applicable law.
10. Do not add a Gradle module for this feature. Start with small replaceable Java components in the existing app module; keep pure decision logic in domain-core only when it has no Android or web dependencies.

## Implementation sequence

### Stage 0 — architecture baseline
- Preserve this ADR on a dedicated feature branch.
- Inspect existing VOD entry, search, result model, playback handoff, and lifecycle code before changing them.

### Stage 1 — independent search adapter
- Define a small provider-neutral search result contract.
- Add one compliant search provider adapter at a time.
- Add query normalization, result deduplication, timeouts, cancellation, and stale-result fencing.
- Keep provider credentials out of source control and avoid scraping sites that prohibit it.

### Stage 2 — result classification
- Distinguish direct media, supported web page, unsupported, and unavailable results.
- Do not promote uncertain results into the playable list.
- Preserve multiple sources and quality variants under one title without hiding provenance.

### Stage 3 — playback handoff
- Route validated direct media through the existing VOD session path.
- Add WebView page playback only after exclusive decoder/session ownership is secured.
- Verify teardown, stale callback fencing, back navigation, and restoration of the previous live channel.

### Stage 4 — device and network validation
- Build and run automated tests first.
- Then validate on Android 9 / Dangbei D6 and Android phones separately.
- Build success is not device playback proof. Record first-frame, audio/video output, navigation, recovery, and restore results independently.
- Test on mainland-China network conditions before claiming mainland availability.

## Acceptance criteria

- Existing live playback and current VOD source playback remain unchanged when the feature is disabled.
- The two discovery paths are independently switchable and failures in one do not break the other.
- Search never blocks startup, live playback, or the UI thread.
- Stale search responses cannot overwrite a newer query or category.
- A result is not presented as playable without evidence.
- Only one playback output owns the decoder/session at a time.
- Exiting web playback cannot resurrect a stale live tune or overwrite a newer user selection.
- TV remote D-pad/focus navigation and phone touch navigation both work.
- No build, emulator, or code inspection result is represented as physical D6/phone validation.

## Explicit non-goals

- Rebuilding a large self-hosted movie catalogue.
- Treating all public web pages as freely playable.
- Extracting protected media or defeating DRM/login/paywall controls.
- Introducing a second playback/session coordinator.
- Modifying the current player-cleanup stage merely to accelerate this feature.
