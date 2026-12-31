# 项目实时工作进度文档 (`flyme-freeform-close`)

## 1. 当前项目快照（实时状态）

- **项目名称**：`Flyme小窗外点关闭 (S24U)`（包名 `com.flymeclose.s24`）
- **Git 分支与版本**：`main`（`v1.7.1` 已提交并推送 Tag `v1.7.1` 触发 GitHub Actions Release）
- **当前版本**：`v1.7.1`（`versionCode = 17`，`versionName = "1.7.1"`）
- **更新时间**：`2026-12-31`
- **构建产物**：`app/build/outputs/apk/release/app-release.apk`（`2,741,389` 字节 / 约 `2.61 MB`，正式 Release 签名）
- **验证状态**：17 个单测套件共 86 项单元测试全绿通过（0 failures、0 errors、0 skipped），`:app:lintDebug` 与 `:app:lintRelease` 均 0 错误；**S24 Ultra（`SM-S9280` / Android 16 / `CyIME`）实机验收通过（`FlymeCloseMask_LEFT/RIGHT` 覆盖至 `2021 = 2029 - 2dp`，`FlymeCloseMask_BOTTOM` 原地复用 `id=408117` 补齐 `[15, 3075][1425, 3120]`，收起后 `HANDLE` 正确恢复在 `BOTTOM` 之上，零崩溃零闪帧）**。

---

## 2. 版本演进总览

| 版本 | Git 状态 | 核心里程碑与改动摘要 |
| :--- | :--- | :--- |
| `v1.1.0` | `115f638`（已提交） | 初版公开释放：Shizuku + 4 边透明遮罩、`ITaskStackListener`、基础软键盘避让、快捷磁贴、前台保活。 |
| `v1.2.0` | `897a293`（已提交） | 贴边暂存自动暂停、软键盘收起无缝恢复、初版热路径优化。 |
| `v1.2.1` | 随 `v1.2.2` 合并提交 | CyIME / 第三方输入法精确高度解析（`mGivenVisibleInsets` / `mGivenContentInsets` / `touchable region`）、`window displays` Display #0 `mImeControlTarget`（`requestedVisibleTypes`）与 `InsetsSource type=ime` 快速收起感知、键盘收起后 `220ms` 窗口边界复检。 |
| `v1.2.2` | `1c1e85c`（已提交） | 8 项深度性能优化全量落地 + Android 16 单窗模式实机安全审计与自动回退 + `ShizukuFreeformClient` `BINDING` 卡死修复 + 贴边拉回 `65ms` 唤醒突发轮询与收窄优化 + 亮屏 `resume` 强制补推修复。 |
| `v1.3.0` | `68f7c28`（已提交，Tag `v1.3.0`） | Release 固定签名框架 + `ci.yml` PR 门禁 + Tag/`versionName` 校验；`UserService` 断连退避重连 + 通知栏联动 + 关闭失败恢复 + 解锁恢复 + 旋转防错位 + 跨线程安全 + 清理单窗死代码 + 抽离手势识别器与 9 项新单测 + 抗压缩路线图 [ROADMAP.md](ROADMAP.md)。 |
| `v1.4.0` | `9538328`（已提交，Tag `v1.4.0`） | 应用排除白名单（`<queries>` + 搜索勾选弹窗 + 一键排除最近小窗）、默认开启的多小窗共存自动暂停、状态栏/导航栏/手势条避让、分屏 `fallbackScreenW` 补全、`ImeProbe` Path 3 缓存 TTL 与打字静止期降频、主界面分层重构与 Shizuku/通知/自动恢复权限引导修复。 |
| `v1.5.0` | `4143dac`（已提交，Tag `v1.5.0`） | 外点动作 3 选 1（彻底关闭 / `moveTaskToBack` 退后台 / `minimizeTaskById` 收起悬浮图标）、轻震反馈开关、双击外部防误触（`DoubleTapGate`）、系统受保护窗口遮罩隐藏感知（`OverlayRestrictionProbe` + 状态卡片）、内置 FAQ 弹窗、全量中英文国际化（清理 `phase2_banner_*`）及 DeX/多屏边界诊断增强。 |
| `v1.5.1` | `5afcb41`（已提交，Tag `v1.5.1`） | 修复全面屏隐藏手势提示条模式下 `mandatorySystemGestures.bottom` 导致底部 `117px` 遮罩盲区（大尺寸小窗点击底栏穿透不关闭），补充回归单测并实机验证底栏拦截与上滑回桌面手势均正常。 |
| `v1.5.2` | 已提交（Tag `v1.5.2`） | 消除开小窗挂载延迟（移除首次挂载前 `window windows` 同步阻塞、收紧 `ITaskStackListener` 闲置防抖至 `25ms`、识别开窗过渡态 `isVisibleRequested`）并补全受限窗口同包状态刷新与诊断日志。 |
| `v1.6.0` | `3d9f911`（已提交，Tag `v1.6.0`） | 应用内检查更新、可选下载渠道（GitHub 直连 / 自定义 HTTPS 镜像 / 浏览器打开）、SHA-256 与包名校验以及 `FileProvider` 系统安装器自更新闭环。 |
| `v1.6.1` | `aad6a9b`（已提交，Tag `v1.6.1`） | 小窗开窗/外点关闭延迟优化（快路径 IME 探测、先派发关闭再撤罩、禁用遮罩过渡动画、冷却期满自动补挂）、`README` Releases 传送门与功能演示 GIF、以及正式 Release 固定签名全面启用（本机 + GitHub Actions）。 |
| `v1.6.2` | `aa2fcb9`（已提交，Tag `v1.6.2`） | **输入法收起穿透根治、关闭动画连点护盾、关闭后僵尸 IME 自愈与孤儿探针清理**：回退 Android 16 悬浮窗误报 `false` 的 `WindowInsets.isVisible(ime())` 乐观恢复；改用三段式 IME 退避轮询（`75ms / 120ms / 220ms`，`IME_FULL_REFRESH_MODULO = 8`）+ 收起双阶段复检（`60ms`/`220ms`）；保留 `View.GONE` 热槽位与 `BOTTOM` 优先恢复；新增 `PostDismissShieldTracker`（`220ms`）吸收关闭动画期间补点穿透；新增关闭后僵尸 IME 检测与服务端直调收起自愈（修复 FV 悬浮球返回失效与三星侧边栏消失）；保留 `ProbeProcessGuard` 启动清理孤儿 `:freeform_probe` 与 0 回调 `15s` 自退守护；同步更新 `README.md` 引导；66 项单测与 Lint 全绿并经 S24U 实机验收。 |
| `v1.7.0` | `3d4b191`（已提交，Tag `v1.7.0`） | **可选「小窗底部小白条（魅族手势）」**：默认关闭，开启后在小窗底边外侧正下方挂载第 5 独立窄胶囊悬浮窗 `FlymeCloseMask_HANDLE`（黑白双对比度 + 阻尼跟手拉长 + 轻震反馈），默认**下滑调用三星原生 `IMultiTaskingBinder.exitMultiWindow(tokenBinder, true)` 切换全屏**、**上滑收起为悬浮图标**（两方向均支持自定义为全屏/悬浮图标/关闭/退后台/无动作）；贴近底边/导航栏/手势区、超出屏幕外、软键盘弹出、贴边、白名单、多小窗及受保护页面时自动隐藏；76 项单测与 Lint 全绿并经 S24U 实机验收。 |
| `v1.7.1` | 已提交（Tag `v1.7.1`） | **软键盘弹出两处点击穿透几何缺口修复 + 探测性能优化**：保持 `WindowDisplay.imeInsets` 作为键盘可见性权威来源，独立解析单矩形 `touchable region`（不受 `mGivenVisibleInsets` 短路）并全链路透传 `imeTouchableBounds`；顶沿安全缓冲从 `10dp` 收紧至 `2dp`（异常/缺失自动回退 `10dp`），零新增悬浮窗复用 `Slot.BOTTOM` 原地补齐底部留空带（CyIME `[15, 3075][1425, 3120]`）；`ImeProbe` 改用 `dumpsys window InputMethod`（体积降 5.3x，带自动回退）+ `5000ms` 稳态缓存 TTL + `extractImeWindowBlock` 零 `trimStart()` 分配；86 项单测、`lintDebug`、`lintRelease` 全绿并经 S24U 实机验收。 |

