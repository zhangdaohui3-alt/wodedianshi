# YingShiCang 3.7.8 migration

## Source of truth
- Upstream project: LuckyWDGS/YingShiCang
- Exact upstream commit: `ae135af216f41ce5ed6b49b4d43c2815ecf21cbe`
- User-supplied archive: `LuckyWDGS-YingShiCang-v3.7.8-1-gae135af.zip`
- Vendored source path: `third_party/yingshicang-3.7.8/`
- Migration branch: `migration/yingshicang-3.7.8`
- Policy: preserve the upstream application as a distinct business branch. Keep its pages, settings, source management, Spider/runtime integrations, resources and required dependencies. Do not replace these with newly written equivalents.

## Verified upstream inventory
- 1,460 files in the extracted archive: 803 Java, 489 XML, 33 Python, 20 HTML/JS/CSS, 5 AAR and 1 JAR.
- Gradle modules: `:app`, `:catvod`, `:chaquo`, `:quickjs`.
- TV and mobile product flavors are defined in the upstream app.
- Upstream package namespace: `com.fongmi.android.tv`; upstream applicationId: `com.yingshicang.player`.
- Upstream minSdk 24, targetSdk 36, compileSdk 37, Java 21, Gradle 9.9.3 and AGP 9.5.3.
- No `.so` files are present in the archive. The Media3/MPV/FFmpeg runtime is assembled separately by `scripts/build_media3.py` from the pinned source trees and native build scripts.
- Five bundled AARs are retained in `app/libs`; their provenance, API floor and license notices require review before packaging.
- Upstream project license is GPL-3.0; retain the full license and notices.

## MyTV integration baseline
- The migration branch now includes the latest live baseline from `fix/7.53-live-startup-room-state-order` (merge commit `daec459595f037e4f410caf57fe38e692f5b57dc`); live code is not modified by the source import.
- Host applicationId/namespace: `com.wodedianshi.tv`.
- Host compileSdk 36, minSdk 23, targetSdk 28, Java 17.
- Host app already includes Media3 1.11.1, LibVLC 3.7.7, WorkManager, Room, CatVod/QuickJS-related code and a custom live MainActivity.
- Host and upstream must remain one installed MyTV app with three separate business entries; do not replace or merge the live activity.

## Work completed
- The supplied ZIP was found at `/mnt/data/LuckyWDGS-YingShiCang-v3.7.8-1-gae135af.zip`, passed `unzip -t`, and was extracted for inspection.
- A pinned GitHub Actions import job downloaded the exact upstream commit and committed the complete source tree to `third_party/yingshicang-3.7.8/`.
- The import job completed successfully (run 51282178140).
- The migration branch was merged with the latest live-fix branch before further integration work.

## Remaining integration gates
1. Review upstream Application/Activity/manifest initialization and all Gradle modules.
2. Convert/host the upstream app as an isolated feature library without changing upstream business behavior; namespace and resource collisions must be resolved explicitly.
3. Integrate upstream CatVod, Chaquopy and QuickJS modules while preventing duplicate/conflicting host runtime classes.
4. Reconcile custom Media3/MPV artifacts and native source builds with the host Media3/LibVLC stack; do not silently downgrade or substitute the upstream playback engine.
5. Verify every dependency and manifest component on Android 9/API 28; keep the app installable on Dangbei D6 ARMv7.
6. Build, run automated tests, inspect APK ABI/size and install/launch smoke tests. No D6 playback claim until a real-device test is performed.

## Current status
- Complete upstream source tree is vendored and pinned.
- Gradle integration and host launch entry are not yet complete.
- No APK has been built from this migration branch and no D6 test has been performed.
