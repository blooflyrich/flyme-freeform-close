# 项目实时工作进度文档 (`flyme-freeform-close`)

## 1. 当前项目快照（实时状态）

- **项目名称**：`Flyme小窗外点关闭 (S24U)`（包名 `com.flymeclose.s24`）
- **Git 分支与版本**：`main`（已同步 `v1.2.2` 及 Tag `v1.2.2`）
- **当前版本**：`v1.2.2`（`versionCode = 7`，`versionName = "1.2.2"`）
- **更新时间**：`2026-12-12`
- **构建产物**：`app/build/outputs/apk/release/app-release.apk`（`2,442,668` 字节 / 约 `2.33 MB`）
- **实机状态**：三星 Galaxy S24 Ultra（`SM-S9280`，One UI / Android 16）已通过无线 ADB `install -r` 覆盖安装 `v1.2.2 (versionCode=7)`，单实例 `com.flymeclose.s24:freeform_probe` 与前台保活服务 `FreeformGuardService`（`foregroundId=2401`）运行正常。

---

## 2. 版本演进总览

| 版本 | Git 状态 | 核心里程碑与改动摘要 |
| :--- | :--- | :--- |
| `v1.1.0` | `115f638`（已提交） | 初版公开释放：Shizuku + 4 边透明遮罩、`ITaskStackListener`、基础软键盘避让、快捷磁贴、前台保活。 |
| `v1.2.0` | `897a293`（已提交） | 贴边暂存自动暂停、软键盘收起无缝恢复、初版热路径优化。 |
| `v1.2.1` | 随 `v1.2.2` 合并提交 | CyIME / 第三方输入法精确高度解析（`mGivenVisibleInsets` / `mGivenContentInsets` / `touchable region`）、`window displays` Display #0 `mImeControlTarget`（`requestedVisibleTypes`）与 `InsetsSource type=ime` 快速收起感知、键盘收起后 `220ms` 窗口边界复检。 |
| `v1.2.2` | 已提交（Tag `v1.2.2`） | 8 项深度性能优化全量落地 + Android 16 单窗模式实机安全审计与自动回退 + `ShizukuFreeformClient` `BINDING` 卡死修复 + 贴边拉回 `65ms` 唤醒突发轮询与收窄优化 + 亮屏 `resume` 强制补推修复。 |

---

## 3. `v1.2.2` 已完成改动清单（含补丁）

### 1. 遮罩层 GPU / 图层优化与 Android 16 实机审计（`MaskOverlayManager.kt`、`MaskGeometryCalculator.kt`）
- **1A（`WILL_NOT_DRAW` 修复）**：`applyMaskBackground` 透明态执行 `background = null; setWillNotDraw(true)`，调试红罩执行 `setBackgroundColor(bgColor); setWillNotDraw(false)`；实机 `SurfaceFlinger` 验证 `frame=1`（挂载后零重绘）。
- **1B（单窗合并尝试与 Android 16 实机安全审计）**：实现 `SingleMaskView`（`FlymeCloseMask_SINGLE`）+ `OnComputeInternalInsetsListener`（`TOUCHABLE_INSETS_REGION = 3`）单窗模式与 4 窗自动回退；S24U Android 16 实机审计发现单窗模式存在两项系统硬阻断：
  1. `alpha=0.01f` 时 `InputDispatcher` 因 `window opacity=0.0100021 is below the threshold` 丢弃外部点击；
  2. 即使扣空 `touchableRegion`，全屏 `frame=[0,0][1440,3120]` 仍导致小窗洞内点击触发 `obscured by FlymeCloseMask_SINGLE` 并被标记 `FLAG_WINDOW_IS_OBSCURED`（`f=0x1`），影响金融类应用防劫持校验。
  - **结论**：生产开关锁定 `ENABLE_SINGLE_WINDOW_MODE = false`（使用优化后的 4 窗口模式，保留单窗代码备查）。