---

## 3. `v1.7.1` 已完成改动清单

1. **精确 `touchable region` 解析与全链路透传（`ImeDumpParser.kt`、`ImeProbe.kt`、`FreeformWindowInfo.kt`、`FreeformUserService.kt`、`MainActivity.kt`）**：
   - 收紧 `touchableSingleRectRegex` 结尾锚点为 `(?=\s|$)`，明确拒绝多矩形 `SkRegion((...)(...))` / `SkRegion((...) (...))`；新增纯 Kotlin `ParsedImeTouchableState` 与 `parseWindowDumpForImeTouchableState()` / `parseWindowDumpForImeTouchableBounds()`（不受 `mGivenVisibleInsets`/`mGivenContentInsets` 短路，严格要求 `isVisible=true`、`mHasSurface!=false`、`mGivenInsetsPending!=true`、单矩形且 `l >= 0 && t >= 0 && r > l && b > t`）；
   - `FreeformWindowInfo` 保留 `imeBounds` 语义不变，新增 `imeTouchableBounds: Rect = Rect()`，同步更新 Parcel 读写（引入 `internal interface ParcelReader`/`ParcelWriter` 以便 JVM 单测覆盖全字段 Parcel 往返）、`sameVisualStateAs()`、`sameOverlayGeometryAs()`，并在 `FreeformUserService` 与 `MainActivity` 诊断面板完整透传展示。
2. **顶沿缓冲收紧至 `2dp` + 复用 `Slot.BOTTOM` 补齐底沿空白带（`MaskGeometryCalculator.kt`、`MaskOverlayManager.kt`）**：
   - 有有效且非全屏容器、非悬浮的 `imeTouchableBounds` 时，`IME_PRECISE_SAFETY_BUFFER_DP = 2`（S24U 600dpi 下约 `8px`），否则回退保守的 `IME_SAFETY_BUFFER_DP = 10`（约 `38px`）；
   - 当 `imeVisible && !isFloatingIme` 且 `imeTouchableBounds.bottom < navSafeBottom` 时，复用既有 `Slot.BOTTOM`：`aboveImeBottomStrip ?: belowImeBottomStrip`（小窗贴靠键盘上方时补齐 `[usableLeft, imeTouchableBounds.bottom][usableRight, navSafeBottom]`；小窗高位置远离键盘时保留上方空隙遮罩防止大空洞；`bottom >= navSafeBottom` 时与 `v1.7.0` 完全一致）；
   - `MaskOverlayManager.applySlot()` 在复用已有视图时改为先 `updateViewLayout` 再切换 `View.VISIBLE`，杜绝 `keepWarmWhenEmpty` 切换时闪帧。
3. **键盘弹出期间探测性能优化（`ImeDumpParser.kt`、`ImeProbe.kt`）**：
   - `ImeProbe` 新增 `dumpImeWindowBlock()` 优先传 `arrayOf("InputMethod")`（实测 S24U 从 `206 KB / 2072 行` 降到 `38.8 KB / 374 行`，降幅 **5.3x**），不支持名称过滤的 ROM 返回空且 `windows` 非空时自动回退；
   - 稳态 `touchableBounds` 缓存 TTL 设为 `TOUCHABLE_CACHE_TTL_MS = 5000L`（持续打字 dump 频次再降 80%；弹出/收起/`imeInsets` 变化即时失效，瞬态 `mGivenInsetsPending=true` 或失败仍保持 `200ms` 快速重试）；
   - `extractImeWindowBlock()` 改为 `firstNonWhitespaceIndex()` 零 `trimStart()` 临时子串分配，并在 `WINDOW MANAGER ` 顶层段头停止捕获（仍消费流至 EOF 防 `Broken Pipe`）。
4. **单元测试与版本号升级（`ImeDumpParserTest.kt`、`ImeBoundsCacheTest.kt`、`FreeformWindowInfoTest.kt`、`MaskGeometryCalculatorTest.kt`、`app/build.gradle.kts`）**：
   - 新增真实 `CyIME` step2 dump、`mGivenInsetsPending=true`、多矩形/缺失/空 `SkRegion()`、可见性/Surface/退化矩形守卫、`WINDOW MANAGER EXTENSION` 截断排水、`TOUCHABLE_CACHE_TTL_MS` 缓存校验、全字段 Parcel 往返、`2dp` 缓冲 + 底带 `[15, 3075][1425, 3120]`、无底带及高位置小窗保留测试；总计 **17 个测试套件 86 项单元测试全绿**；升级至 `versionCode = 17`、`versionName = "1.7.1"`。

### `v1.7.1` S24 Ultra（Android 16 + `CyIME`）无线 ADB 实机验收
- **`CyIME` 弹出态（`dumpsys input`）**：
  - `#17 InputMethod`：`[0, 2029][1440, 3075]`（层级最上，键盘打字优先）
  - `#19 FlymeCloseMask_RIGHT`：`[1316, 129][1425, 2021]`（`2021 = 2029 - 8px / 2dp`）
  - `#20 FlymeCloseMask_LEFT`：`[15, 129][175, 2021]`（`2021 = 2029 - 8px / 2dp`）
  - `#21 FlymeCloseMask_BOTTOM`：`[15, 3075][1425, 3120]`（精确补齐 `45px / 12dp` 底带，`id=408117`）
  - `FlymeCloseMask_HANDLE`：已隐藏，无新增第 5/6 悬浮窗。
- **`CyIME` 收起态（`dumpsys input`）**：
  - `#19 FlymeCloseMask_HANDLE` 正确重新挂载在 `#23 BOTTOM` 之上；`BOTTOM`（`id=408117`）/`LEFT`（`id=408118`）/`RIGHT`（`id=408120`）全部原地复用窗口实例平滑扩回，无销毁重建、无闪帧。

---

## 4. `v1.7.0` 已完成改动清单（归档）

1. **设置模型与 Shizuku 原生全屏动作（`OverlaySettingsRepository.kt`、`FreeformProbeEngine.kt`、`FreeformUserService.kt`、`ShizukuFreeformClient.kt`）**：
   - 新增 `HandleBarAction`（`NONE` / `REMOVE_TASK` / `MOVE_TO_BACK` / `MINIMIZE_BUBBLE` / `EXPAND_FULLSCREEN`）及持久化项 `bottomHandleEnabled`（默认 `false`）、`handleSwipeDownAction`（默认 `EXPAND_FULLSCREEN`）、`handleSwipeUpAction`（默认 `MINIMIZE_BUBBLE`）；
   - `FreeformProbeEngine` 缓存 `TaskInfo.token` (`WindowContainerToken.asBinder()`)，新增 `expandTaskToFullscreen()` 主路径调用实机验证通过的 `IMultiTaskingBinder.exitMultiWindow(tokenBinder, true)`（UID 2000 持有 `MANAGE_ACTIVITY_TASKS`，自带 One UI 原生 `CHANGE` 放大动画与 DeX 保护），并保留 `startActivityFromRecents` + `setLaunchWindowingMode(1)` 兜底；
   - `FreeformUserService.dismissTask()` 对 `DISMISS_ACTION_EXPAND_FULLSCREEN` 跳过关闭后僵尸 IME 自愈检测；`ShizukuFreeformClient` 新增 `performHandleAction()`。
