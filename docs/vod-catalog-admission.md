# VOD catalogue admission

## Display rule

A VOD card may enter the visible catalogue, cache, or favorites only when it has a direct HTTPS playback candidate and its current response passes a bounded media preflight. Metadata-only results (for example, Apple/Wikipedia title records) are not playback entries and must not occupy catalogue space.

The retired Library of Congress provider is excluded from discovery. Existing cached and favorited `loc:` records are filtered at read time so upgrades do not keep displaying them. Dated Internet Archive records earlier than 1980 are excluded from default shelves; an explicit title search may still retrieve a requested older title.

## Source discovery

The dedicated **开放授权电影** shelf uses a reviewed starter catalogue of eight Blender Open Movies. Each record carries a direct MP4 candidate, a Blender source page, a license label, and a license-evidence URL. Candidates are preflighted concurrently on the existing VOD metadata executor; they are not admitted solely because a repository lists them.

The Blender catalogue is intentionally small and animation-heavy. It proves a second, non-Internet-Archive source path and provides several genuine alternate encodes in the upstream source catalogue, but the current Android VOD item model still selects one encode per title. It does not yet satisfy the broader goal of a large modern feature-film catalogue or user-selectable quality variants.

Manual source submission and GitHub repository discovery must use the same admission boundary. A repository URL, metadata record, trailer, or third-party watch page is not itself a playable movie. Only reviewed/licensed direct media candidates may proceed to media preflight.

## Verification boundary

The preflight performs a bounded HTTPS GET/range request and rejects HTTP failures, HTML/JSON error bodies, malformed HLS/DASH manifests, and MP4/WebM responses without recognizable container signatures. This establishes only that the URL currently returns a recognizable media response. It does not prove the target device can decode it or sustain audio/video. The actual player must still confirm first frame, decoder formats, and sustained playback.

Temporary network failures and region restrictions must be distinguished from permanent source removal. A transient timeout currently fails admission for that catalogue pass; it should be retried with backoff rather than treated as proof that a title is permanently unavailable.

## Quality policy

Do not use catalogue size as a success metric. Prefer current, relevant, well-described titles and genuine HD/4K evidence. Exclude low-value legacy archive material from primary shelves. The 4K shelf requires source metadata dimensions of at least 3840×2160; title or filename labels alone do not qualify. The normal catalogue still selects a single best available file for each archive item; per-title multi-resolution selection remains a follow-up task.

## Live movie channels

Movie channels remain part of live TV, not the VOD catalogue. The live sidebar exposes a dedicated movie-live filter over the movie-category playlist, while VOD cards are admitted through the media-preflight path.
