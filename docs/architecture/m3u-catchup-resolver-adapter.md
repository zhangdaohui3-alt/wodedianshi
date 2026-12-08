# M3U catch-up resolver adapter

This adapter implements explicit M3U catch-up modes through
`M3uCatchupTemplatePolicy` and is registered under resolver ID
`m3u-catchup-template`. EPG provider identity remains separate from the
playlist source identity and resolver identity.

## Supported modes

- `default`: `catchup-source` is a complete HTTP(S) archive URL template.
- `append`: expands a template and appends it to the exact live URL, preserving
  existing query parameters and placing new parameters before any fragment.
- `shift`: expands to the standard `?utc={utc}&lutc={lutc}` query.
- Flussonic modes: `flussonic`, `flussonic-hls`, `flussonic-ts`, and `fs`
  generate the documented relative-offset HLS or absolute-time MPEG-TS archive
  path from the exact live route.
- `xc`: generates the Xtream Codes timeshift route only for the recognized,
  unambiguous HTTP(S) live URL layout.

Supported placeholders include `{utc}`, `{utcend}`, `{lutc}`,
`{duration}`, `{duration:X}`, `{offset:X}`, calendar tokens
`{Y}`/`{m}`/`{d}`/`{H}`/`{M}`/`{S}`, formatted UTC tokens,
APTV/Kodi-style `\${(b)...}` and `\${(e)...}` programme-boundary tokens,
Unix-second timestamp tokens, and provider-owned `{catchup-id}` only when
the request carries a real provider programme ID. APTV formatted tokens use
the device timezone unless the template explicitly requests UTC.

Unknown placeholders, invalid divisors, unsafe schemes, missing templates,
ambiguous URL layouts, and synthetic internal IDs used as provider catch-up
IDs fail closed. Generated URLs retain the source route's query credentials
where the documented mode requires them; credentials are never inferred.

## Runtime integration

The production flow is wired through the existing Room-backed provider
capability lookup and `ReplayResolutionCoordinator`. Programme selection
captures the exact current LIVE session, channel key, and source endpoint key;
resolution runs off the UI thread and late/cancelled results are rejected.
A prepared immutable `ReplayPlaybackRequest` is handed to the existing
MainActivity playback owner. Replay starts only after the shared Media3 and
LibVLC release barrier succeeds and decoder ownership is reacquired. End,
failure, and back/exit paths release through the same barrier and restore the
origin LIVE route only while its identity and authority remain valid.

This integration is not proof that a provider is configured or that its
archive endpoint is reachable. The adapter does not call undocumented
commercial APIs, infer account/channel identities, execute remote add-ons or
scripts, or bypass subscription/DRM restrictions. A resolver result is not
playback proof.

## Acceptance boundary

- Unit tests cover template expansion and fail-closed URL validation.
- Automated build/test results must be checked against the exact current
  branch head; earlier successful runs do not validate later commits.
- End-to-end acceptance still requires a known-good, authorized catch-up feed
  and channel, with returned endpoint, rendered video frame, advancing
  timeline, and audible audio verified.
- Android 9 / 当贝 D6 real-device acceptance remains separate and must not be
  inferred from CI or APK validation.