2. **小白条几何计算、手势识别与独立悬浮窗（`MaskGeometryCalculator.kt`、`BottomHandleGestureRecognizer.kt`、`BottomHandlePillView.kt`、`MaskOverlayManager.kt`、`FreeformGuardService.kt`）**：
   - `MaskLayoutPlan` 新增 `handleBar: PixelRect?`（不影响原有 4 窗 `activeCount`/`activeRects()`）；仅在关闭 IME、底边未超屏且距离底部安全界（导航栏或最多 `14dp` 手势保留区）足够时挂载，并按小窗屏内可见宽度水平居中；
   - 新增纯 Kotlin `BottomHandleGestureRecognizer`（单指纵向主导判定、常规拖拽阈值 + 快速轻扫兜底、迟滞取消、`newlyArmed` 边缘触发与多指/取消保护）；
   - 新增 `BottomHandlePillView`（`76dp × 4dp` 全圆角双对比度胶囊：半透明白填充 + `1dp` 深灰细描边，激活时微宽提亮，调试红罩开启时以半透明蓝色标记热区）；
   - `MaskOverlayManager` 以独立窗口 `FlymeCloseMask_HANDLE` 挂载（`Slot.BOTTOM` 新增时强制重挂确保 Z 序在最上），支持 `120ms` 淡入、下滑全屏立即撤罩（不启用 `220ms` 连点护盾）以及关闭/最小化/外点触发时立即移除小白条；
   - `FreeformGuardService` 接入 `onHandleAction` 回调并在失败时清除冷却并刷新恢复状态。
3. **首页设置 UI、FAQ 与中英文国际化（`activity_main.xml`、`dialog_faq.xml`、`MainActivity.kt`、`strings.xml`、`values-zh-rCN/strings.xml`）**：
   - 首页「常用配置」新增「小窗底部小白条（魅族手势）」开关及展开式下滑/上滑动作选择行，FAQ 新增 Q7 说明，全量补齐 1:1 英文/简体中文文案。
4. **单元测试与版本号升级（`DismissActionTest.kt`、`BottomHandleGestureRecognizerTest.kt`、`MaskGeometryCalculatorTest.kt`、`app/build.gradle.kts`）**：
   - 新增 `HandleBarAction` 映射单测、`BottomHandleGestureRecognizerTest`（5 项）与 `MaskGeometryCalculatorTest` 小白条几何/避让单测（3 项），总计 **17 个测试套件 75 项单元测试全绿**；升级至 `versionCode = 16`、`versionName = "1.7.0"`。

5. **拖动瞬间淡隐、轻量唤醒跟随、视觉弱化与性能收口（`IFreeformService.aidl`、`FreeformUserService.kt`、`ShizukuFreeformClient.kt`、`FreeformProbeEngine.kt`、`BottomHandlePillView.kt`、`MaskOverlayManager.kt`）**：
   - `FlymeCloseMask_HANDLE` 开启 `FLAG_WATCH_OUTSIDE_TOUCH`，触碰小窗顶栏/内容准备拖动瞬间 `65ms` 将绘制层 `visualAlpha` 淡隐至 `0f`（保持窗口 `alpha = 1.0f` 规避 Android 16 低透明度丢弃触摸）；`1.6s` 未更新后柔淡回暗化态（`160ms`）；
   - **交互唤醒功耗收口**：`notifyFreeformInteraction()` 节流提至 `600ms`，唤醒间隔调整为 **`140ms`**、窗口收紧为 **`1500ms`**，不再重置 `lastActivityTimeNs`；`geometryChanged` 落地立即清零唤醒窗口，且连续 `3` 次静态触碰无位移后暂停续期（安静 `4s` 自动复位），避免小窗内连续滑内容时长时间钉在高频轮询；
   - **GPU/LTPO 帧去重**：`BottomHandlePillView` 缓存上次写入的整型填充/描边颜色与 `alpha`，整数值未变时跳过 `invalidate()`，并收紧暗化/恢复时长为 **`180ms` / `160ms`**；
   - **热路径零额外分配与反射**：`FreeformProbeEngine.queryFreeformSelection()` 移除每轮 `HashMap` 与 `TaskInfo.token` 反射，改为 `expandTaskToFullscreen()` 执行时按需 `findTaskTokenBinderLive()`；`MaskOverlayManager` 仅在开启小白条时读取 `mandatorySystemGestures()`，并预分配复用 `handleIdleDimRunnable` / `handleRestoreRunnable`；
   - 胶囊视觉收细弱化为 **`56dp × 3.2dp`**、半透明白填充 `0x99FFFFFF` + `0.75dp` 细描边 `0x26000000`，静止 `1.6s` 自动暗化至 `0.38f`（直接触碰白条即 `70ms` 提亮至清晰态）；
   - `FreeformPollingPolicyTest` 补充 `140ms` `interactionWakeActive` 及 `shouldArmInteractionWake` 上限复位单测（总计 **17 个测试套件 76 项单测全绿**）。

### `v1.7.0` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-27`）
- **覆盖升级与单实例**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=16`、`versionName=1.7.0`），确认单实例 `com.flymeclose.s24`（`PID 30083`）与单实例 `:freeform_probe`（`PID 30198`），`logcat` 无崩溃异常。
- **默认关闭验证**：首次升级启动 `org.breezyweather` 自由小窗仅挂载 `RIGHT`/`LEFT`/`BOTTOM`/`TOP` 4 窗，无 `FlymeCloseMask_HANDLE`。
- **开关 UI 与 Z 序验证**：开启「小窗底部小白条（魅族手势）」后正常展开「小白条下滑动作：切换为全屏」与「小白条上滑动作：收起为悬浮图标」；`FlymeCloseMask_HANDLE`（`Window #18/20`，带 `WATCH_OUTSIDE_TOUCH` 且 `alpha=1`）严格位于 `FlymeCloseMask_BOTTOM` 之上。
- **拖动中淡隐与三组截屏实测**：
  - **静止态（`+2.3s`）**：胶囊纤细柔和、存在感极低，清晰但不抢眼；
  - **向下拖动中（`+550ms`）**：小窗经过原白条位置（`y=1808`）时**白条完全消失**，零覆盖小窗内容；
  - **松手后（`+350ms`）**：白条已追踪移动至新底边（`[524,2624][914,2714]`）并柔和淡入。
- **手势与边界回归**：
  - **下滑小白条（按需 `findTaskTokenBinderLive`）** → `org.breezyweather` 立即切为 `mode=fullscreen`，5 个悬浮窗全部撤除；
  - **上滑小白条** → 收起为三星原生 `FreeformContainer` 悬浮图标，任务 `visible=false`，5 个悬浮窗全部撤除；
  - **缩放至贴底（`bottom=3070`）** → `FlymeCloseMask_HANDLE` 自动隐藏、4 条外点遮罩保持正常；
  - **缩回中屏后点击外部 `(720, 350)`** → 正常关闭小窗并撤除全部 5 个窗口。

---

## 5. `v1.6.2` 已完成改动清单（归档）

1. **回退 `WindowInsets.isVisible(ime())` 误判恢复，改用低开销三段式 IME 轮询（`IFreeformService.aidl`、`ShizukuFreeformClient.kt`、`FreeformGuardService.kt`、`MaskOverlayManager.kt`、`FreeformUserService.kt`）**：
   - 实机 `logcat` 证实 Android 16 会剥离 `TYPE_APPLICATION_OVERLAY` 非焦点窗口的 `IME` 可见态，导致 `08:50:42.300` 打字期间 `insets.isVisible(ime())` 恒返回 `false` 而误弹 `BOTTOM`/`LEFT`/`RIGHT`；
   - 移除 `ImeMaskRecoveryHelper.kt`、`ImeMaskRecoveryHelperTest.kt`、`notifyImeInsetsChanged` IPC 及 `OnApplyWindowInsetsListener`/`FlymeCloseImeObserver`；
   - 将 IME 活跃期轮询调整为三段式退避：**`0..11.9s -> 75ms`**、**`12..29.9s -> 120ms`**、**`>=30s -> 220ms`**（消除 3–12s 短回复如输入“好的”的 `220ms` 盲区），并将 `IME_FULL_REFRESH_MODULO` 从 `5` 提至 `8` 以减少打字期间 `ATM.getTasks()` 调用；无小窗且 `ITaskStackListener` 已注册时仍保持 `0ms` 休眠；
   - 键盘收起瞬间（`refreshImeOnlyLocked`）立即刷新状态，并执行 `60ms`（`postImeDismissSettleFast`）+ `220ms`（`postImeDismissBounds`）双阶段边界复检。
