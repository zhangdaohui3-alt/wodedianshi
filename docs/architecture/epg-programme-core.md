# EPG programme core

## Purpose

The new architecture currently has no EPG provider adapter, programme repository,
replay resolver, or playback coordinator. This stage establishes a provider-neutral
programme normalization boundary without pretending those integrations exist.

## Contract

- Every row must carry a resolved stable channel ID. A channel display name is not
  a safe substitute for identity.
- Programme timestamps are UTC epoch milliseconds.
- Empty channel/title values, negative starts, and non-positive intervals are rejected.
- Invisible formatting characters and repeated whitespace are normalized.
- Duplicate identity is resolved channel ID + start timestamp + normalized title.
  Different channels or different start times are never merged.
- Duplicate rows retain the latest reported end boundary and deterministic descriptive
  metadata; output is chronological and immutable.
- EPG presence does not imply catch-up availability. ReplayWindowPolicy remains a
  separate capability/retention check, and a provider resolver must still return and
  validate a real replay endpoint.

## Next integration stages

1. Add provider adapters with explicit timezone parsing and source provenance.
2. Persist programme rows with a bounded rolling retention policy and a schema
   migration coordinated after the existing TVBox source migration.
3. Add channel-level replay capability metadata and provider-specific replay endpoint
   resolution; never infer it from EPG rows.
4. Route replay as a distinct playback session through the shared playback lifecycle,
   preserving the live route and a one-action return-to-live path.
5. Expose replay controls only when a real endpoint has been resolved and validated.

This stage adds no Room schema change and no new playback engine. It is a pure Java
core that can be tested without Android, network access, or a physical device.
