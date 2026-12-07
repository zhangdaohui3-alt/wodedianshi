# Replay runtime integration audit — Stage 4

## Audit result

The replay policy and resolver layer exists, but it is not a production playback feature yet.

The current `MainActivity` has no references to `EpgProgrammeStore`,
`ReplayResolutionCoordinator`, or `ReplayPlaybackRequest`. The current UI
therefore has no programme-selection-to-replay call path. Do not mark replay
integration complete based on resolver unit tests or APK assembly.

## Verified data path

- `PlaylistParser.ChannelSource` parses `catchup`, `catchup-source`, and
  `catchup-days` from each M3U entry.
- `PlaylistFeedIndex` has replay-aware index formats and reconstructs those
  fields when reading indexed entries.
- `RoomCatalogueWriter.SourceReplayMetadata` and
  `BackupSourceEntity` persist catch-up metadata per channel URL.
- `RoomCatalogueReader.ChannelRecord` restores catch-up metadata keyed by URL.
- `ChannelDao.getBackupSourcesForChannel(channelId)` can load exact channel
  route rows, including catch-up metadata and source scopes.
- `ReplayProviderCapabilityEntity` identifies a replay provider by
  `providerId + channelId`, and separately stores `resolverId`.

## Playlist identity implementation and remaining gap

The route schema now includes `playlistSourceId` alongside channel ID, URL,
and catch-up attributes. The built-in feed catalog declares explicit IDs bound
to exact feed URLs, so feed reordering cannot silently change source identity.
`SourceUpdateWorker` carries the ID into staged replay metadata; Room writer,
reader, and reconciliation persist it and update changed catch-up metadata even
when the URL is unchanged. Migration 17->18 leaves old rows blank rather than
guessing their owner.

The Room-backed `RoomM3uCatchupSourceLookup` now reads the explicit
`ReplayProviderCapabilityEntity.playlistSourceId` mapping and returns a route
only when exactly one matching source row exists and has catch-up metadata.
Duplicate route matches, missing mappings, disabled capabilities, and
unsupported resolver IDs fail closed. The worker also marks a URL ambiguous
when it is observed under conflicting feed identities, clearing its replay
metadata rather than selecting the last feed seen.

`scopesJson` remains catalogue scope data (`china`, `global`, `custom`,
`geo:...`); it is never repurposed as a provider ID.

## Identity domains must remain separate

There are two different identities in this flow and they must not be conflated:

- `playlistSourceId`: stable identity of the M3U feed that supplied a playback route.
- `epgProviderId`: stable identity of the EPG provider that supplied the programme identity.

The replay capability row remains keyed by `epgProviderId + channelId`, and now stores a separate `playlistSourceId` as the explicit mapping to the feed route. Migration 18->19 adds this field with an empty default; legacy capability rows are not inferred. The capability store refuses to enable M3U replay without a usable mapping, and the eligibility path excludes legacy unmapped M3U rows.

The mapping is now explicit and durable for the built-in discovery feeds: EPG provider/channel capability -> playlist source identity -> exact channel route + its catch-up metadata. Unknown and ambiguous IDs remain unsupported. User-added M3U feeds do not yet have a persisted identity registry; until that is implemented, they remain unknown and cannot be selected for M3U replay. Do not derive identity from mutable feed order, display name, catalogue scope, or a guessed URL hash.

## Required implementation contract

1. Built-in discovery feeds now have explicit stable source identities. A
   persisted identity registry for user-added M3U feeds remains outstanding.
2. The identity now flows from feed acquisition through candidate records,
   staged snapshots, Room writes, partial refresh/merge, complete snapshot
   replacement, and Room reads. The feed index itself is feed-scoped; the
   worker resolves its identity from the exact catalog URL rather than
   embedding an array position in every indexed row.
3. `providerId + channelId` now resolves through the explicit
   `playlistSourceId` mapping and requires exactly one route with valid
   catch-up metadata. Ambiguous matches fail closed; never guess.
4. Register the M3U resolver in the runtime registry using the configured
   resolver ID, with the Room lookup bound to the exact provider identity.