2. **新增关闭动画连点护盾 `PostDismissShieldTracker`（`MaskTapGestureRecognizer.kt`、`MaskOverlayManager.kt`）**：
   - 实机日志证实 `08:50:01.504 -> .604` 与 `08:50:47.351 -> .501` 均为第 1 下已命中遮罩触发 `removeTask`，但三星 One UI 关闭动画耗时约 `334ms`、底层微信 `+2ms` 即获焦，提前撤罩导致 `+100~151ms` 的补点穿入微信；
   - 点击外部确认关闭后，不再立刻拆罩，而是保持遮罩静默吞掉连点 **`220ms`**（期间 `activeTaskId = -1`，不重复触发关闭/震动）；权限丢失、锁屏、旋转、断连、服务停止或出现新 `taskId` 小窗时立即解除，关闭失败 `clearCloseCooldown` 时同步解除。
3. **热保留槽位与底部优先恢复（`MaskOverlayManager.kt`）**：
   - 键盘激活期间临时空矩形槽位改用 `View.GONE`（销毁 Surface/热区但保留 WindowToken/InputChannel），避免反复 `removeViewImmediate` + `addView`；键盘收起恢复时按 **`BOTTOM → RIGHT → LEFT → TOP`** 顺序优先恢复下半区遮罩。
4. **孤儿 `:freeform_probe` 进程根治（`ProbeProcessGuard.kt`、`FreeformUserService.kt`）**：
   - `FreeformUserService` 启动时扫描 `/proc` 仅清理严格更早启动的同进程名孤儿兄弟进程（`ProbeProcessGuard`）；
   - 为 `RemoteCallbackList` 补齐 `onCallbackDied` 与 `unregisterCallback` 0 回调 `15s` 自退看门狗，避免升级或异常断开后遗留多探针抢占系统锁。
5. **单元测试与版本号升级（`MaskTapGestureRecognizerTest.kt`、`FreeformPollingPolicyTest.kt`、`ImeDumpParserTest.kt`、`ProbeProcessGuardTest.kt`、`app/build.gradle.kts`）**：
   - 新增 `PostDismissShieldTracker`、`ImeProbe.isZombieImeState`、十进制/十六进制 `mImeWindowVis` 解析及 `shouldAllowZombieImeDumpFallback` 回归单测，总计 **16 个测试套件 66 项单元测试全绿**；保持 `versionCode = 15`、`versionName = "1.6.2"`。
6. **关闭小窗后 FV 悬浮球返回失效与三星侧边栏消失统一根因定位与自愈（`ImeDumpParser.kt`、`ImeProbe.kt`、`FreeformUserService.kt`）**：
   - 实机 `logcat`（`09:28:31.162–.496`）、`dumpsys input_method` 及 `/system/framework/services.jar` 反汇编证实两者为**同一根因**：小窗刚收起软键盘且隐藏动画仍在执行（`animatingTypes=8`）时调用 `removeTask`，`ImeInsetsSourceProvider.onInputTargetChanged` 将焦点切回底层微信并先派发 `hideSoftInput`（`.421`），随后迟到的 `onRequestShow(CONTROLS_CHANGED)`（`.422`）又对微信调用 `showSoftInput`，导致 CyIME 回报 `setImeWindowStatus(vis=3)` 并取消 `scheduleImeSurfaceRemoval`（`.496`），使 `InputMethodManagerService` 长期卡死在 `mInputShown=true / mImeWindowVis=3 / mImeShowing=true`（而 `InsetsSource(type=ime).visible=false`、`mImeHeight=0`）；
   - **双重后果**：① FV 悬浮球发送 `SYSTEM_ACTION_BACK` 时，CyIME 仍保持 `mShowInputRequested=true` 并拦截 `KEYCODE_BACK`（微信 `InsetsController.hide(ime())` 在 `PHASE_CLIENT_ALREADY_HIDDEN` 取消，导致 `onKeyUp isCanceled=true`）；② 三星侧边栏 `CocktailBarService` 监听到 IME 显示态而缩至 `0x0`、`mViewVisibility=0x8`（隐藏），切到其他页面清除卡死态后立即恢复 `80x455`、`isVisible=true`；
   - **零闲置开销自愈方案**：扩展 `ImeDumpParser.parseInputMethodDump` 兼容十进制与十六进制 `mImeWindowVis`；在 `ImeProbe` 中懒加载 `IInputMethodManager.isInputMethodShown()`（仅在关闭后核验时调用，**不放入热轮询**以免刷 `Slog`）、`hideSoftInputFromServerForTest()`（主路径，直调 `IInputMethod.hideSoftInput` 绕过微信 `InsetsController` 并清 `mVisibleBound`/`mInputShown`；`UID 2000` 持有 `TEST_INPUT_METHOD`）及 `forceHideSoftInput()`（兜底），并严格通过 `isZombieImeState()` 确认 `InsetsSource(type=ime)` 已隐藏且未请求显示时才触发；`FreeformUserService.dismissTask()` 成功后仅调度 `+180ms` 与 `+450ms` 两次一次性检查，并在 `dumpDiagnostics()` 输出 `IME-Health:` 诊断摘要；若无小窗期间仍偶发侧边栏边缘误触，再配合将「屏幕边缘避让」调至 `20–24dp`。
7. **文档与使用引导更新（`README.md`、`PROGRESS.md`）**：
   - 同步更新 `README.md` 顶部升级提示、核心特性（`220ms` 连点护盾、三段式 IME 轮询、僵尸 IME 自愈、`ProbeProcessGuard` 与 APK 体积 `2.58 MB`）及「快速使用」中的三星侧边栏 / 悬浮球避让建议与应用内更新引导。

---

### `v1.6.1` 已完成改动清单（归档）

1. **小窗打开与外点关闭延迟优化（`MaskOverlayManager.kt`、`MaskTapGestureRecognizer.kt`、`FreeformUserService.kt`、`ImeProbe.kt`）**：
   - `ImeProbe` 新增 `<1ms` 的 `probeImeFastPathOnly()`，`FreeformUserService` 首次挂载优先走轻量快路径，将较重的 IME dump 延迟到 `POST_MOUNT_IME_CHECK_DELAY_MS = 65L` 异步补查，同时收紧 `TASK_STACK_DEBOUNCE_IDLE_MS` 至 `12ms`、`OPENING_TRANSITION_RECHECK_MS` 至 `35ms`（`MAX_OPENING_RECHECK_ATTEMPTS = 12` 且仅对 `"openingTransitionWatch"` 计数），并将 `POST_MOUNT_OVERLAY_CHECK_DELAY_MS` 延后至 `480ms`；
   - `MaskOverlayManager` 外点轻点触发时先派发 `onOutsideTapClose(tap.taskId)` 再执行 `hideAllInternal()` / 轻震，降低关闭指令延迟；禁用 4 条遮罩 `windowAnimations = 0` 并反射设置 `PRIVATE_FLAG_NO_MOVE_ANIMATION`（`0x00000040`）；新增 `CloseCooldownTracker.remainingMs(...)`，同一 `taskId` 在冷却窗口内快速重开时在到期后自动补挂，避免漏罩。
   - `MaskTapGestureRecognizerTest.kt` 与 `FreeformPollingPolicyTest.kt` 补充回归单测，总单测提升至 **60 项**。
