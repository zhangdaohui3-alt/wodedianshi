# MyTV 4.0: two-feature product scope

## Final product boundary

The product has exactly two user-facing functions:

1. **直播** — live television, including movie channels grouped under live TV.
2. **TVBox 式影视入口** — one unified on-demand entry backed by compatible, user-configured content sources.

Everything else as a standalone feature is out of scope. This supersedes the self-built VOD catalogue, metadata movie browser, official-platform directory, and separate global movie catalogue.

## Keep

- Live channel browsing, search, categories, favorites, playlist import/export, and live playback.
- Live movie channels, inside the live channel model.
- One TVBox-style entry: source configuration, search, source-provided categories, aggregation/deduplication, route selection, and playback.
- Shared playback infrastructure: Media3 primary, LibVLC fallback, single decoder ownership, playback session authority, release barriers, health monitoring, bounded recovery, and source failover.
- Shared platform plumbing required by the two retained functions: networking, persistence, background scheduling, logging, crash protection, Android 9 and D-pad support.
- Minimal settings required to configure sources and maintain playback reliability.

## Remove

- Self-built movie/series catalogue and curated movie categories.
- Metadata-only movie discovery, poster catalogues, recommendation shelves, and legacy Commons/CCTV VOD harvesting.
- Standalone commercial streaming-platform directory and shortcuts, including 1905.
- Separate global movie catalogue.
- Parental-control and other independent feature screens/settings unless the user later explicitly restores them.
- Redundant menus, screens, jobs, dependencies, and storage used only by removed features.

Never delete shared playback, live-TV, or reliability infrastructure based only on a filename. Verify call sites and dependencies first.

## TVBox entry contract

- One visible entry called **影视入口**.
- Source configuration remains distinct from live M3U channel lists.
- Support documented/compatible source formats and APIs; source configuration is user-controlled.
- Search and categories are driven by configured sources, not hard-coded empty genres.
- Aggregate results, deduplicate titles, preserve source provenance and multiple legitimate routes.
- Do not show metadata-only, poster-only, trailer-only, or unresolved records as playable.
- Reuse the existing playback coordinator; never create a parallel player lifecycle.
- Do not bypass subscriptions, login, DRM, geo-controls, or provider restrictions.

## Migration sequence

1. Remove unrelated user-facing navigation and standalone directories.
2. Implement the TVBox source manager and adapter.
3. Connect the unified entry to search/aggregation and the existing playback handoff.
4. Remove legacy VOD catalogue, harvesting, metadata-only UI, and their exclusive jobs/storage after call-graph verification.
5. Remove remaining out-of-scope features and dead dependencies after confirming no shared dependency.
6. Run unit tests, CI, and build checks. Real-device Android 9 playback requires separate actual device testing.

## Work completed on feature/4.0-tvbox-entry

- Added this product-boundary and migration specification.
- Removed the standalone commercial-platform shortcut from the settings UI and deleted OfficialMovieNavigation.java.
- Removed the obsolete "正版平台" tab from the legacy VOD dialog. The dialog itself is still legacy and is **not** a TVBox implementation.
- Deleted unused metadata-only classes `VodMetadataSearch` and `VodTitleRecord`, plus the test that existed only for the removed record. These classes had no call sites in MainActivity.
- Removed the settings shortcuts for the global movie catalogue and parental-control screens. The underlying legacy VOD and parental-control implementation has not yet been fully deleted.

## Remaining known work

- MainActivity still contains the legacy vodDialog(), VOD catalogue discovery, and a separate VOD player path. Do not claim these have been removed.
- The TVBox source import, CMS parser/client, and multi-source search aggregation are now implemented as code, but visible search results and playback are not yet connected to the unified playback session.
- The independent parental-control classes and MainActivity lifecycle hooks have since been removed in a later commit; a full Gradle build is still required to verify the entire project.
- No APK build, CI run, or real-device validation is claimed by these commits.


## 2026-12-04 源码调用链复核（本轮实查）

复核分支：`feature/4.0-tvbox-entry`。本轮重新读取了当前分支的 `MainActivity.java` 和相关策略类；以下是源码现状，不代表功能已迁移。

### 已确认的旧点播耦合

- 直播分类按钮仍直接调用 `vodDialog()`；该弹窗仍是旧自建目录，并非 TVBox。
- `vodDialog()` 打开时会暂停直播主播放器；关闭时依据 `resumeLiveAfterVod` 再调用 `startCurrentSource()`。因此旧点播弹窗与直播播放器存在明确交接关系，不能仅删除弹窗方法而不替换会话交接。
- 旧点播有独立的 `ExoPlayer vodPlayer`、`startVodPlayback()`、点播进度/历史/收藏和独立控制界面。它尚未接入统一的 Media3/LibVLC 播放会话协调链路。
- 旧目录仍调用 CCTV/CNTV 专用目录解析、Commons 搜索和旧分类建议；这些不属于 TVBox 源适配器。
- `VodCachePolicy`、`VodGridNavigationPolicy`、`VodResultMergePolicy`、`CctvVodCategoryPolicy` 仍有 MainActivity 调用点，当前不能只删除策略文件或测试。

