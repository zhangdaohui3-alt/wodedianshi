# Replay provider resolver registry

This is the provider plug-in boundary after `ReplayRequestPolicy` accepts a bounded programme window.

## Flow
1. Build a request from the EPG programme and channel replay capability.
2. Reject non-ready requests before invoking any provider.
3. Dispatch by the capability's explicit stable `resolverId` to exactly one registered URL adapter; retain the EPG `providerId` separately for programme identity, failover ordering, and diagnostics.
4. Convert provider exceptions and empty/malformed results into typed failures.
5. Accept only absolute HTTP(S) URLs with a host, no embedded credentials, and a bounded length.
6. Hand the resolved endpoint to the shared playback coordinator; this registry never creates a player.

## Extension model
Each provider implements `ProviderResolver`. New providers are registered without changing the registry. Duplicate resolver IDs fail at construction so configuration mistakes cannot silently select an arbitrary provider. Provider calls are synchronous at this pure-Java boundary; production adapters must execute network work off the UI thread and apply their own timeout/cancellation policy.

## Safety and scope
URL shape validation is not proof that a stream exists, is authorized, or can be decoded. No endpoint is fetched here. Token-bearing query strings are preserved. Failures intentionally return no endpoint. This module does not yet connect to the EPG repository, provider configuration storage, or Media3/VLC playback.