### 2. 自适应降频轮询 + 贴边拉回 `65ms` 唤醒突发补丁（`FreeformUserService.kt`）
- **自适应轮询策略**：无小窗且监听器就绪 = `0ms`（兜底 `1500ms`）；正常小窗活跃期 = `300ms`，连续 ≥ 3s 无变化平滑退避至 `800ms`；贴边挂机常态 = `1300ms`；软键盘激活期 = `85ms`。
- **贴边拉回防穿透补丁**：实机定位到 One UI 拉回贴边小窗时，`onTaskFocusChanged` 后需约 `248ms` 才由 `LaunchParamsPersister: saveFreeformBounds` 落盘屏内坐标，原单次 `45ms` 防抖触发过早导致落入 `1300ms` 盲区。新增 `EDGE_DOCK_WAKE_POLL_MS = 65L`、`EDGE_DOCK_WAKE_WINDOW_MS = 1200L` 唤醒突发窗口，并通过 `shouldTriggerEdgeDockWake()` 收窄为仅在贴边小窗自身交互（`!previousFocused && currentFocused` 获焦、已获焦状态下的 `TaskStackListener` 回调或几何边界变化）时开启，避免挂机期间底层切换全屏应用或亮屏 `resume` 误唤醒；拖回后恢复耗时从 `~1000ms` 降至 **`~62–90ms`**。

### 3. 键盘期快检平衡与流式 Dump 早停（`FreeformUserService.kt`、`ImeDumpParser.kt`、`ImeProbe.kt`）
- `IME_ACTIVE_POLL_MS` 调优为 `85L`；
- `extractDisplayImeLines()` 采集到 Display #0 的 `mImeControlTarget=` 与 `InsetsSource type=ime` 后停止字符串匹配，并继续排空管道至 EOF，避免 `binder.dump()` 写端触发 Broken Pipe。

### 4. 息屏彻底注销 `ITaskStackListener` + 亮屏补推 + 突发回调合并（`FreeformUserService.kt`、`TaskStackListenerBridge.kt`）
- `setPollingPaused(true)` 注销监听器并清零唤醒窗口，亮屏 `resume` 重新注册监听器并执行 `refreshStateInternal(forceBroadcast = true)`（配合 `nextSnapshotTimestampMs()` 保证强制广播时 `timestampMs` 单调递增，绕过 `StateFlow` 同值去重，确保无锁屏/几何未变场景也能稳定恢复遮罩）；
- 使用 `AtomicBoolean` 合并短时连发回调（有小窗 `45ms` / 无小窗 `80ms`），与 `delayedRefreshFuture`（`60ms` 关窗复检 / `220ms` 键盘收起复检）解耦。

### 5. `FreeformProbeEngine` 热路径剪枝（`FreeformProbeEngine.kt`）
- 去除 `fetchTaskObjects()` 的 `.filterNotNull()` 列表拷贝；
- 先以原始类型 `getInt`/`getBoolean` 过滤 `displayId != 0` 与 `!visible`，跳过约 90% 后台任务不再读取 `configuration`/`windowConfiguration`；
- `fallbackScreenW` 最多读取一次；热路径跳过未使用的 `childTaskIds` 反射（仅完整诊断接口保留）。

### 6. 消除主线程阻塞 Binder IPC 与状态机修复（`ShizukuFreeformClient.kt`、`IFreeformService.aidl`）
- `IFreeformService.aidl` 三个无返回值控制方法（`setFallbackPollIntervalMs`、`setPollingPaused`、`setLogStreamingEnabled`）标记为 `oneway void`；
- `onServiceConnected` / `bind` / `unbind` / `setPollingPaused` 全部切至单线程 `ioExecutor` 异步执行；
- 新增 `@Volatile private var bindRequested` 修复真机复现的 `BINDING` 状态残留阻塞重连问题。

