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

## Blocking identity mismatch

The persisted `BackupSourceEntity` has channel ID and URL, but no stable
playlist/provider source ID. Its `scopesJson` values are catalogue scopes
(`china`, `global`, `custom`, `geo:...`), not unique provider identities.
They must not be repurposed as provider IDs.

Consequently, a Room-backed `SourceLookup.find(providerId, channelId)` cannot
currently select the exact M3U source safely. Choosing the first route, matching
by channel name, or treating a geographic scope as a provider would risk
resolving a programme against the wrong broadcaster's catch-up template.

## Identity domains must remain separate

There are two different identities in this flow and they must not be conflated:

- `playlistSourceId`: stable identity of the M3U feed that supplied a playback route.
- `epgProviderId`: stable identity of the EPG provider that supplied the programme identity.

The current replay capability row is keyed by `epgProviderId + channelId` and stores a `resolverId`. That is not, by itself, enough to identify which M3U feed's catch-up template should be used. Passing the EPG provider ID directly into a lookup over playlist routes is only valid if an explicit, validated mapping exists; equal-looking strings are not proof of identity.

The runtime mapping must therefore be explicit and durable: EPG provider/channel capability -> selected playlist source identity -> exact channel route + its catch-up metadata. If this mapping is absent, stale, or maps to more than one route, resolution returns unsupported/ambiguous and produces no playback URL. Do not derive playlist identity from mutable feed order, display name, catalogue scope, or a guessed URL hash. Built-in feeds need declared stable IDs; user-added feeds need a persisted generated ID that survives URL edits.

## Required implementation contract

1. Give every imported playlist/feed a stable source identity independent of
   its URL, display name, and geographic catalogue scope.
2. Persist that identity on each source route alongside catch-up attributes.
   Preserve it through indexed playlist records, staged snapshots, Room writes,
   partial refresh/merge, complete snapshot replacement, and Room reads.
3. Resolve `providerId + channelId` only when exactly one eligible route belongs
   to that provider and has valid catch-up metadata. Ambiguous matches fail
   closed; never guess.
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
  the selected provider's route.
- Duplicate routes for one provider are treated as ambiguous unless a stable
  route identity disambiguates them.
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
