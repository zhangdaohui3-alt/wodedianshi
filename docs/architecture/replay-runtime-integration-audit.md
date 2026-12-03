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
