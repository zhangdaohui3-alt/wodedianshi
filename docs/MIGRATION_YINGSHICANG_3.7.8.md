# YingShiCang 3.7.8 migration

## Source of truth
- Upstream project: LuckyWDGS/YingShiCang
- Upstream revision supplied with the source archive: ae135af
- Archive: LuckyWDGS-YingShiCang-v3.7.8-1-gae135af.zip
- Migration policy: transplant the mature application as a distinct MyTV business branch; preserve upstream pages, settings, source management, Spider/runtime integrations, resources and required dependencies. Do not replace these systems with newly written equivalents.

## MyTV baseline inspected
- Repository: zhangdaohui3-alt/wodedianshi
- Baseline branch: main
- Staging branch: migration/yingshicang-3.7.8
- Root project currently includes only :app.
- Android namespace/applicationId: com.wodedianshi.tv
- compileSdk: 36; minSdk: 23; targetSdk: 28
- Java source/target compatibility: 17
- Current app dependencies include Media3 1.11.1 and WorkManager 2.10.1.

## Migration gates
1. Inventory the exact upstream Gradle modules, source sets, manifests, resources, native libraries, AAR/JAR dependencies, build scripts and licenses from the supplied archive.
2. Compare upstream package names, application IDs, SDK/toolchain requirements and dependency versions with MyTV.
3. Port the upstream application as an isolated business branch. Keep MyTV live and existing VOD boundaries intact.
4. Resolve only host integration and Android 9/API 28 compatibility issues; do not rewrite upstream business logic merely for stylistic consistency.
5. Build all intended ABIs, inspect APK contents and sizes, and run automated checks.
6. Only after the migration is complete and builds pass, prepare one consistent APK handoff for Dangbei D6 installation and playback verification.

## Current status
- Staging branch created from MyTV main.
- MyTV root build configuration inspected.
- The uploaded upstream ZIP is available in the conversation, but its full file inventory and contents have not yet been extracted into this branch.
- No upstream application source has been copied, no integration code has been committed, and no APK has been built from this migration branch.

## Important compatibility checks
- Verify every native .so and ABI; do not assume ARMv7/ARM64 support from Gradle configuration alone.
- Verify every dependency's minSdk and Java/Kotlin toolchain requirements against Android 9/API 28.
- Preserve upstream licensing notices and satisfy GPL-3.0 and dependency license obligations before distributing builds.