5. Add an EPG programme selection entry point that supplies a canonical
   programme and the current live `SessionKey`.
6. Resolve off the UI thread. Before handoff, verify the request still belongs
   to the current live generation. Handoff through the existing playback
   owner; do not create a replay player or second recovery manager.
7. On replay end, failure, cancellation, or back navigation, restore the saved
   live channel/source only if the originating session is still valid.

## Required tests before runtime integration is considered complete

- Same channel in two M3U feeds with different catch-up templates resolves only
  the explicitly mapped playlist source.
- Duplicate routes for one mapped playlist are treated as ambiguous.
- A route repeated across different feed identities is marked ambiguous and
  loses its replay metadata until it is retired and rediscovered.
- Missing/unsupported/invalid catch-up metadata produces no endpoint.
- Partial feed refresh preserves untouched source identity and metadata.
- Complete snapshot replacement removes retired provider-route mappings.
- A late resolution after channel switch cannot replace the new live session.
- Replay end/failure/back restores the originating live route without
  reviving a stale player or stale callback.

## MainActivity integration seam verified on the current branch

A second source inspection confirms that `MainActivity` already owns the live
session generation through `livePlaybackHealthSession` and the existing live
player/release paths. This is the correct session boundary for a replay handoff:
the replay feature must capture that exact `SessionKey`, verify it again before
handoff, and restore through the existing live playback owner after the replay
decoder has been released.

However, `MainActivity` currently has no references to
`EpgProgrammeStore`, `ReplayResolutionCoordinator`, or
`ReplayPlaybackRequest`, and no EPG programme-selection UI/callback was found.
Therefore there is not yet a user-accessible replay entry point. Do not add a
second player, a second session manager, or a second recovery loop to bridge
this gap. The missing integration belongs at the existing fullscreen/channel
programme interaction and must use the already-owned live session generation.

The previous identity issue is not solved by simply adding a `sourceId`
column: the feed identity must first be carried from feed acquisition through
the index and staged snapshot, then persisted and read back. A schema-only
column would leave every legacy route unowned and would create the appearance
of progress without enabling safe route selection.

## Scope boundary

This is still Stage 4. The multi-source VOD catalogue expansion remains Stage 5.
The Stage 5 requirement is retained, but must not be used to bypass playback
session ownership and recovery validation.

## Re-audit at Stage 4 head 3cddca9

This section supersedes the earlier statements above that the resolver runtime is not registered. The current branch has since added the following verified wiring:

- `MainActivity.initializeReplayRuntime()` obtains the authoritative Room database, constructs `ReplayProviderCapabilityStore`, binds `RoomM3uCatchupSourceLookup` to the Room capability/channel DAOs, registers the explicit `m3u-catchup-template` resolver, and creates `ReplayResolutionCoordinator`.
- Initialization runs after the startup Room restore on the existing serial background worker, not on the UI thread. A runtime initialization failure leaves replay unavailable and does not block live TV.
- The playlist identity path now persists `playlistSourceId` from the exact built-in feed identity into backup-source rows; the Room lookup requires the explicitly configured EPG-provider/channel -> playlist-source mapping and exactly one matching catch-up route. Legacy/unknown and ambiguous mappings fail closed.
- CI run 47083459776 completed successfully on this head: unit tests, universal APK build, universal/ABI APK validation, and all three APK artifact uploads passed. This is automated validation only, not device playback validation.

The runtime is still not a user-accessible replay feature. The following production links remain absent on this head:

1. No application-owned EPG source refresh worker/scheduler invokes `EpgSourceRefreshCoordinator`; the EPG source store, XMLTV importer, and programme store are library/service layers only.
2. No user-facing EPG source setup/refresh flow currently feeds those services, and no programme guide/list/detail UI reads `EpgProgrammeStore.getWindowWithProviderIds()`.
3. No production UI callback calls `ReplayResolutionCoordinator.resolveProgramme()`, constructs a `ReplayPlaybackRequest`, and validates it against the current `livePlaybackHealthSession`.
4. No replay request is consumed by the existing live playback owner. In particular, `startVodPlayback()` is not an acceptable shortcut: it requires the VOD panel and has different history/lifecycle semantics. Do not route a replay endpoint through it or mutate the selected live channel's backup-source list.
5. Replay stop/end/failure/back restoration through the existing decoder release barrier and live-session health gate remains unimplemented and unverified.

