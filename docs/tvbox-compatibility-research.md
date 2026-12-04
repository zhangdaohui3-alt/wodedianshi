# TVBox compatibility research and implementation boundary

## Goal

Implement the useful, interoperable TVBox source workflow inside MyTV 4.0 without importing another app's private implementation or creating a second playback stack.

Research is protocol-level: inspect public source configuration formats, documented API conventions, and observable request/response shapes. Reimplement compatible behavior from the documented contract.

## Publicly documented configuration model

A common TVBox configuration has top-level fields such as:

- `sites`: on-demand source definitions.
- `parses`: optional playback resolver definitions.
- `flags`: source playback-line identifiers.
- `spider` / `jar`: optional dynamic crawler package references.
- `lives`: sometimes present in combined configurations, but MyTV keeps live playlists separate from VOD source configuration.

A site commonly includes `key`, `name`, `type`, `api`, `searchable`, `quickSearch`, `filterable`, `changeable`, `ext`, `header`, and optional `jar`.

Common site types documented by TVBox variants:

- `0`: XML CMS API.
- `1`: JSON CMS API.
- `3`: Spider/crawler plugin.
- `4`: JSON API variant with encoded extension/filter parameters.

The exact semantics vary across forks. Do not assume every fork uses identical request parameters or response envelopes.

## MyTV implementation strategy

### Phase A — safe interoperable subset

1. Import a user-provided JSON config by URL or local file.
2. Parse and validate `sites`, preserving source key, display name, API type, API URL, headers, extension data, and capability flags.
3. Support documented HTTP CMS types first: XML type 0 and JSON types 1/4, each behind a dedicated adapter.
4. Implement source homepage, category/filter, detail, and search request/response mapping only after fixtures establish the exact variant contract.
5. Keep each source isolated: bounded connect/read timeouts, response-size limits, cancellation, per-source error state, and no global UI failure when one source fails.
6. Normalize results into one internal model while retaining source key, source title, source category, episode/line identifiers, headers, and original playback URI.
7. Aggregate and deduplicate only after preserving provenance; allow a user to choose a source/line when duplicates have multiple playable routes.
8. Send the selected resolved URI and headers to the existing shared playback coordinator.

### Phase B — intentionally not loaded as executable plugins

Type 3 Spider/JAR support can load third-party executable code (for example, through a dynamic class loader). This is not equivalent to parsing JSON and carries a materially different security and stability risk.

Do not download and execute arbitrary JARs, JavaScript, or Python extensions in the initial implementation. First support the common HTTP API subset. A later plugin sandbox would require explicit threat modelling, signing/trust policy, permission boundaries, resource limits, and isolation; it must not be smuggled into the basic source importer.

### Playback boundary

A source adapter may return a media URI, request headers, and optional documented line/flag metadata. It must not create its own player, circumvent provider login/subscription checks, defeat DRM, or bypass geographic/provider restrictions. All playback remains under the existing MyTV player/session/release/recovery lifecycle.

### Correctness rules

- A metadata title, poster, or trailer is not a playable result.
- A source being reachable does not prove a particular item is playable.
- A parser response is not proof of successful decode or sustained playback.
- Show an item as playable only after a real media route is resolved and passes the app's validation gate; final proof still requires actual playback.
- A failed source is isolated and reported; never silently substitute a different title.
- Preserve source identity and route provenance in logs and user-facing route selection.

## Research references

- CNShanJu/TVBoxOS-Mobile public interface analysis documents subscription decoding, site fields, CMS requests, and Spider/JAR dispatch: https://github.com/CNShanJu/TVBoxOS-Mobile/blob/main/doc/接口解析.md
- TVboxorg/TVbox documents public source-list aggregation and connectivity probing: https://github.com/TVboxorg/TVbox
- jackzxops/TVBOX public configuration documentation describes `sites`, `parses`, `lives`, site types, headers, and source capabilities: https://github.com/jackzxops/TVBOX/blob/main/docs/CONFIG.md

These references are protocol research only. MyTV must implement its own adapters and tests; do not copy code or assume source lists are reliable or authorized.
