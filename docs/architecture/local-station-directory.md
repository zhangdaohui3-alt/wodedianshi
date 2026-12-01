# Local station directory module

## Reference-derived design

The FeiFan TV APK static-analysis record confirms a TVBox-style channel framework
and an EPG asset with 534 records. Each EPG record carries a stable TV ID,
an EPG ID, channel-name aliases and a logo mapping. This is a useful model for
identity and metadata normalization. It is **not** evidence that those 534
records form a complete provincial/city/county channel directory, nor that any
stream is currently playable.

The app's local-station directory should therefore combine:
- independently collected channel catalogue feeds;
- stable station identity and alias metadata;
- province/city placement derived only from unambiguous evidence;
- EPG identity and programme metadata;
- logo aliases;
- multiple independently health-scored playback routes.

## Identity and deduplication rules

1. A station name is not sufficient evidence to merge two local stations.
2. Prefer a stable provider tvg-id when available and trustworthy.
3. Otherwise use an explicit province + city + meaningful station label.
4. Reject contradictory province/city evidence and ambiguous shared pinyin.
5. Never merge generic genre labels such as 新闻综合 or 综合频道.
6. HD/SD/4K suffixes and feed-specific aliases should not create duplicate
   station identities when the underlying station is otherwise established.
7. A classification is not a playback verification. Source probing and actual
   decoder playback remain separate health dimensions.

## Directory hierarchy

The future catalogue model supports:
- national / central;
- provincial / autonomous-region / municipality;
- prefecture-level city;
- county / district / county-level city;
- Hong Kong, Macau and Taiwan;
- international region/country.

County-level entries must be admitted from explicit metadata or a validated
directory record. Do not guess a county from a shared place name.

## User experience

- Default local directory can show all resolved local stations.
- Province selection filters locally and immediately; no network request is
  required just to switch a saved category.
- City selection is nested under the selected province.
- Duplicate source records become routes under one station, not duplicate rows.
- Missing/ambiguous region metadata is retained in an "unclassified review"
  pool rather than silently discarded or shown under the wrong province.
- Search can find a station by canonical name, alias, EPG ID or locality.
- The UI must show only one focus target per station row and visibly indicate
  remote-control focus.

## Current implementation step

LocalStationDirectoryPolicy extracts a safe province/city/station identity
from existing normalized metadata and delegates geographic vocabulary to the
existing ChannelNamePolicy. It does not fabricate a station list. Focused
tests cover English/Chinese aliases, generic labels, conflicting geography,
shared pinyin ambiguity and quality suffix normalization.

Next stages:
1. Add a durable station-directory table separate from live route records.
2. Add an importer that records provenance and per-feed update status.
3. Reconcile aliases and EPG IDs into station identities without deleting
   unresolved candidates.
4. Build province/city navigation over the local Room snapshot.
5. Add feed coverage, duplicate and missing-region diagnostics.