## Next implementation order

1. Integrate the existing EPG source/import services into one bounded background refresh entry point, with cancellation and playback-yield behavior; do not add a parallel catalogue database.
2. Add a minimal programme-list interaction for the currently selected live channel, backed by Room cached programmes. An empty cache must be shown as “暂无节目单”, not as replay support.
3. From a selected programme, resolve off the UI thread and capture the exact current `PlaybackHealthGate.SessionKey`; cancel on channel/programme changes and discard late results.
4. Introduce a narrow replay handoff into the existing live playback owner. It must acquire/release the same decoder ownership, preserve the originating live route/session, and use the existing health gate before declaring replay active.
5. Implement restore-on-end/failure/back only after release is confirmed and only when the originating live generation is still valid. Add lifecycle tests before exposing the action in the UI.

No commercial catch-up provider API is assumed. The only registered adapter is the standards-based M3U catch-up template resolver, and it remains usable only when explicit source identity and capability configuration exist. Stage 5 VOD catalogue expansion remains out of scope.

## Re-audit after EPG application wiring (head f5232f4)

This section supersedes the earlier statements above about the absence of an EPG worker and user-facing source configuration.

Verified on the current branch:

- `EpgSourceRefreshWorker` is the single WorkManager entry point. It reads enabled sources from the existing Room database, builds bounded channel definitions in 500-row pages, imports through `EpgSourceRefreshCoordinator` / `EpgXmlTvImportService`, and yields/retries when playback becomes active or the worker is stopped.
- `MainActivity.initializeReplayRuntime()` enqueues that worker after the startup Room restore. Adding a source and manually requesting refresh also enqueue the same unique work; no parallel EPG database or importer is created.
- Settings now has **节目单来源管理**. Users can add HTTP/HTTPS XMLTV feeds, inspect last-success/error status, enable/disable or delete a feed, and request a refresh. Room reads/writes remain on the existing background worker.
- The live-channel long-press menu has **查看节目单**. It reads the selected channel's cached programme window from Room on the worker and displays programme times/details. Channel legacy identity must resolve to exactly one Room channel; ambiguous identity fails closed.
- Empty programme state explicitly directs the user to Settings -> EPG source management. Programme metadata is not presented as replay authorization.

Remaining gaps (still Stage 4):

1. The source manager currently exposes HTTP/HTTPS XMLTV only. Local document picker support is not exposed in the UI even though the lower-level input factory supports content URIs.
2. Refresh is enqueued at startup, after adding a feed, or by explicit user action, and a unique 15-minute periodic WorkManager check is now registered. The periodic worker selects only enabled feeds whose own `refreshIntervalMinutes` has elapsed; explicit one-time refresh still forces all enabled feeds. WorkManager's 15-minute minimum cadence means an individual feed may refresh shortly after, rather than exactly at, its configured interval.
3. The programme list currently displays metadata only. It does not yet call `ReplayResolutionCoordinator.resolveProgramme()`, build a `ReplayPlaybackRequest`, or validate the request against the current live `PlaybackHealthGate.SessionKey`.
4. No replay request is consumed by the existing live playback owner. `startVodPlayback()` remains an invalid shortcut because it bypasses live-session and decoder-release ownership.
5. Replay stop/end/failure/back restoration through the existing decoder release barrier and live-session health gate remains unimplemented and unverified.

The next safe order is: validate the XMLTV management and import path with CI; add tests around source lifecycle and worker cancellation; then connect programme selection to resolver/cancellation/current-session validation; only after that implement the single-owner playback handoff and live restoration. No commercial provider API is assumed. Stage 5 VOD catalogue expansion remains out of scope.
## Re-audit after local EPG and explicit M3U replay mapping UI (head 1afa63f)