### 已确认的家长锁残留

- 设置入口此前已移除，但 `MainActivity` 仍创建并持有 `ParentRemoteLockManager`，并在生命周期回调中启动/停止或关闭它。
- 本地儿童锁逻辑仍被点播入口、播放入口和生命周期使用；`ChildLockPolicy` 仍有真实调用点。
- 因此“用户可见入口已移除”不等于“家长锁代码已退出”。后续必须先拆除 MainActivity 中的锁状态、弹窗、计时和生命周期调用，再删除 Manager/Policy/Test/文档；不能留下悬空引用。

### 本轮清理决策

本轮不做盲目删除：先保留上述仍有调用点的类，避免造成编译失败或播放器回归。下一阶段按以下顺序实施：

1. 先建立 TVBox 源配置解析和 CMS XML/JSON 适配器，完成 fixtures 与单元测试。
2. 将 TVBox 播放请求交给现有统一播放会话入口，验证播放/退出/直播恢复的交接边界。
3. 用 TVBox 源管理与搜索替换旧 `vodDialog()`，不保留自建电影分类和自建电影目录。
4. 删除旧点播独立播放器、CCTV/Commons 自建目录、旧缓存/网格/合并策略及专属测试。
5. 单独移除本地/云端家长锁的 MainActivity 生命周期、计时和 UI 逻辑，再删除对应实现、测试和说明文档。

本轮没有修改播放器或 MainActivity 源码，没有运行 Gradle 构建，没有生成 APK，也没有进行当贝 D6 真机验证。


## 2026-12-04 独立家长控制模块退出

本轮在 4.0 分支实际移除了独立家长控制功能及其运行依赖：

- 从 `MainActivity` 移除本地儿童锁密码、时段限制、每日时长统计、锁屏弹窗与前后台计时器。
- 移除云端家长锁管理器初始化、轮询/生命周期钩子、管理员锁屏覆盖层，以及对遥控器按键和返回键的拦截。
- 清除播放入口、频道切换入口对儿童锁状态的拦截，避免已经退出的功能继续影响直播播放。
- 删除 `ChildLockPolicy`、`ParentRemoteLockManager`、`ParentRemoteLockPolicy` 及对应单元测试和专属说明文档。

本轮源码变更已提交到 `feature/4.0-tvbox-entry`。删除前核对了 MainActivity 中的初始化、播放入口、按键分发与生命周期引用；提交后还需执行完整 Gradle 编译和测试，确认无遗漏引用。用户数据中历史儿童锁偏好键不会再被读取，但本轮没有主动清除 SharedPreferences 中的旧键值。

这轮没有移除 TVBox 入口所需的直播播放器、频道管理、播放恢复或后台直播源更新能力。旧自建点播目录和独立 VOD 播放器仍待 TVBox 替换后拆除。


## 2026-12-04 TVBox adapter implementation update

The following implementation has now been committed to `feature/4.0-tvbox-entry`:

- `TVBoxSourcePolicy`: initial allowlist for CMS types 0/1/4, HTTP endpoint validation, and playback-URI candidate checks.
- `TVBoxConfigParser`: parses a TVBox `sites` JSON array, validates required fields, preserves search flags and safe per-site headers, and skips unsupported/invalid/duplicate entries.
- `TVBoxSourceStore`: persists only a configuration containing at least one supported CMS site.
- `TVBoxCmsRequestBuilder`: builds conventional list and keyword-search requests while preserving existing query parameters.
- `TVBoxCmsResponseParser`: parses common CMS JSON and MacCMS-style XML responses, retaining separate play lines and episodes.
- `TVBoxCmsClient`: performs bounded HTTP requests with connect/read timeouts and a 2 MiB response cap.
- `TVBoxSearchCoordinator`: searches enabled sources concurrently through a caller-owned executor, returns partial results on timeout, groups matching titles, and retains distinct source candidates. Metadata-only records are excluded.
- MainActivity now exposes a **管理源** dialog to paste, validate, and save TVBox JSON source configuration.

Important remaining boundary:

- The source manager currently imports and saves configuration; it does not yet display live CMS search results.
- The search coordinator is implemented but not yet wired into the visible TVBox results page.
- The legacy `vodDialog()`, its self-built catalogue and its separate `vodPlayer` remain. They must not be represented as migrated or deleted.
- TVBox playback has not yet been routed through the single playback-session authority. Do not start TVBox media through the legacy independent VOD player as a shortcut.
- Unit tests have been added for config parsing, request construction, XML/JSON response parsing, source policy, and result aggregation, but they have not been run in this environment.
- No Gradle build, APK generation, CI run, or Android 9 device validation is claimed.

Next implementation stage: connect the TVBox search coordinator to a dedicated source-driven results view, preserve source/line selection, then route the selected episode through the existing unified playback-session handoff before removing the legacy VOD player and catalogue.