### 7. 通知 `PendingIntent` 缓存与静音跳过（`FreeformGuardService.kt`）
- `onCreate()` 缓存 `openPendingIntent` 与 `stopPendingIntent`；
- 前台服务启动后检测到应用通知关闭或 `freeform_guard_channel` 为 `IMPORTANCE_NONE` 时直接跳过 `notificationManager.notify()`。

### 8. 非视觉状态 IPC 过滤与触摸热路径优化（`FreeformWindowInfo.kt`、`FreeformUserService.kt`、`MaskOverlayManager.kt`）
- `FreeformWindowInfo` 新增 `sameOverlayGeometryAs()`，主界面不在前台（`!logStreamingEnabled`）时仅几何变化才广播 IPC，切回前台时主动补推快照；
- `MaskOverlayManager` 预缓存 `touchSlopSq` 替代 `hypot()`，`hideAllInternal()` 重复隐藏直接短路返回。

---

## 4. 测试与 S24 Ultra 实机验收记录

### 单元测试与构建验证
- **执行命令**：`./gradlew :app:testDebugUnitTest :app:assembleRelease --no-daemon`
- **结果**：全绿通过，**5 个测试套件共 25 项单测 0 失败**（0 errors、0 skipped）：
  - `FreeformWindowInfoTest`：2 项
  - `FreeformPollingPolicyTest`：3 项
  - `MaskGeometryCalculatorTest`：8 项
  - `ImeDumpParserTest`：8 项
  - `FreeformTaskSelectorTest`：4 项
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,442,668` 字节 / 约 `2.33 MB`）。

### S24 Ultra（Android 16）实机验证明细
- **正常小窗（`org.breezyweather`）**：优化 4 窗模式无 `Untrusted touch` 与 `FLAG_WINDOW_IS_OBSCURED` 告警，`frame=1`，外部点击关闭延迟 ~9–25ms。（注：系统设置 `com.android.settings` 带有 One UI 系统级 `mIsForceHiddenNonSystemOverlayWindow=true`，会强制隐藏所有第三方悬浮窗，属系统限制。）
- **贴边与拉回**：贴边后自动撤罩；500ms 慢速拖回在 `saveFreeformBounds` 后 ~90ms（`T+832ms`，优化前 `T+1863ms`）恢复遮罩，点开贴边悬浮球 ~62ms（`T+484ms`）恢复，立刻点外部稳定关闭不穿透。
- **CyIME 弹出与收起**：弹出后（`frame=[0,2029][1440,3120]`）TOP/LEFT/RIGHT 精准裁切在 `y <= 1991`（`2029 - 10dp`）；返回键收起后 400ms 内全 4 条遮罩含 BOTTOM `[0,2962][1440,3120]` 完整恢复，点击底部可正常关闭。
- **进程健康度**：覆盖安装后清理旧版残留 `freeform_probe`，仅留单实例服务进程。

---

## 5. 待办与后续规划

- [x] 整理 Git Commit（提交 `v1.2.1` + `v1.2.2`）并打 Tag `v1.2.2`
- [ ] 日常真实场景使用回归（重点观察贴边拉回手感、CyIME 连续打字与后台续航）
- [x] 配置 GitHub Actions 自动发版工作流（`.github/workflows/release.yml`）并触发 `v1.2.2` Release

---

## 6. 构建与实机覆盖安装约定

- **构建环境**：JDK 17、Android SDK（`compileSdk = 35`、`minSdk = 33`）。
- **验证命令**：`./gradlew :app:testDebugUnitTest :app:assembleRelease --no-daemon`。
- **实机升级安装**：使用 `adb install -r app/build/outputs/apk/release/app-release.apk`（不卸载重装），以保留 Shizuku 授权状态。
- **本机路径备忘**：如需配置本机 JDK / Android SDK / Gradle 缓存或无线 ADB 辅助脚本路径，请写入已被 `.gitignore` 忽略的 `LOCAL_ENV.md`。
