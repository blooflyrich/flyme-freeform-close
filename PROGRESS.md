# 项目实时工作进度文档 (`flyme-freeform-close`)

## 1. 当前项目快照（实时状态）

- **项目名称**：`Flyme小窗外点关闭 (S24U)`（包名 `com.flymeclose.s24`）
- **Git 分支与版本**：`main`（已提交 `v1.3.0` 及 Tag `v1.3.0`）
- **当前版本**：`v1.3.0`（`versionCode = 8`，`versionName = "1.3.0"`）
- **更新时间**：`2026-12-14`
- **构建产物**：`app/build/outputs/apk/release/app-release.apk`（`2,454,352` 字节 / 约 `2.34 MB`）
- **验证状态**：8 个单测套件共 34 项单元测试全绿通过（0 errors、0 skipped），`:app:lintDebug` 与 `:app:lintRelease` 均 0 错误；**S24 Ultra（`SM-S9280` / Android 16）已通过无线 ADB `install -r` 覆盖升级到 `v1.3.0 (versionCode=8)` 并实机验收通过**。

---

## 2. 版本演进总览

| 版本 | Git 状态 | 核心里程碑与改动摘要 |
| :--- | :--- | :--- |
| `v1.1.0` | `115f638`（已提交） | 初版公开释放：Shizuku + 4 边透明遮罩、`ITaskStackListener`、基础软键盘避让、快捷磁贴、前台保活。 |
| `v1.2.0` | `897a293`（已提交） | 贴边暂存自动暂停、软键盘收起无缝恢复、初版热路径优化。 |
| `v1.2.1` | 随 `v1.2.2` 合并提交 | CyIME / 第三方输入法精确高度解析（`mGivenVisibleInsets` / `mGivenContentInsets` / `touchable region`）、`window displays` Display #0 `mImeControlTarget`（`requestedVisibleTypes`）与 `InsetsSource type=ime` 快速收起感知、键盘收起后 `220ms` 窗口边界复检。 |
| `v1.2.2` | `1c1e85c`（已提交） | 8 项深度性能优化全量落地 + Android 16 单窗模式实机安全审计与自动回退 + `ShizukuFreeformClient` `BINDING` 卡死修复 + 贴边拉回 `65ms` 唤醒突发轮询与收窄优化 + 亮屏 `resume` 强制补推修复。 |
| `v1.3.0` | 已提交（Tag `v1.3.0`） | Release 固定签名框架 + `ci.yml` PR 门禁 + Tag/`versionName` 校验；`UserService` 断连退避重连 + 通知栏联动 + 关闭失败恢复 + 解锁恢复 + 旋转防错位 + 跨线程安全 + 清理单窗死代码 + 抽离手势识别器与 9 项新单测 + 抗压缩路线图 [ROADMAP.md](ROADMAP.md)。 |

---

## 3. `v1.3.0` 已完成改动清单（本地构建与校验全绿）

1. **Release 签名框架与 CI 质量门禁（`app/build.gradle.kts`、`.gitignore`、`.github/workflows/ci.yml`、`.github/workflows/release.yml`）**：
   - 支持本地 `keystore.properties` 或 CI Secrets（`RELEASE_KEYSTORE_BASE64` / `RELEASE_KEYSTORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD`）固定签名，未配置密钥时平滑回退 `debug.keystore`；
   - 新增 PR/Push 门禁 `ci.yml`（`:app:testDebugUnitTest` + `:app:lintDebug`）；发版工作流增加 Tag 与 `versionName` 一致性校验、`:app:lintRelease` 门禁并在 Release 说明注明签名模式；
   - 修复 [FreeformTileService.kt](app/src/main/java/com/flymeclose/s24/tile/FreeformTileService.kt) API 33 兜底分支的 `StartActivityAndCollapseDeprecated` Lint 报错。
2. **稳定性与并发加固（`FreeformProbeEngine.kt`、`ReconnectBackoffPolicy.kt`、`ShizukuFreeformClient.kt`、`FreeformGuardService.kt`）**：
   - `FreeformProbeEngine` 补齐 `initLock` 双检锁与反射缓存 `@Volatile`，消除 Binder `closeTask()` 与轮询线程的竞态；
   - 新增 `ReconnectBackoffPolicy`（`1s → 2s → 5s → 10s → 15s`），`ShizukuFreeformClient.onServiceDisconnected` 与绑定失败后自动退避重连（区分主动 `unbind()`）；
   - `FreeformGuardService` 联合订阅 `connectionState`，断连/重连/锁屏时实时同步通知栏与撤罩状态，不再假阳性显示「监控中」；
   - 点击外部调用 `closeTaskById` 返回 `false` 时，立即刷新状态并调用 `clearCloseCooldown(taskId)` 重新恢复遮罩；
   - 接入 `Intent.ACTION_USER_PRESENT` + `KeyguardManager.isKeyguardLocked`，锁屏通知亮屏不再误唤醒探针，解锁后再恢复；
   - 屏幕方向或可用宽高Dp变化时先撤罩并双阶段（即时 + `220ms`）异步刷新坐标，消除旋转错位。
3. **代码瘦身、纯逻辑抽离与测试补齐（`MaskOverlayManager.kt`、`MaskTapGestureRecognizer.kt`）**：
   - 清理 `MaskOverlayManager` 中约 320 行已停用的全屏单窗模式死代码，并缓存 `Settings.canDrawOverlays` 检查（5 秒周期或无视图/异常时复查）；
   - 抽离纯 Kotlin `MaskTapGestureRecognizer` 与 `CloseCooldownTracker`，新增 `MaskTapGestureRecognizerTest`（6 项）、`ReconnectBackoffPolicyTest`（1 项）、`FreeformGuardStatusTest`（2 项）单元测试。
