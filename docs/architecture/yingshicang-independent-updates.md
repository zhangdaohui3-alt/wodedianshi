# YingShiCang Independent Upgrade Architecture

Status: approved direction; implementation is staged and must not be represented as complete until each gate passes.

## Decision

YingShiCang is a separately versioned, separately installed Android application/plugin, launched from the MyTV "YingShiCang Settings" entry. It is not a Gradle library merged into the MyTV APK for the final independent-upgrade design.

- MyTV live TV, ordinary VOD, and YingShiCang remain three independent business areas.
- YingShiCang keeps its upstream UI, settings, data model, Spider/runtime, source management, and playback stack wherever practical.
- MyTV exposes only a small, versioned integration contract. No direct compile-time dependency on YingShiCang implementation classes is allowed in the final state.
- Updating YingShiCang must not require rebuilding or reinstalling MyTV unless the shared contract itself changes.
- YingShiCang remains independently launchable and independently upgradeable under its own applicationId and signing identity.

## Integration contract

Use Android intents/deep links as the initial stable boundary, compatible with Android 9 / API 28:

1. MyTV launches the installed YingShiCang package using an explicit package-scoped intent.
2. MyTV checks installation and plugin contract version before launch; if absent or too old, it shows a clear install/update message.
3. Playback handoff uses a versioned intent contract with action, URI, MIME type, and optional HTTP headers / title / subtitle metadata. Do not pass implementation objects or serialize internal database entities.
4. The YingShiCang app keeps its own playback engine as the fallback. Shared MyTV playback is an optional capability negotiated by contract version, never a hard dependency.
5. No cross-module writes to another business area's private preferences, database, or files.

A bound service/AIDL contract is deferred unless a proven use case requires bidirectional state or long-lived streaming. Prefer the simplest reliable Android API 28-compatible mechanism.

## Independent update flow

- Publish a signed YingShiCang APK with its own monotonically increasing versionCode and versionName.
- The update manifest reports plugin package ID, version, minimum host-contract version, minimum Android API, ABI coverage, APK URL, checksum, and release notes.
- The settings page checks the manifest, verifies package ID/version/checksum, and invokes Android's package installer for user-confirmed installation.
- Preserve the installed version until the package installer successfully replaces it; never delete the working installation before update.
- Updates must be signed with the same YingShiCang signing key as the installed package. A signing-key mismatch must stop the update and explain the issue.
- Support ARMv7 and ARM64, and retain minSdk <= 28 for the Dangbei D6 baseline.
- If a release requires a newer host contract or Android API, do not offer it to incompatible MyTV installations.

## Migration gates

1. Inventory all direct host-to-YingShiCang references, merged manifest entries, shared resources, generated API 28 shims, native libraries, and dependency ownership.
2. Build YingShiCang as a standalone application without removing or weakening any current MyTV playback capability.
3. Define and test the intent contract on API 28, including remote-control launch/back behavior and playback handoff.
4. Remove the embedded :ysc-app dependency only after the standalone APK and host launch path both pass CI and device testing.
5. Add the settings-page version checker and user-confirmed installer flow.
6. Verify upgrade from an older signed YingShiCang APK to a newer one, rollback-safe failure behavior, and independent MyTV live/VOD operation.
7. Only then declare independent upgrade complete.

## Non-goals

- Do not merge live TV, ordinary VOD, and YingShiCang business logic.
- Do not rewrite mature YingShiCang features or replace its player without measured playback benefit.
- Do not assume that a successful Gradle build proves Android 9 device compatibility.
- Do not install an upstream YingShiCang APK over MyTV; the standalone plugin must use its own package ID and signing identity.
- Do not silently update or force-install APKs without the user's confirmation.