2. **GitHub 仓库引导与可视化演示（`README.md`、`docs/media/feature-showcase.gif`）**：
   - 新增版本/下载/平台/协议动态徽章、顶部 `[!TIP]` 最新版 Releases 下载传送门，并嵌入 `docs/media/feature-showcase.gif` 功能演示动图与首次正式签名升级说明。
3. **正式固定 Release 签名与版本升级（`app/build.gradle.kts`、`GitHub Actions Secrets`）**：
   - 生成独立 PKCS12 正式签名证书并同步配置本机 `keystore.properties` 与仓库 4 项 Actions Secrets（`RELEASE_KEYSTORE_*`）；升级至 `versionCode = 14`、`versionName = "1.6.1"`，后续本机与 GitHub Releases / 应用内更新永久共享同一签名。

---

### `v1.6.0` 已完成改动清单（历史记录）

1. **权限、`FileProvider` 与权限跳转（`AndroidManifest.xml`、`update_file_paths.xml`、`PermissionHelper.kt`）**：
   - 新增 `INTERNET`、`REQUEST_INSTALL_PACKAGES` 权限及 `androidx.core.content.FileProvider`（`${applicationId}.fileprovider`，映射 `cache/updates/`）；
   - `PermissionHelper` 新增 `createUnknownAppSourcesIntent(context)`（不改动现有 `4/4` 权限卡统计，仅在触发安装前引导开启「安装未知应用」）。
2. **零新增依赖纯 Kotlin 更新核心（`MinimalJsonParser.kt`、`UpdateModels.kt`、`UpdateVersionComparator.kt`、`ReleaseUpdateParser.kt`、`AppUpdateManager.kt`）**：
   - 编写无反射、纯 Kotlin RFC 8259 解析器 `MinimalJsonParser`，保证在 R8 混淆与本地 JVM 单测（`org.json` 被 stub 场景）行为一致；
   - `AppUpdateManager` 实现 GitHub Releases API → GitHub Web `/releases/latest` 302 重定向回退 → 自定义 HTTPS 镜像回退检查；流式下载到 `.apk.part`（强制 `https://`、拒绝 `text/html` 错误页、限制 5 跳 HTTPS 重定向与 50 MB 上限），校对 Release Body 中的 SHA-256 与 `PackageManager.getPackageArchiveInfo` 包名一致后原子重命名为 `.apk` 并通过 `FileProvider` 拉起系统安装器；启动时异步清理旧版本及残留 `.part` 缓存。
3. **设置持久化、双语弹窗与首页交互集成（`OverlaySettingsRepository.kt`、`strings.xml`、`values-zh-rCN/strings.xml`、`dialog_update.xml`、`dialog_update_channel.xml`、`UpdateDialog.kt`、`UpdateChannelDialog.kt`、`activity_main.xml`、`MainActivity.kt`）**：
   - `OverlaySettingsRepository` 新增 `autoCheckUpdates`（默认开启，24 小时静默节流）、`updateChannel`、`customUpdateMirror` 与 `lastUpdateCheckMs`；
   - 首页新增顶部新版提示横幅（Card 1 内 `layoutUpdateBanner`）与底部「应用更新」卡片（Card 5 `cardUpdates`），并完善 `UpdateDialog`（异步缓存核验、实时下载进度/取消、浏览打开兜底）与 `UpdateChannelDialog`（GitHub 直连 / 自定义 HTTPS 镜像主机校验）、`onResume` 授权未知来源后自动续装闭环及完整 1:1 中英文文案。
4. **单元测试与版本号升级（`UpdateVersionComparatorTest.kt`、`ReleaseUpdateParserTest.kt`、`app/build.gradle.kts`）**：
   - 新增 7 项单元测试（版本比较、`MinimalJsonParser` / `ReleaseUpdateParser`、SHA-256 提取、无 APK 异常及 HTTPS 镜像校验与拼接）；升级至 `versionCode = 13`、`versionName = "1.6.0"`。

---

## 4. `v1.5.2` 已完成改动清单（归档）

1. **移除首次挂遮罩前的同步 `window windows` 阻塞并完善同包状态刷新（`FreeformUserService.kt`）**：
   - 将 `refreshStateInternal()` 中的 `OverlayRestrictionProbe` 触发决策抽离为 `resolveRestrictionProbeAction()`：新小窗出现、贴边返回、亮屏恢复、后台包切换或同包内收到 `TaskStackListener` 回调时直接返回当前快照触发即时挂罩（`DEFER_ASYNC`），将耗时约 `237–269ms` 的 `186KB` 全量 `window windows` 转储完全异步延后至挂罩后 `220ms` `postMountOverlayCheck`；受限状态下定期轮询按 `1500ms` 节流复检（`PROBE_NOW`）以便收银台等同任务/同包内弹层关闭后稳定恢复，并在 `Detected Freeform` 诊断日志记录 `overlayHiddenBy=` 与 `opening=true`；
   - 缩短 `TASK_STACK_DEBOUNCE_IDLE_MS`（`80ms → 25ms`）与 `TASK_STACK_DEBOUNCE_ACTIVE_MS`（`45ms → 35ms`）。
2. **开窗过渡态可见性识别（`FreeformTaskSelector.kt`、`FreeformProbeEngine.kt`、`FreeformUserService.kt`）**：
   - `FreeformProbeEngine` 缓存并读取 `TaskInfo.isVisibleRequested`，`RawTaskSnapshot.isEffectivelyVisible` 对已聚焦且处于 `visibleRequested && !visible` 开窗动画初期的自由小窗提前放行挂罩，对未聚焦 `hasOpeningFreeform` 补设 `65ms` 短复检（最多 8 次），开窗初期亦预设 `180ms` `postOpeningSettle` 复检以捕获动画收尾边界变化。
3. **补充回归单元测试（`FreeformTaskSelectorTest.kt`、`FreeformPollingPolicyTest.kt`）**：
   - 新增 `handlesOpeningFreeformTransitionVisibility` 与 `defersOverlayRestrictionProbeOffMountCriticalPathAndRecoversSamePackageTransitions`。

---

## 5. `v1.5.1` 已完成改动清单（归档）

1. **修复全面屏无手势提示条模式下底部 `117px` 遮罩盲区（`MaskOverlayManager.kt`）**：
   - 实机复现 B 站上小窗打开豆包（`[61, 130 - 1454, 2887]`）点击底栏穿透问题：One UI `NavigationBarModeGesturalNoHint` 下 `WindowInsets.Type.navigationBars().bottom` 为 `0px`，而 `mandatorySystemGestures().bottom` 为 `117px`（`y = 3003..3120`），导致 `FlymeCloseMask_BOTTOM` 在 `y = 3003` 被截断、底层底栏文字区域直接穿透；
   - `updateOnMain()` 改为仅使用 `systemBars.bottom`（`navigationBars()`）作为 `systemBarInsetBottomPx`，不再扣除 `mandatorySystemGestures.bottom`（系统底部上滑由更高 Z 序 `[Gesture Monitor] swipe-up` `SPY` 窗口优先捕获，遮罩 `MaskTapGestureRecognizer` 本身亦忽略滑动手势）。
2. **补充回归单元测试（`MaskGeometryCalculatorTest.kt`）**：
   - 新增 `tallFreeformWithGesturalNoHintCoversFullBottomBar()`，复现 `1440x3120` 屏幕与 `[61, 130 - 1454, 2887]` 大尺寸小窗，校验 `FlymeCloseMask_BOTTOM` 完整覆盖至 `y = 3120` 且与顶部/左侧遮罩无重叠。

---