Additional verified implementation:

- EPG source management now supports both HTTP/HTTPS XMLTV feeds and a system document picker for local content:// XMLTV files. The read grant is persisted so WorkManager can reopen the selected document later. Gzip is not advertised because the current parser does not decompress it.
- Each live channel's long-press menu now has 配置回看来源. It resolves the channel identity uniquely, offers enabled EPG sources, and lists only unique M3U backup-source identities with explicit catchup and catchup-source metadata. Duplicate/ambiguous playlist identities are excluded.
- Saving the mapping writes an explicit capability row keyed by EPG source ID + canonical channel ID + selected playlist source ID, with a user-confirmed 1–365 day retention window. It does not infer replay rights from an EPG listing.
- A time-template M3U catch-up adapter does not require a provider episode ID; it can use the canonical XMLTV channel/programme time identity as an internal request-validation key. This fallback is restricted to the M3U time-template resolver. Other provider resolvers still require their own provider-scoped programme ID.

Still not complete:

1. Programme selection does not yet call ReplayResolutionCoordinator.resolveProgramme() or construct a ReplayPlaybackRequest in the production UI.
2. No resolved replay request is yet handed to the existing live playback owner. Do not route it through the VOD player.
3. Replay completion/failure/back restoration and session-generation cancellation remain unimplemented and unverified.
4. The 15-minute WorkManager check honours each feed's configured interval; the current add-source UI uses a six-hour default for network feeds and a 24-hour default for local documents. WorkManager's minimum cadence means checks can occur shortly after the exact due time.

Next: connect selected programme -> background resolution -> exact live-session validation, then implement a narrow handoff using the existing single player and decoder ownership. Add lifecycle tests before exposing replay playback. Stage 5 VOD catalogue work remains out of scope.

## Re-audit of decoder ownership before replay handoff (2026-12-03)

A focused source inspection of the current `MainActivity` playback paths found an important distinction that must be preserved in the implementation contract:

- Live playback is held in the `player` ExoPlayer field and uses `livePlaybackHealthSession`, `playbackGeneration`, the live recovery adapter, and the live release/watchdog path.
- VOD playback is held in a separate `vodPlayer` ExoPlayer field and uses `vodSessionGeneration`, VOD-specific listeners/watchdogs/history, and a separate LibVLC fallback backend.
- The code serializes decoder access: live startup refuses while VOD objects are active; VOD startup releases live engines first; both paths use the shared decoder ownership token and LibVLC teardown barriers.
- Therefore the verified invariant is **one active decoder-owning playback path at a time**, not one shared ExoPlayer instance or one already-unified playback-session controller.
- `startVodPlayback()` is not a replay handoff: it requires an active VOD catalogue panel/dialog, owns VOD history and VOD-specific terminal UI, and uses the VOD session generation. It cannot safely consume a replay request as-is.

This corrects any overly broad interpretation of “existing single player” in earlier notes. The replay implementation must first consolidate the *session authority and target lifecycle* above the current live/VOD engine-specific adapters, while retaining their proven release barriers and health checks. A single authority may select the appropriate existing engine adapter, but it must never permit both decoder paths to own output concurrently.

Before adding a programme “回看” action, implement and test the narrow session transition contract:

1. Capture the exact live `SessionKey`, selected channel identity, and active source identity when the user requests replay.
2. Resolve in the background; discard results if the live generation, channel, source, Activity lifecycle, or request token changed.
3. Revoke live recovery callbacks and release the live engine through its existing confirmed-release barrier.
4. Start replay under the same decoder lease and a distinct replay session identity; do not mutate the channel's live backup list or route replay through VOD history/catalogue UI.
5. On end/failure/back, release replay and confirm decoder idle before restoring the exact originating live channel/source. If the user has since changed channel or left the Activity, do not restore stale playback.
6. Treat real first-frame and sustained audio/video health as playback evidence; resolver success or VLC “playing” events alone are not proof of successful viewing.

