# VOD catalogue admission

## Display rule

A VOD card may enter the visible catalogue, cache, or favorites only when it has a direct HTTPS playback candidate. Metadata-only results (for example, Apple/Wikipedia title records) are not playback entries and must not occupy catalogue space.

The retired Library of Congress provider is excluded from discovery. Existing cached and favorited `loc:` records are filtered at read time so upgrades do not keep displaying them.

## Verification boundary

A direct HTTPS URL is a candidate, not proof of playback. Before a source is considered fully healthy, runtime validation must separately establish that the response is media rather than an HTML/error body, that the media container/playlist is structurally valid, and that the target device can render sustained audio/video. HTTP success alone is insufficient.

Temporary network failures and region restrictions must be distinguished from permanent source removal. A transient timeout should trigger recheck/backoff, not permanent deletion.

## Quality policy

Do not use catalogue size as a success metric. Prefer current, relevant, well-described titles and genuine HD/4K evidence. Exclude low-value legacy archive material from primary shelves. Never infer 4K from a title string alone.
