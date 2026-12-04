# M3U catch-up resolver adapter

This adapter implements explicit M3U catch-up modes through
`M3uCatchupTemplatePolicy` and is registered under resolver ID
`m3u-catchup-template`. EPG provider identity remains a separate key.

## Supported modes

- `default`: `catchup-source` is a complete HTTP(S) archive URL template.
- `append`: `catchup-source` is appended to the exact live URL as a query.
- `shift`: expands to the standard SIPTV-style
  `?utc={utc}&lutc={lutc}` query and appends it to the exact live URL.
  The adapter selects `?` or `&` according to the existing live URL.

Supported placeholders include `{utc}`, `{utcend}`, `{lutc}`,
`{duration}`, `{duration:X}`, `{offset:X}`, calendar tokens
`{Y}`/`{m}`/`{d}`/`{H}`/`{M}`/`{S}`, formatted UTC tokens, and
provider-owned `{catchup-id}` where a real provider programme ID exists.
Unknown placeholders, invalid divisors, unsafe schemes, missing templates,
and synthetic internal IDs used as provider catchup IDs fail closed.

## Explicitly not supported yet

Flussonic and Xtream Codes auto-generated URL modes are not implemented.
They require provider-specific URL construction and stream-format rules;
they must not be treated as aliases for `default` or `append`. Kodi plugin
URLs are also not accepted as playback endpoints: this app supports validated
HTTP(S) media URLs and does not execute remote add-ons or scripts.

The injected `SourceLookup` must return the exact source variant for the
provider ID and channel ID pair. A missing source, ambiguous route,
unsupported mode, or invalid template returns no endpoint. The adapter does
not infer a URL, call an undocumented commercial API, create a player, or own
playback/recovery.

This is a resolver implementation and unit-test slice only. Production
programme selection, request cancellation/session validation, and handoff into
the existing MainActivity playback lifecycle remain required integration work.
Keep PR #879 in draft until those paths are wired and verified.