## 6. `v1.5.0` 已完成改动清单（归档）

1. **三种外点关闭动作实机调研与落地（`OverlaySettingsRepository.kt`、`IFreeformService.aidl`、`FreeformProbeEngine.kt`、`FreeformUserService.kt`、`ShizukuFreeformClient.kt`）**：
   - 实机反汇编 S24U Android 16 `/system/framework/services.jar` 与 `com.android.shell`（UID 2000）权限确认：`IActivityManager.moveTaskToBack(int, boolean)` 仅校验 `REORDER_TASKS`，`IActivityTaskManager.getMultiTaskingBinder().minimizeTaskById(int)` 仅校验 `MANAGE_ACTIVITY_TASKS`，UID 2000 均默认持有；
   - 新增 `DismissAction`（`REMOVE_TASK` / `MOVE_TO_BACK` / `MINIMIZE_BUBBLE`），AIDL 新增 `dismissTask(int taskId, int actionMode)`，支持在首页选择「彻底关闭小窗 / 退至后台 / 收起为悬浮图标」。
2. **双击防误触与轻震反馈（`AndroidManifest.xml`、`MaskTapGestureRecognizer.kt`、`MaskOverlayManager.kt`）**：
   - 新增 `DoubleTapGate`（默认 `350ms` 超时与 `scaledDoubleTapSlop` 空间容差，跨任务或超时自动重置），开启「双击外部再执行」后需快速连点两下外部区域才触发收起/关闭；
   - 新增 `VIBRATE` 权限与「外点触发轻震反馈」开关，触发动作时优先通过 `VibratorManager` 播放 `VibrationEffect.EFFECT_TICK`（回退 `HapticFeedbackConstants.CONFIRM`）。
3. **系统受保护窗口遮罩隐藏感知与内置 FAQ（`OverlayRestrictionParser.kt`、`OverlayRestrictionProbe.kt`、`FreeformWindowInfo.kt`、`FreeformUserService.kt`、`MaskOverlayManager.kt`、`FreeformGuardService.kt`、`FaqDialog.kt`、`dialog_faq.xml`）**：
   - 新增事件驱动流式解析 `window windows` 的 `OverlayRestrictionProbe`（识别 `FlymeCloseMask_*` 的 `mIsForceHiddenNonSystemOverlayWindow=true` 与可见底层窗口 `pfl & 0x00080000`，全量排空流防 Broken Pipe）；
   - 识别底层受保护窗口（如权限控制器 `ManagePermissionsActivity`、`pfl=100888c0`）隐藏遮罩后，保留 4 窗挂载以在离开受保护页面时毫秒级自动恢复，并在 `MainActivity` 展示「当前处于受保护页面」提示卡片及通知栏状态；新增内置 FAQ 弹窗（`FaqDialog`）。
4. **锁屏解锁恢复广播修复（`FreeformGuardService.kt`、`MainActivity.kt`）**：
   - 实机排查发现 One UI / Android 16 的 `ACTION_USER_PRESENT` 由 `com.android.systemui`（`uid=10042`）而非 `system_server`（`uid=1000`）发出，原 `ContextCompat.RECEIVER_NOT_EXPORTED` 导致 `ActivityManagerService` 跳过投递解锁广播、服务在锁屏解锁后长期停留在「锁屏已暂停 (待解锁恢复)」；
   - 修复为 `ContextCompat.RECEIVER_EXPORTED`（仅监听受系统保护广播 `SCREEN_OFF`/`SCREEN_ON`/`USER_PRESENT`），并补充 `SCREEN_ON` 350ms 异步解锁复检与 `MainActivity.onResume()` 自愈同步（`syncScreenStateIfRunning()`）。
5. **全量中英文国际化与 DeX/多屏边界调研（`values/strings.xml`、`values-zh-rCN/strings.xml`、`activity_main.xml`、`dialog_app_whitelist.xml`、`MainActivity.kt`、`AppWhitelistDialog.kt`、`FreeformTileService.kt`）**：
   - `values/strings.xml` 切换为默认英文，`values-zh-rCN/strings.xml` 完整提供简体中文映射，移除 `phase2_banner_*` 历史命名，源码与布局零硬编码中文；
   - `FreeformGuardService` 抽离纯 Kotlin `GuardSummaryState` / `DisconnectedMaskState` 便于单测覆盖；
   - 调研 S24U Android 16 `DesktopDisplayModeController`（DeX/桌面模式所有应用均为 `windowingMode == 5`），保持 `displayId == 0` 隔离防误关，并在 `dumpAllTasksSummary()` 追加 `inDesktopWindowing` 与 `externalDisplayTasks` 诊断输出。

---

## 7. `v1.4.0` 已完成改动清单（归档）

1. **应用排除列表 / 白名单（`AndroidManifest.xml`、`OverlaySettingsRepository.kt`、`AppWhitelistDialog.kt`、`dialog_app_whitelist.xml`、`item_app_whitelist.xml`、`MaskOverlayManager.kt`）**：
   - `AndroidManifest.xml` 仅声明 `<queries>`（`MAIN/LAUNCHER` 与 `moe.shizuku.privileged.api`），不申请 `QUERY_ALL_PACKAGES`；
   - `OverlaySettingsRepository` 新增线程安全持久化字段 `excludedPackages`、`recentFreeformPackage` 等；`ShizukuFreeformClient` 在收到活跃小窗时自动记录最近小窗包名；
   - `AppWhitelistDialog` 支持搜索、清空、已排除应用置顶与勾选保存；命中白名单时 `MaskOverlayManager` 自动撤罩并上报 `MaskPauseReason.WHITELISTED`（「白名单跳过」）。
2. **多小窗共存保护（`FreeformWindowInfo.kt`、`FreeformTaskSelector.kt`、`FreeformUserService.kt`、`MaskOverlayManager.kt`、`FreeformGuardService.kt`）**：
   - `FreeformTaskSelector.selectFreeforms()` 计算屏内非贴边可见小窗数量与包名列表，通过 `FreeformWindowInfo`（`inScreenFreeformCount` / `inScreenFreeformPackages`）经 AIDL 同步到宿主侧并参与 `sameOverlayGeometryAs` 去重判断；
   - 新增开关 `pauseOnMultiFreeform`（默认 `true`），屏内可见小窗 ≥ 2 个时自动撤罩并同步通知栏为「多小窗共存 (N 个) · 已自动暂停」。
3. **系统栏避让与边界加固（`MaskGeometryCalculator.kt`、`MaskOverlayManager.kt`、`FreeformProbeEngine.kt`、`ImeProbe.kt`、`FreeformUserService.kt`）**：
   - `MaskOverlayManager` 从 `maximumWindowMetrics.windowInsets` 读取 `statusBars` / `navigationBars` / `mandatorySystemGestures`，经 `MaskGeometryCalculator.compute()` 避让顶部状态栏与底部导航/手势条；
   - `FreeformProbeEngine` 补全分屏（`windowingMode == 6`）背景下的 `maxBounds` / `splitUnionRight` 及 `IDisplayManager.getDisplayInfo(0).logicalWidth` 冷路径回退宽度；
   - `ImeProbe` 为 `cachedImmBounds` 与 `cachedDumpImeBounds` 增加 `1000ms` TTL 校验，防止 Path 3 切换悬浮键盘时误用过期高度；`FreeformUserService` 为输入法静止期（`>= 3000ms`）新增 `IME_STABLE_POLL_MS = 220L` 降频。
