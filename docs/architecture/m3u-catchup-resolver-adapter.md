# M3U catch-up resolver adapter

This adapter implements explicit M3U catch-up modes through
`M3uCatchupTemplatePolicy` and is registered under resolver ID
`m3u-catchup-template`. EPG provider identity remains separate from the
playlist-feed identity used to select the exact live source route.

## Supported modes

- `default`: `catchup-source` is a complete HTTP(S) archive URL template.
- `append`: `catchup-source` is appended to the exact live URL as a query.
  Existing query parameters and URL fragments are preserved correctly.
- `shift`: expands to the standard `?utc={utc}&lutc={lutc}` query and appends
  it to the exact live URL, selecting `?` or `&` as appropriate.
- `flussonic`, `flussonic-hls`, `fs`: derive the documented relative HLS
  archive path from an explicit live HLS manifest URL.
- `flussonic-ts`: derives the absolute programme-start MPEG-TS archive path.
  The `fs` alias also recognizes a live path ending in `mpegts`.

Supported placeholders include `{utc}`, `{utcend}`, `{lutc}`,
`{duration}`, `{duration:X}`, `{offset:X}`, calendar tokens
`{Y}`/`{m}`/`{d}`/`{H}`/`{M}`/`{S}`, formatted UTC tokens, and
provider-owned `{catchup-id}` only when a real provider programme ID exists.
Unknown placeholders, invalid divisors, unsafe schemes, missing templates,
and synthetic internal IDs used as provider catch-up IDs fail closed.

## Explicit limitations

Xtream Codes auto-generated URL modes are not implemented. An explicitly
supplied, validated HTTP(S) URL template using supported placeholders can be
resolved; the adapter does not infer an account, username, password, stream
ID, or undocumented endpoint. Kodi plugin URLs are not accepted as playback
endpoints, and remote add-ons or scripts are never executed.

## Identity and runtime ownership

The injected `SourceLookup` must return exactly one source variant for the
EPG provider ID and channel ID through the persisted playlist-source mapping.
Missing mappings, duplicate/ambiguous routes, disabled capabilities,
unsupported resolver IDs, or invalid templates return no endpoint. The
resolver never chooses the first candidate or guesses a source from display
names, feed order, catalogue scope, or URL similarity.

The production Stage 4 path now connects the cached EPG programme list to
request-scoped background resolution, validates the captured LIVE session,
channel, and exact source route, and constructs an immutable
`ReplayPlaybackRequest`. `MainActivity` consumes that request through the
existing playback owner: it waits for both Media3 and LibVLC release results,
checks decoder ownership, publishes REPLAY authority, and runs replay-specific
health/watchdog handling. Replay end/failure then waits for replay teardown
before restoring only the original channel/source when that LIVE origin remains
valid. It does not route replay through the VOD player or mutate the live
channel's backup-source list.

This is implementation and CI evidence, not proof that any particular
provider endpoint works. A configured provider must still be verified through
actual programme selection, resolved URL, rendered frames, advancing playback
clock, and audio output. Android 9 / 当贝 D6 device acceptance remains
outstanding; keep PR #879 in Draft until provider and device acceptance exist.
