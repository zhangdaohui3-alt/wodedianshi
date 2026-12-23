# YingShiCang whole-application integration

## Fixed upstream baseline

- Repository: https://github.com/LuckyWDGS/YingShiCang
- Branch at inspection: `main`
- Commit: `71c98c5e72ded91eead520f30cdbec0ae9fb2491`
- Release baseline present in this commit: 3.7.7, versionCode 133
- License: GPL-3.0 (retain upstream LICENSE, copyright notices, and corresponding-source obligations)
- Upstream app identity: namespace `com.fongmi.android.tv`, applicationId `com.yingshicang.player`
- Upstream modules: `:app`, `:catvod`, `:chaquo`, `:quickjs`

## Locked playback/native inputs

The following lock files were read from the fixed upstream commit and must travel with the imported code unchanged unless a deliberate upstream update is reviewed:

- `scripts/media3/sources.lock.json` blob: `b9c1157496454b5d3459ee76eb19330da0552286`
  - Media3 archive ref: `1.11.1`
  - AndroidX Media revision: `8c6678b657ede1e7883fc164ef73ed483c7796c3`
  - FongMi overlay revision: `3c2cbe8ac742c2fe15eff52f03eeb3b1b648848d`
  - archive SHA-256: `992e6e27c5d38c5a22d3ddb23be3f7d477e89c4a422a84441e7fb98371daae23`
- `scripts/native/sources.lock.json` blob: `a8c1e6d379cfd4f430e0433b00a383526fad91f7`
  - NDK: `30.0.16248370`
  - Android native API: 24
  - ABIs: `armeabi-v7a`, `arm64-v8a`
  - MPV, FFmpeg, libplacebo, uavs3d, dav1d, libass and FreeType revisions are pinned in that file.

## Build facts and compatibility gates

- Gradle wrapper: 9.9.3
- Android Gradle Plugin: 9.5.3
- JDK/source compatibility: Java 21
- compileSdk: 37; targetSdk: 36; minSdk: 24
- Media3 is not fetched as ordinary Maven Central binaries: the project expects the separately prepared local Media3 Maven repository produced by `scripts/build_media3.py`.
- MPV/FFmpeg and Media3 native libraries require the upstream native build/import workflow. Do not substitute empty placeholder native packages for release or device testing.
- minSdk 24 is necessary but not sufficient evidence for Dangbei D6 compatibility. API-28 runtime calls, 32-bit ARM native dependencies, codecs, installation, remote navigation and real playback remain explicit gates.

## Integration policy

1. Import the complete upstream application and its runtime modules as a coherent unit; do not recreate its screens or playback paths piecemeal.
2. Include upstream Live TV/EPG and VOD/depot/Spider/player behavior in the first integration pass. Compare the upstream live path with MyTV's existing live path before switching defaults. If a conflict or D6 regression appears, keep MyTV live playback intact while retaining the imported upstream live module for isolated validation.
3. Preserve MyTV-specific strengths only after the upstream app builds and runs: D6-focused behavior, existing live-source stability, and any verified user-facing improvements.
4. Do not bump the app's release version merely for this integration branch. Select a unique MyTV version only when the integrated build is ready for CI/device handoff.
5. Preserve upstream directory structure, source revisions, license texts, notices and patches so later upstream updates can be applied and audited.

## Verification gates (must not be conflated)

- Source integrity: imported tree matches the fixed upstream commit and both lock files.
- Build: upstream's documented checks pass; build both leanback and mobile as needed.
- ABI/package: produce and inspect ARMv7 and ARM64 artifacts; record package IDs, version, sizes and native library inventory.
- Runtime: verify API 28 install/launch, remote navigation, live channel/source switching, EPG, depot import, Spider execution, VOD detail/episode/line switching, first-frame readiness, seek and repeated open/close.
- Device acceptance: actual Dangbei D6 playback is required. CI, desktop build and emulator results are not device proof.

## MyTV integration base

This branch starts from MyTV PR #1145 head commit `d83419a9baa28dbf31ed2d2bf071b02757f2ecf0` (7.42 Spider QuickJS instance binding), whose PR base is `feat/7.41-spider-runtime-warning`. The 7.42 change is three commits ahead of that base. Do not treat the default `main` branch as containing the open 7.30–7.42 VOD work.


## Application identity and manifest merge findings

The fixed upstream `app/build.gradle` uses namespace `com.fongmi.android.tv` and applicationId `com.yingshicang.player`; MyTV currently uses namespace/applicationId `com.wodedianshi.tv`. A blind manifest or Gradle replacement would therefore change the installed app identity and would not be an in-place MyTV upgrade. The integrated app must retain the MyTV applicationId unless a separately named test build is intentionally produced. Database/preferences migration from MyTV's Room schema into YingShiCang's schema must be explicit; do not assume the two apps can share existing data.

The upstream manifest also adds permissions and components not present in MyTV, including storage-management, install-package, Wi-Fi multicast, media-playback foreground service, notifications, FileProvider, Startup provider, playback service, action receiver and crash activity. Merge only the components the imported feature set actually needs, check authorities after retaining MyTV's applicationId, and keep API-28-safe permission/runtime paths. Do not copy the upstream manifest wholesale.

## Concrete build-system delta

- MyTV currently uses AGP 8.13.2, compileSdk 36, Java 17, targetSdk 28, applicationId `com.wodedianshi.tv`, Media3 1.11.1, LibVLC 3.7.7 and a small two-module application.
- YingShiCang uses AGP 9.5.3, compileSdk 37, Java 21, targetSdk 36, Gradle 9.9.3, and four Gradle projects. Its Media3 is a patched `1.11.1-ysc` package built from its separately locked AndroidX/FongMi source; this is not binary-identical to MyTV's current Maven Media3 1.11.1.
- YingShiCang's `:chaquo` module builds Python 3.10 for both ARM ABIs; `:quickjs` and `:catvod` are first-class modules. Its native MPV/FFmpeg engine and patched Media3 must be built/imported as documented. Merely adding the three Gradle modules without their source assets, build scripts and native artifacts is not a complete port.
- Upstream README documents both `armeabi-v7a` and `arm64-v8a` release packages. This confirms intended ABI coverage, not that the imported tree has yet been built or tested on D6.

## Integration decision

Treat YingShiCang's app, CatVod, QuickJS, Chaquopy, patched Media3 and native engine as one upstream unit. The initial integration should preserve MyTV's package identity and visible product name, but use the upstream application flow and playback stack as the main application path. Keep MyTV's current live implementation available behind a compatibility/fallback route until upstream live channel loading, source switching, EPG and long-playback are proven on API 28 hardware. Do not merge two launcher activities or two competing playback services.


## CI run continuity

Both upstream verification and native-engine workflows use `cancel-in-progress: false`. Later documentation or workflow commits must not cancel an active build. Build completion is required before treating the import as runnable; a compile-only APK without the real MPV/FFmpeg native artifacts is not a playback-ready package.
