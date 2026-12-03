# M3U catch-up resolver adapter

This adapter implements the already-supported explicit M3U default and append
catch-up template forms through the existing M3uCatchupTemplatePolicy. It is
registered under resolver ID m3u-catchup-template; EPG provider identity
remains a separate key.

The injected SourceLookup must return the exact source variant for the provider
ID and channel ID pair. A missing source, unsupported mode, or invalid template
returns no endpoint. The adapter does not infer a URL, call an undocumented
commercial API, create a player, or own playback/recovery.

This is a resolver implementation and unit-test slice only. Production
registration, EPG selection/callsite, persistence of the exact source mapping,
and handoff into the existing MainActivity playback lifecycle remain separate
required integration work. Keep PR #879 in draft until those paths are wired
and verified.