4. **防上下文压缩工程化文档（`ROADMAP.md`、`PROGRESS.md`、`README.md`）**：
   - 新增轻量交接锚点 [ROADMAP.md](ROADMAP.md)，固化架构红线、分版本协作规范与 `v1.4.0` 新对话接力提示词。

---

## 4. `v1.2.2` 已完成改动清单（归档）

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

### `v1.3.0` 构建与单测验证（`2026-12-14`）
- **执行命令**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease --no-daemon`（全 D 盘构建，`C:\Users\lanxi\.gradle` 未创建）
- **单元测试**：全绿通过，**8 个测试套件共 34 项单测 0 失败**（0 errors、0 skipped）：
  - `FreeformWindowInfoTest`：2 项
  - `FreeformPollingPolicyTest`：3 项
  - `MaskGeometryCalculatorTest`：8 项
  - `MaskTapGestureRecognizerTest`：6 项（`v1.3.0` 新增）
  - `ImeDumpParserTest`：8 项
  - `FreeformTaskSelectorTest`：4 项
  - `ReconnectBackoffPolicyTest`：1 项（`v1.3.0` 新增）
  - `FreeformGuardStatusTest`：2 项（`v1.3.0` 新增）
- **Lint 门禁**：`:app:lintDebug` 与 `:app:lintRelease` 均 **0 errors**。
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,454,352` 字节 / 约 `2.34 MB`）。

### `v1.3.0` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-14`）
- **覆盖升级与权限保留**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=8`、`versionName=1.3.0`）；`SYSTEM_ALERT_WINDOW: allow` 与电池优化白名单均完好保留，`FreeformGuardService`（`foregroundId=2401`）正常运行。
- **广播注册核验**：`dumpsys activity broadcasts` 确认 `FreeformGuardService` 进程动态注册 `SCREEN_OFF`、`SCREEN_ON`、`USER_PRESENT`。
- **正常小窗 4 窗遮罩与外点关闭**：以 `org.breezyweather`（自由窗口 `[115, 1399 - 1339, 2959]`）实测挂载 `FlymeCloseMask_TOP/BOTTOM/LEFT/RIGHT`（无 `SINGLE`），`input tap 720 700` 后小窗立刻关闭且 4 条遮罩全部撤除。
- **UserService 异常断开自动重连**：在 `MainActivity` 未处于前台时 `kill` 活跃的 `:freeform_probe`（`PID 30337`），3 秒内自动退避重连拉起新实例（`PID 30789`）；重新打开自由小窗后 4 条遮罩正常恢复并成功外点关闭；收尾清理了升级前遗留的旧版 `:freeform_probe`（`PID 22140`），仅保留单实例守护与单实例探针。

### `v1.2.2` S24 Ultra（Android 16）实机验收基准（保留参考）
- **正常小窗（`org.breezyweather`）**：优化 4 窗模式无 `Untrusted touch` 与 `FLAG_WINDOW_IS_OBSCURED` 告警，`frame=1`，外部点击关闭延迟 ~9–25ms。（注：系统设置 `com.android.settings` 带有 One UI 系统级 `mIsForceHiddenNonSystemOverlayWindow=true`，会强制隐藏所有第三方悬浮窗，属系统限制。）
- **贴边与拉回**：贴边后自动撤罩；500ms 慢速拖回在 `saveFreeformBounds` 后 ~90ms（`T+832ms`，优化前 `T+1863ms`）恢复遮罩，点开贴边悬浮球 ~62ms（`T+484ms`）恢复，立刻点外部稳定关闭不穿透。
- **CyIME 弹出与收起**：弹出后（`frame=[0,2029][1440,3120]`）TOP/LEFT/RIGHT 精准裁切在 `y <= 1991`（`2029 - 10dp`）；返回键收起后 400ms 内全 4 条遮罩含 BOTTOM `[0,2962][1440,3120]` 完整恢复，点击底部可正常关闭。
- **进程健康度**：覆盖安装后清理旧版残留 `freeform_probe`，仅留单实例服务进程。

---

## 5. 待办与后续规划

- [x] 完成 `v1.3.0` 代码、测试、Lint 门禁、签名框架、`ROADMAP.md` 固化与无线 ADB 实机安装验收
- [x] 提交 `v1.3.0` Git Commit / Tag（可按需配置 `keystore.properties` / GitHub Secrets 后推送发版）
- [ ] **开启新对话实施 `v1.4.0`**（详细清单与接力提示词见 [ROADMAP.md](ROADMAP.md)，包含应用排除白名单、默认开启的多小窗共存暂停开关、状态栏/导航栏避让、主界面与权限引导重构）
- [ ] **后续 `v1.5.0`**（详细清单见 [ROADMAP.md](ROADMAP.md)，包含关闭动作可选、震动反馈、设置页受限提示与 FAQ、全量中英文国际化）

---

## 6. 构建与实机覆盖安装约定

- **构建环境**：JDK 17、Android SDK（`compileSdk = 35`、`minSdk = 33`）。
- **验证命令**：`./gradlew :app:testDebugUnitTest :app:assembleRelease --no-daemon`。
- **实机升级安装**：使用 `adb install -r app/build/outputs/apk/release/app-release.apk`（不卸载重装），以保留 Shizuku 授权状态。
- **本机路径备忘**：如需配置本机 JDK / Android SDK / Gradle 缓存或无线 ADB 辅助脚本路径，请写入已被 `.gitignore` 忽略的 `LOCAL_ENV.md`。
