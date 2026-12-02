# XMLTV EPG ingestion boundary

## What this stage implements

- A bounded SAX-based XMLTV parser with secure processing enabled.
- DTD declarations, external general entities, external parameter entities and
  external DTD loading are disabled; unsupported security features fail closed.
- XMLTV source channel IDs must be mapped explicitly to stable application channel
  IDs. Display names are never guessed into channel identities.
- Programme start/stop timestamps accept the XMLTV 14-digit timestamp with optional
  numeric UTC offset. An offset-less timestamp uses an explicitly supplied fallback
  timezone, never the device default.
- Invalid intervals and missing titles are counted and rejected. Unmapped channel
  rows are counted separately.
- Programme count is bounded to 100,000 by default; the input stream is capped at 64 MiB.
- Individual titles and descriptions are capped at 4,096 and 16,384 characters respectively; oversized fields fail closed instead of growing memory without limit.
- Parsed rows flow through EpgProgrammePolicy for
  deterministic normalization and duplicate reconciliation.

## Deliberate boundaries

This is an ingestion component, not a network downloader, scheduler, database
repository, or replay resolver. A future provider adapter must supply trusted input,
the explicit channel-ID mapping and timezone policy. The caller owns and closes the
InputStream. A later persistence stage must use bounded retention and coordinate
Room migrations after the TVBox source registry migration.

EPG rows alone never imply catch-up playback. ReplayWindowPolicy checks the channel's
declared capability and retention window; a provider-specific resolver must still
return a real endpoint before the UI offers replay.