This remains a source-level architecture finding. No replay handoff, end-to-live restoration, or Android 9/D6 device behavior is claimed as implemented or tested by this audit update.


## Replay handoff admission policy added (2026-12-03)

A pure `ReplayPlaybackHandoffPolicy` and JVM tests now define the two safety gates without owning any runtime resource:

- `mayStart` requires the exact originating live `SessionKey`, confirmed live-engine release, decoder availability, foreground Activity, and no playback lock.
- `mayRestore` requires that the current session is still the exact replay session created for this request, replay generation is newer than the origin, replay release is confirmed, the original route remains available, the Activity is foregrounded, and no playback lock is active.

The policy is deliberately not wired into `MainActivity` yet. Its booleans must be supplied only from the existing engine teardown/release barriers, decoder ownership token, lifecycle state, and channel/source identity checks; it must not become a second owner of those facts. The programme UI callsite, capture/cancellation of the live session during asynchronous resolution, engine handoff, and live restoration are still outstanding. CI for the policy and tests is pending; no runtime or device validation is claimed.


## Exact live-origin snapshot for replay return (2026-12-03)

`ReplayPlaybackRequest` now optionally captures the exact originating live channel index and normalized playlist source key alongside the live `SessionKey`. The route is all-or-nothing: an absent channel index cannot carry a source key, and a present channel index requires a non-empty exact source key. The legacy constructor intentionally creates a request that cannot restore live because it has no captured route.

`ReplayPlaybackHandoffPolicy.mayRestore` no longer accepts a generic `originRouteAvailable` boolean. It compares the current channel index and source key against the immutable request snapshot, in addition to requiring the exact active replay session, confirmed replay release, foreground Activity, and no playback lock. JVM tests cover channel changes, source changes, stale sessions, lock/lifecycle state, and release confirmation.

This is still a pure safety contract, not production playback wiring. MainActivity must capture `selected`, `SourceSelectionPolicy.endpointKey(currentSourceUrl())`, and `livePlaybackHealthSession` on the UI thread before asynchronous resolution; then it must connect these gates to the actual Media3/LibVLC release completion and existing decoder lease. No EPG row can start replay yet. The CI run triggered by this latest change is pending.


## Stable channel identity correction (2026-12-03)

The replay return snapshot now stores the stable live channel key, not the channel's current list index. Channel indexes are presentation state and can change after catalogue reload/reordering; using one for restoration could return to a different channel even when the numeric index still exists. The restore gate now compares both the stable channel key and exact normalized playlist source key. Requests created through the legacy overload without an origin route remain intentionally non-restorable. This remains a pure policy/request contract pending MainActivity wiring.


## Unified top-level playback target generation (2026-12-03)

Added `PlaybackSessionAuthority` as the single monotonic top-level target identity for `LIVE`, `VOD`, and future `REPLAY`. MainActivity now issues a top-level LIVE session when a live tune generation is created, issues a VOD session after the existing live release/decoder admission checks and before VOD engine setup, and invalidates the top-level session when VOD closes or global playback lock stops all playback. The legacy `playbackGeneration` field is synchronized to this authority's generation so existing live health-session keys retain a monotonic generation.

The VOD-local `vodSessionGeneration` remains intentionally in place as an engine-specific sub-session guard for Media3-to-LibVLC fallback, seek restoration, watchdogs, and dialog callbacks. It is not a competing top-level target authority. The shared `DecoderOwnership` token and confirmed release/quarantine barriers remain the sole decoder ownership gate. Added JVM tests cover LIVE -> VOD -> REPLAY monotonicity, invalidation, and invalid targets.

This is the first runtime integration slice, not a completed unified controller. The authority is not yet consulted by every asynchronous callback, and replay resolution/handoff/restore are not wired into MainActivity. Next work is to make asynchronous live/VOD callbacks validate their captured top-level session at the appropriate ownership boundaries, then route replay through the same target transition.


## Programme-selection runtime gap re-audit (2026-12-03)

A focused inspection of the actual MainActivity EPG entry point found a concrete integration gap that must be closed before any replay action is exposed:

