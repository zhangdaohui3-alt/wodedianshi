# Replay playback handoff contract

`ReplayPlaybackRequest` is the immutable boundary between a successful replay
resolution and the app existing playback owner.

## Contract
- Created only from a resolved coordinator result and the exact provider-specific eligibility record.
- Provider identity must match; resolver identity remains separate from EPG provider identity.
- Carries original programme bounds and retention-clipped replay bounds separately.
- Revalidates an absolute HTTP(S) endpoint with a host and no embedded user-info credentials.
- Binds the request to the live PlaybackHealthGate session generation that initiated resolution.
- Uses a media identity that excludes the endpoint and its query string.

## Ownership
This value object creates no player, surface, thread, Activity, or recovery loop.
MainActivity remains the sole owner of decoder admission, Media3/VLC fallback,
health evidence, release barriers, and cancellation. A future UI callsite must
consume this request through that owner and restore live playback only after
the replay session is closed and decoder release is confirmed.

## Current boundary
The repository has no EPG/replay UI callsite and no verified provider catch-up
API contract. This adds the safe handoff value and tests, not a fabricated URL
or a second player.