4. **主界面重构与权限/自动恢复流程修复（`activity_main.xml`、`MainActivity.kt`、`PermissionHelper.kt`、`FlymeCloseApp.kt`、`FreeformTileService.kt`）**：
   - 首页收束为「状态 + 总开关」「权限状态（全绿 `4/4` 自动折叠）」「常用配置（多小窗暂停 / Shizuku 自动恢复 / 白名单与最近小窗一键排除 / 边距滑块）」，并将绑定、刷新、红罩调试、任务树抓取与日志终端收纳进默认折叠的「开发者诊断」；
   - `PermissionHelper` 补充一键拉起 Shizuku App 与通知永久拒绝跳转系统通知设置；`OverlaySettingsRepository` 持久化 `guardDesiredEnabled` 与 `autoStartOnShizukuReady`，并在 `FlymeCloseApp` 启动时初始化 `ShizukuFreeformClient`，实现 Shizuku 恢复/授权后自动拉起守护服务。

---

## 8. `v1.3.0` 已完成改动清单（归档）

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

## 9. `v1.2.2` 已完成改动清单（归档）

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

## 10. 测试与 S24 Ultra 实机验收记录

### `v1.6.0` 构建与单测验证（`2026-12-17`）
- **执行命令**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease --no-daemon`（全 D 盘构建，`C:\Users\lanxi\.gradle` 未创建）
- **单元测试**：全绿通过，**15 个测试套件共 58 项单测 0 失败**（0 errors、0 skipped）：
  - `UpdateVersionComparatorTest`：3 项（`v1.6.0` 新增）
  - `ReleaseUpdateParserTest`：4 项（`v1.6.0` 新增）
  - 其余 13 个测试套件共 51 项继续全绿通过
- **Lint 门禁**：`:app:lintDebug` 与 `:app:lintRelease` 均 **0 errors**。
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,693,957` 字节 / 约 `2.57 MB`）。

### `v1.6.0` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-17`）
- **覆盖升级与单实例**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=13`、`versionName=1.6.0`），确认 `INTERNET`、`REQUEST_INSTALL_PACKAGES` 与 `com.flymeclose.s24.fileprovider` 注册正常；清理覆盖升级前遗留的旧版 `:freeform_probe` 后确认单实例 `com.flymeclose.s24`（`PID 11471`）与单实例 `:freeform_probe`（`PID 11539`）。
- **首页「应用更新」卡片与在线检查更新**：`uiautomator dump` 验证 Card 5 显示「当前版本：v1.6.0 (13)」与「更新渠道：GitHub 直连」；原地点击「检查更新」后无需重进界面即自动从检查态更新为「已是最新版本 (v1.5.2)」；「切换渠道」弹窗正常展示 `GitHub 直连（推荐）` 与 `自定义 HTTPS 加速镜像`；`logcat` 无崩溃异常。
- **小窗外点关闭回归**：启动 `org.breezyweather` 自由小窗（`--windowingMode 5`），点击外部区域后小窗正常关闭，随后返回桌面收尾。

### `v1.5.2` 构建与单测验证（`2026-12-17`）
- **执行命令**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease --no-daemon`（全 D 盘构建，`C:\Users\lanxi\.gradle` 未创建）
- **单元测试**：全绿通过，**13 个测试套件共 51 项单测 0 失败**（0 errors、0 skipped）：
  - `FreeformTaskSelectorTest`：6 项（新增 `handlesOpeningFreeformTransitionVisibility`）
  - `FreeformPollingPolicyTest`：4 项（新增 `defersOverlayRestrictionProbeOffMountCriticalPathAndRecoversSamePackageTransitions`）
  - 其余 11 个测试套件共 41 项继续全绿通过
- **Lint 门禁**：`:app:lintDebug` 与 `:app:lintRelease` 均 **0 errors**。
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,598,505` 字节 / 约 `2.48 MB`）。

### `v1.5.2` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-17`）
- **覆盖升级与单实例**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=12`、`versionName=1.5.2`），清理升级遗留旧 `:freeform_probe` 后确认单实例 `com.flymeclose.s24`（`PID 31099`，`FreeformGuardService` `foregroundId=2401`）与单实例 `:freeform_probe`（`PID 31155`）。
- **冷启动开小窗挂载延迟实测（`org.breezyweather` `--windowingMode 5`）**：
  - `wm_task_windowing_mode_changed: [33328,1,5]`（`11:41:34.572`）→ 首条遮罩 `FlymeCloseMask_TOP` `addView`（`11:41:34.619`，**`47ms`**）→ 4 条遮罩全部 `addView`（`11:41:34.642`，**`70ms`**）→ `FlymeCloseMask_TOP` `reportDrawFinished`（`11:41:34.659`，**`87ms`**，优化前基线 `527ms–632ms`）。
- **外点关闭与后台回桌面防残留**：`input tap 720 300` 立即关闭小窗且 4 条遮罩全部撤除（`NONE`）；重新以小窗打开后按 Home 切回桌面，确认无 `isVisibleRequested` 导致的幽灵遮罩残留（`NONE`）；收尾桌面干净，单实例进程保持运行。

### `v1.5.1` 构建与单测验证（`2026-12-14`）
- **执行命令**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease --no-daemon`（全 D 盘构建，`C:\Users\lanxi\.gradle` 未创建）
- **单元测试**：全绿通过，**13 个测试套件共 49 项单测 0 失败**（0 errors、0 skipped）：
  - `MaskGeometryCalculatorTest`：10 项（新增 `tallFreeformWithGesturalNoHintCoversFullBottomBar` 回归校验）
  - 其余 12 个测试套件共 39 项继续全绿通过
- **Lint 门禁**：`:app:lintDebug` 与 `:app:lintRelease` 均 **0 errors**。
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,596,525` 字节 / 约 `2.48 MB`）。

### `v1.5.1` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-14`）
- **覆盖升级与权限保留**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=11`、`versionName=1.5.1`）；`SYSTEM_ALERT_WINDOW`、`POST_NOTIFICATIONS`、`VIBRATE` 与 Shizuku 授权均保留。
- **B 站 + 豆包大尺寸小窗底栏拦截**：在 B 站上自由小窗打开豆包（`[61, 130 - 1454, 2887]`），`dumpsys input` 确认 `FlymeCloseMask_BOTTOM` 扩展至 `[30, 2887][1410, 3120]`；`input tap 720 3060` 立即关闭豆包并撤除遮罩，未穿透到底层 B 站。
- **底部上滑回桌面手势兼容**：重新开启豆包自由小窗后执行 `input swipe 720 3110 720 2200 180`，系统正常切回桌面 `LauncherActivity`，无手势拦截副作用；收尾保留单实例应用进程与单实例 `:freeform_probe`。

### `v1.5.0` 构建与单测验证（归档，`2026-12-14`）
- **执行命令**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease --no-daemon`（全 D 盘构建，`C:\Users\lanxi\.gradle` 未创建）
- **单元测试**：全绿通过，**13 个测试套件共 48 项单测 0 失败**（0 errors、0 skipped）：
  - `FreeformWindowInfoTest`：2 项（新增 `overlayForceHidden` / `overlayHiddenByPackage` 几何与视觉去重校验）
  - `DismissActionTest`：1 项（`v1.5.0` 新增，校验 `DismissAction` code/prefValue 映射与默认回退）
  - `MaskGeometryCalculatorTest`：9 项
  - `MaskTapGestureRecognizerTest`：7 项（新增 `DoubleTapGate` 超时/距离/切窗/重置单测）
  - `FreeformGuardStatusTest`：4 项（更新为纯状态枚举 `resolveGuardSummaryState` / `resolveDisconnectedMaskState` 与 `SCREEN_RECEIVER_FLAGS == ContextCompat.RECEIVER_EXPORTED` 回归校验）
  - `FreeformPollingPolicyTest`：3 项
  - `FreeformProbeFallbackWidthTest`：2 项
  - `FreeformTaskSelectorTest`：5 项
  - `ImeBoundsCacheTest`：1 项
  - `ImeDumpParserTest`：8 项
  - `OverlayRestrictionParserTest`：3 项（`v1.5.0` 新增，验证 `mIsForceHiddenNonSystemOverlayWindow` / `pfl & 0x00080000` 与全流排空）
  - `ReconnectBackoffPolicyTest`：1 项
  - `PermissionFlowPolicyTest`：2 项