- `showEpgProgrammes()` currently loads `EpgProgrammeEntity` rows through `EpgProgrammeStore.getWindow()`. The selected row callback only opens a programme-description dialog; it does not call replay eligibility or resolution.
- The provider-scoped identities required by replay are already persisted separately and are exposed by `EpgProgrammeStore.getWindowWithProviderIds()`, which uses the Room LEFT JOIN projection. Existing Robolectric tests cover multiple provider IDs on one canonical programme and preserve XMLTV-only rows.
- `ReplayProviderCapabilityStore.getEligibleForProgramme()` evaluates explicit provider/channel capability and retention; `ReplayResolutionCoordinator.resolveProgramme()` then applies provider-specific eligibility and bounded failover. The M3U source lookup fails closed unless the configured playlist source maps to exactly one backup route with valid catch-up metadata.
- Therefore, merely adding a “回看” button to the current detail dialog would be incorrect: the UI currently lacks the provider-enriched programme object and has no production request token, cancellation, live-session snapshot, engine-release handoff, replay-session health gate, or return-to-live path.

Next implementation slice is deliberately ordered: (1) change the EPG selection model to retain the canonical programme plus provider IDs and add tests for UI-to-store identity mapping; (2) capture the exact current LIVE target, health SessionKey, stable channel key, and source key on the UI thread; (3) resolve on the existing background worker with a per-request cancellation token and reject stale results; (4) only then implement replay handoff using the existing confirmed-release and decoder-ownership barriers. No replay control should be shown as playable before steps 2–4 are wired and tested.

The current PR's GitHub Actions build is green, but that is a compile/build result only. It does not establish replay runtime behavior, provider availability, or Android 9 / D6 device success. No APK release or device validation is claimed by this audit.


## Re-audit at current Stage 4 head ea367aa (2026-12-03)

This section supersedes stale statements in earlier audit sections where the current branch has since added runtime setup and source identity support.

Verified on the current head:

- `MainActivity.initializeReplayRuntime()` constructs the Room-backed `ReplayProviderCapabilityStore`, binds `RoomM3uCatchupSourceLookup` to the capability and channel DAOs, registers `M3uCatchupProviderResolver.RESOLVER_ID`, and creates `ReplayResolutionCoordinator`. Initialization failure leaves replay unavailable without blocking live TV.
- The M3U lookup uses the explicit `playlistSourceId` on the capability row and requires exactly one matching backup route. Missing, disabled, legacy-unmapped, unsupported, and ambiguous mappings fail closed.
- The EPG store already exposes `getWindowWithProviderIds()`, backed by the Room LEFT JOIN projection, and the coordinator already exposes `resolveProgramme()`.
- The EPG UI still calls `EpgProgrammeStore.getWindow()`, returning only canonical `EpgProgrammeEntity` rows. Selecting a row opens a detail dialog only. The provider-enriched projection and resolver are not connected to that UI callback.
- No production call site currently constructs `ReplayPlaybackRequest` from a selected programme. No resolved request is consumed by the existing live playback owner, and no replay stop/failure/back restoration path exists.

The current head workflow run 47149958597 completed successfully. Its job passed unit tests, universal APK build, universal/ABI APK validation, and upload of universal, arm64, and armv7 artifacts. This is CI evidence only; it is not a replay-service test or Android 9 / D6 device validation.

### Immediate next code boundary

Do not expose a playable replay action yet. The next production change must replace the EPG list's entity-only selection state with a stable selected-programme model that retains the canonical programme identity and provider-specific IDs from `getWindowWithProviderIds()`. It must prove the selected list index maps to the exact Room projection row after normalization/merge, including programmes with no provider ID and programmes with conflicting IDs. Only after this identity mapping is tested should the UI capture the live `SessionKey` and route snapshot and start cancellable background resolution. The handoff remains blocked until the same existing decoder release/ownership path can consume and later restore a replay session.

The PR remains Draft. Stage 4 remains incomplete; Stage 5 VOD catalogue expansion remains out of scope.


## Re-audit at Stage 4 head baf6ffd (2026-12-03)

This update supersedes the earlier programme-selection gap description above where it says the UI still calls `getWindow()`. The current `MainActivity.showEpgProgrammes()` already loads the provider-enriched canonical programme rows through `EpgProgrammeStore.getWindowWithProviderIds()`. The selected list item therefore retains the provider-scoped IDs needed by `ReplayResolutionCoordinator.resolveProgramme()`; this identity-enrichment step must not be reimplemented.

The remaining production gap at this exact head is narrower:

1. The programme detail callback still only displays title/time/description and has no replay action.
2. No request-scoped cancellation token is created for a selected programme, and no captured LIVE target / `PlaybackHealthGate.SessionKey` / stable channel key / exact source key is validated after asynchronous resolution.
3. `ReplayPlaybackRequest.create()` still has no production call site.
4. The handoff policy is present but not connected to MainActivity. Media3 release is confirmed synchronously through `releaseMedia3Confirmed()`; LibVLC release is asynchronous and only its `finishLibVlcRelease()` callback establishes completion or terminal quarantine. A replay start must wait for both applicable release paths and the existing `DecoderOwnership` gate; a request must never interpret `releaseLivePlayerSafely()` returning as proof that LibVLC is idle.
5. Existing live Media3 analytics, watchdog, and failover callbacks are explicitly LIVE-target scoped. Replay must not accidentally reuse those callbacks as if a REPLAY target were LIVE, nor create a parallel decoder owner or recovery manager.

The correct next implementation boundary is the detail-selection-to-request transition: capture the current top-level LIVE session, health key, stable channel key, and normalized current source key on the UI thread; create a per-selection cancellation token; resolve the selected provider-enriched programme on the existing worker; discard completion if the Activity/session/route/selection has changed; then construct the immutable `ReplayPlaybackRequest`. Do not expose a playable replay action until the existing engine-release and decoder-ownership barriers can consume that request and the REPLAY target has its own first-frame/stable-health handling.

This is a source-level re-audit and continuity correction only. No production replay handoff, playback, or device validation is claimed.


## Re-audit at Stage 4 head 5df78c7 (2026-12-03)

This update supersedes the earlier statements in the baf6ffd section that the programme detail callback has no replay action, that no request-scoped cancellation exists, and that `ReplayPlaybackRequest.create()` has no production call site.

Verified directly in the current `MainActivity.java`:

- `showEpgProgrammes()` loads provider-enriched rows with `EpgProgrammeStore.getWindowWithProviderIds()`; selecting a programme opens its detail dialog and exposes **检查回看源**.
- `resolveReplayRequestForProgramme()` captures the exact current LIVE top-level session, health `SessionKey`, stable channel key, and normalized source endpoint key before background work.
- Resolution runs on the existing serial worker, uses a per-request cancellation token and generation, resolves only eligible provider candidates, and calls `ReplayPlaybackRequest.create()` for the matching provider.
- The UI completion rejects stale/cancelled results if the Activity, top-level session, health session, selected channel, or exact source route changed.
- A successfully resolved request is retained as `preparedReplayRequest`, but the UI explicitly states that playback is not switched yet. This is correct fail-closed behavior, not a completed replay feature.

The remaining integration gap is now specifically the request-consumption boundary:

1. `ReplayPlaybackHandoffPolicy` and its `beginReplayTarget()` / `mayRestore()` methods have no call sites in `MainActivity.java`.
2. `releaseMedia3Confirmed()` is synchronous and quarantines on failure/timeout; `finishLibVlcRelease()` is the asynchronous LibVLC batch completion point. There is no single replay-specific barrier currently collecting all applicable teardown results before a REPLAY target can be published.
3. The existing decoder ownership gate must be checked after all applicable release callbacks, not inferred from `releaseLivePlayerSafely()` returning or from one engine being idle.
4. No replay endpoint is yet passed to the existing serialized playback lifecycle, and no REPLAY first-frame/health confirmation, end/failure/back teardown, or exact-route live restoration is wired.
5. Existing LIVE-target watchdog/analytics/failover callbacks must remain scoped to LIVE. Replay must not be started by mutating the live channel's backup list, routed through VOD history/panel, or implemented as a third player.