- **Lint 门禁**：`:app:lintDebug` 与 `:app:lintRelease` 均 **0 errors**（含多语言 `MissingTranslation` / `ExtraTranslation` / `StringFormatInvalid` 全通过）。
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,596,565` 字节 / 约 `2.48 MB`）。

### `v1.5.0` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-14`）
- **覆盖升级与权限保留**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=10`、`versionName=1.5.0`）；`SYSTEM_ALERT_WINDOW`、`POST_NOTIFICATIONS`、`VIBRATE` 与 Shizuku 授权均保留。
- **UI / FAQ / 动作选择弹窗**：`uiautomator dump` 核验中文界面文案完整、无占位符错漏；FAQ 弹窗与「选择点击外部动作」弹窗正常渲染。
- **三种外点动作实机验证（`org.breezyweather` 自由小窗）**：
  - `REMOVE_TASK`（彻底关闭）：点击外部 `(720, 400)` 后任务移除、4 条遮罩全部撤除；
  - `MOVE_TO_BACK`（退至后台）：点击外部后任务切为 `visible=false` 并保留在最近任务（`Recent #1`），4 条遮罩撤除；
  - `MINIMIZE_BUBBLE`（收起为悬浮图标）：点击外部后小窗折叠为三星原生 `FreeformContainer`（`isVisible=true`），任务 `visible=false`、4 条遮罩撤除。
- **双击外部防误触**：开启「双击外部再执行」后，单次轻点 `(720, 400)` 小窗保持开启且 4 条遮罩维持；连续双击 `(720, 400)` 立即关闭小窗并撤除遮罩。
- **受保护系统页面感知与自动恢复**：在 `com.samsung.android.permissioncontroller/.../ManagePermissionsActivity`（`pfl=100888c0`）上打开 `MainActivity` 自由小窗，实测 `FlymeCloseMask_*` 呈现 `mIsForceHiddenNonSystemOverlayWindow=true` 且界面展示「当前处于受保护页面 · 系统已暂时隐藏遮罩」提醒卡；切回桌面再开自由小窗，`FlymeCloseMask_TOP` 自动恢复 `isVisible=true`、提示卡消失；收尾恢复默认配置并保留单实例应用进程与单实例 `:freeform_probe`。

### `v1.4.0` 构建与实机验收（归档）

### `v1.4.0` 构建与单测验证（`2026-12-14`）
- **执行命令**：`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease --no-daemon`（全 D 盘构建，`C:\Users\lanxi\.gradle` 未创建）
- **单元测试**：全绿通过，**11 个测试套件共 42 项单测 0 失败**（0 errors、0 skipped）：
  - `FreeformWindowInfoTest`：2 项（新增 `inScreenFreeformCount` 几何与视觉去重校验）
  - `MaskGeometryCalculatorTest`：9 项（新增横竖屏状态栏/导航栏/手势条及与 IME 组合避让）
  - `MaskTapGestureRecognizerTest`：6 项
  - `FreeformGuardStatusTest`：3 项（更新 `MaskPauseReason` 与自动恢复策略校验）
  - `FreeformPollingPolicyTest`：3 项（新增 IME 静止期 `220ms` 退避校验）
  - `FreeformProbeFallbackWidthTest`：2 项（`v1.4.0` 新增，验证分屏 `fallbackScreenW` 补全与贴边判定）
  - `FreeformTaskSelectorTest`：5 项（新增多小窗计数与同 `taskId` 去重）
  - `ImeBoundsCacheTest`：1 项（`v1.4.0` 新增，验证 `ImeProbe` 缓存 TTL 失效条件）
  - `ImeDumpParserTest`：8 项
  - `ReconnectBackoffPolicyTest`：1 项
  - `PermissionFlowPolicyTest`：2 项（`v1.4.0` 新增，验证通知设置跳转条件与权限汇总）
- **Lint 门禁**：`:app:lintDebug` 与 `:app:lintRelease` 均 **0 errors**。
- **构建产物**：Release APK 输出至 `app/build/outputs/apk/release/app-release.apk`（`2,491,025` 字节 / 约 `2.38 MB`）。

### `v1.4.0` S24 Ultra（Android 16）无线 ADB 实机验收（`2026-12-14`）
- **覆盖升级与权限保留**：`adb install -r app/build/outputs/apk/release/app-release.apk` 成功（`versionCode=9`、`versionName=1.4.0`）；`SYSTEM_ALERT_WINDOW: allow`、`POST_NOTIFICATIONS` 与 Shizuku 授权均保留。
- **UI 重构与白名单弹窗**：`uiautomator dump` 核验权限全绿自动折叠为 `全部就绪 (4/4)`、开发者诊断默认折叠；点击「管理白名单」正常加载已安装应用列表；单小窗关闭后主界面自动显示 `最近小窗：Breezy Weather (org.breezyweather)` 并解锁「一键排除」。
- **系统栏避让与外点关闭**：开启 `org.breezyweather` 自由小窗（`[115, 1399 - 1339, 2959]`）实测 `FlymeCloseMask_TOP` 为 `[0, 129 - 1440, 844/1399]`（精准避让状态栏 `0..129`）、`FlymeCloseMask_BOTTOM` 为 `[0, 2959 - 1440, 3003]`（精准避让底部手势条 `3003..3120`）；`input tap 720 400` 后小窗立刻关闭且 4 条遮罩全部撤除。
- **白名单跳过与多小窗共存暂停**：一键排除 `org.breezyweather` 后打开小窗零遮罩挂载；取消排除后同时打开 `org.breezyweather` 与 `moe.shizuku.privileged.api` 两个屏内小窗，`dumpsys window windows` 确认无 `FlymeCloseMask_*` 挂载；收尾清理所有测试小窗，保留单实例应用进程与单实例 `:freeform_probe`。

### `v1.3.0` 构建与实机验收（归档）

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

## 11. 待办与后续规划

- [x] 完成 `v1.3.0` 代码、测试、Lint 门禁、签名框架、`ROADMAP.md` 固化与无线 ADB 实机安装验收
- [x] 完成 `v1.4.0` 白名单、多小窗共存暂停、系统栏避让、主界面重构与 S24 Ultra 实机验收
- [x] 完成 `v1.5.0` 三种关闭动作、轻震反馈、双击防误触、受保护窗口提示、内置 FAQ、全量中英文国际化、DeX 边界调研与 S24 Ultra 实机验收
- [x] 完成 `v1.5.1` 全面屏无手势提示条底部遮罩盲区修复、回归单测与 S24 Ultra 实机验收
- [x] 完成 `v1.5.2` 开小窗挂载延迟优化、回归单测与 S24 Ultra 实机验收（已提交并推送 `v1.5.2`）
- [x] 完成 `v1.6.0` 应用内检查更新、下载渠道、校验与安装验收（已提交并推送 `v1.6.0`）
- [x] 完成 `v1.6.1` 开窗/外点关闭延迟优化、README 演示与正式 Release 固定签名启用（已提交并推送 `v1.6.1`）

---

## 12. 构建与实机覆盖安装约定

- **构建环境**：JDK 17、Android SDK（`compileSdk = 35`、`minSdk = 33`）。
- **验证命令**：`./gradlew :app:testDebugUnitTest :app:assembleRelease --no-daemon`。
- **实机升级安装**：使用 `adb install -r app/build/outputs/apk/release/app-release.apk`（不卸载重装），以保留 Shizuku 授权状态。
- **本机路径备忘**：如需配置本机 JDK / Android SDK / Gradle 缓存或无线 ADB 辅助脚本路径，请写入已被 `.gitignore` 忽略的 `LOCAL_ENV.md`。