### Next implementation slice

Implement one narrow replay handoff coordinator at the existing MainActivity playback-owner boundary. It must capture the exact prepared request and LIVE target; register every applicable engine teardown with `PlaybackReleaseBarrier` before starting releases; fail closed on any unconfirmed release or decoder quarantine; after the barrier succeeds, revalidate Activity/lock/session/route and atomically call `ReplayPlaybackHandoffPolicy.beginReplayTarget()`; then start the endpoint through the existing serialized decoder owner. Do not add a new player instance. Add lifecycle tests for stale resolution, release failure, cancellation during release, replay first-frame timeout, end/failure/back, and exact original route restoration before enabling playback in the UI.

The current head CI run 47189993368 is still in progress at the time of this audit: unit tests are running; APK build, ABI validation, and artifact uploads have not yet started. No CI pass, replay playback, or Android 9 / D6 device validation is claimed here.


## Re-audit at Stage 4 head f8ca79c (2026-12-03)

This update supersedes the older audit sections above that describe the programme UI, replay request construction, or playback handoff as absent. Those sections were accurate at their recorded historical heads, but are no longer an accurate description of the current branch.

Verified directly in the current source:

- `MainActivity.showEpgProgrammes()` reads provider-enriched rows using `EpgProgrammeStore.getWindowWithProviderIds()`. Programme details expose **检查回看源**; this is a source-check action, not a claim that every channel supports catch-up.
- `resolveReplayRequestForProgramme()` captures the exact current LIVE authority session, live health `SessionKey`, stable channel key, and normalized source endpoint before asynchronous resolution. It uses a request cancellation token/generation, checks configured provider eligibility and bounded failover on the existing worker, creates an immutable `ReplayPlaybackRequest`, and rejects completion if Activity, session, health, channel, or route changed.
- `startReplayPlayback()` consumes only the exact prepared request, verifies the captured LIVE origin, registers Media3 and LibVLC teardown tickets before releasing either engine, and publishes REPLAY only after the complete release barrier and decoder ownership checks succeed.
- Replay has a dedicated Media3/LibVLC playback path and replay-specific first-frame/health watchdogs. It does not route through the VOD player or mutate the LIVE channel's backup list.
- `finishReplayPlayback()` validates the captured replay handoff/session/health identity, waits for the replay release barrier, and restores only the exact originating channel/source if still eligible. A newer LIVE/VOD intent suppresses old restoration.
- On background stop, `cancelReplayRuntimeState()` increments the replay handoff generation, clears pending replay/LIVE continuation state, and records only a LIVE-resume intent. `onStart()` waits for decoder release/ownership availability before resuming; it does not revive the REPLAY player. Existing policy tests cover stale generation, lifecycle admission, release-pending, and release-failed cases.
- The newest regression test additionally asserts that a failed native release barrier cannot resume a queued LIVE tune. Latest head is `f8ca79c3c32cdf62201602edfb86708c3701fa1f`.

CI evidence: both Push run 47232112008 and PR run 47232101945 completed successfully. Unit tests, Universal APK build, Universal/ARM64/ARMv7 validation, and all three artifact uploads passed. This proves automated build/test success only.

### Remaining Stage 4 acceptance gaps

1. No known-good real M3U catch-up provider/channel has yet been configured and verified end-to-end from programme selection through returned endpoint, actual video frame, advancing timeline, and audible audio. Resolver success is not playback proof.
2. No physical Android 9 / 当贝 D6 replay test has been reported. Do not claim device acceptance.
3. Verify repeated user actions and background/foreground transitions on a real device, including rapid replay exit -> LIVE tune -> VOD takeover, and confirm no stale route or decoder overlap.
4. Keep the PR Draft until provider and device acceptance evidence exists. Stage 5 VOD expansion remains out of scope.

The code path is now integrated; the remaining work is real provider/runtime acceptance and any defects those tests expose, not another redesign of the already-wired programme-to-replay path.
