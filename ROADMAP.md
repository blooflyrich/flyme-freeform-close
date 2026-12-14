# 迭代路线图与防压缩交接手册 (`flyme-freeform-close`)

> 本文档定位为**精简、自包含的交接锚点**（控制篇幅 ≤ 150 行）。新对话开始前只需加载本文件、[PROGRESS.md](PROGRESS.md) 与（本地仅存的）`LOCAL_ENV.md`，即可零失真继续开发，避免长对话上下文压缩造成的记忆丢失或重复踩坑。

---

## 一、架构硬约束（禁止回退）

1. **权限红线**：全程 **免 Root / 免无障碍服务**，仅依赖 Shizuku (`UID 2000`) + 普通悬浮窗（`SYSTEM_ALERT_WINDOW`）。
2. **Android 16 遮罩红线**：**禁止启用全屏单窗遮罩 + `TOUCHABLE_INSETS_REGION`**。S24U Android 16 实机已验证会导致 `FLAG_WINDOW_IS_OBSCURED (f=0x1)` 劫持告警与低透明度丢弃触摸；必须保持当前 4 边独立窗口方案。
3. **本机 D 盘与 ADB 约束**：
   - Gradle / JDK / Android SDK 缓存严格留在 `D:` 盘，严禁写入 `C:\Users\lanxi\.gradle`。
   - 无线 ADB 统一使用 WinGet 官方 `v37.0.4`，升级覆盖必须用 `adb install -r`（保留 Shizuku 授权）。

---

## 二、防上下文压缩协作规范

1. **一版本一对话**：每次仅在一个对话内完成并验收一个版本里程碑（`v1.3.0` → `v1.4.0` → `v1.5.0`），不跨版本堆叠改动。
2. **收口即落盘**：版本通过构建与测试后，第一时间更新 `PROGRESS.md` 与本文件任务勾选，把代码位置与已锁定结论固化到仓库文档中。
3. **跨版本实机锁定结论（`v1.5.0`）**：
   - `IActivityManager.moveTaskToBack(taskId, true)` 与 `IActivityTaskManager.getMultiTaskingBinder().minimizeTaskById(taskId)` 在 S24U Android 16（UID 2000 分别持有 `REORDER_TASKS` / `MANAGE_ACTIVITY_TASKS`）均可稳定生效。
   - 受保护系统页面（如 `com.samsung.android.permissioncontroller/.../ManagePermissionsActivity`）通过 `SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS`（`pfl` `0x00080000`）设置 `FlymeCloseMask_*` 的 `mIsForceHiddenNonSystemOverlayWindow=true`；客户端 `View` 无法直接感知，需经由 Shizuku `OverlayRestrictionProbe` 流式解析 `window windows`。
   - 三星 DeX / 外接屏运行在 `DesktopDisplayModeController`（`isDesktopFirst=true`，所有应用均呈自由窗口模式）；主窗口遮罩刻意隔离 `displayId == 0`，仅在全量任务诊断中输出 `inDesktopWindowing` 与 `externalDisplayTasks` 观测值。
   - **锁屏解锁广播红线**：One UI / Android 16 的 `ACTION_USER_PRESENT` 由 `com.android.systemui`（非 `uid=1000`）发出，动态注册 `screenReceiver` 必须使用 `ContextCompat.RECEIVER_EXPORTED`，否则解锁广播会被系统静默跳过导致服务卡死在「锁屏已暂停」。

---

## 三、三阶段迭代规划（已锁定决策）

### 里程碑 1：`v1.3.0` —— 稳定性、发布签名与代码清理（已完成 ✅）
- [x] Release 固定签名框架（支持 `keystore.properties` / GitHub Secrets 注入，缺失密钥时自动回退 debug）+ `ci.yml` PR 门禁 + Tag/`versionName` 一致性校验。
- [x] `ShizukuFreeformClient` 断连退避自动重连 + `FreeformGuardService` 通知栏同步断连/暂停状态。
- [x] `closeTaskById` 失败后清除冷却并强制重新挂载遮罩。
- [x] 息屏/亮屏改用 `ACTION_USER_PRESENT` + `KeyguardManager.isKeyguardLocked` 解锁恢复，锁屏来消息不误唤醒探针。
- [x] 屏幕旋转（方向/尺寸变化）先撤罩再双阶段异步刷新，消除旧坐标错位。
- [x] `FreeformProbeEngine` 补齐双检锁与 `@Volatile` 跨线程安全；`MaskOverlayManager` 清理 ~320 行单窗死代码并缓存悬浮窗权限检查。
- [x] 抽离纯 Kotlin 手势识别器 `MaskTapGestureRecognizer` / `CloseCooldownTracker` 与重连退避策略 `ReconnectBackoffPolicy`，新增单测护航。

### 里程碑 2：`v1.4.0` —— 日常产品体验与多场景边界（已完成 ✅）
- [x] **应用排除列表 / 白名单**：`AndroidManifest.xml` 仅声明 `<queries>`（`MAIN/LAUNCHER`，不申请 `QUERY_ALL_PACKAGES`），持久化排除包名集合，UI 支持搜索勾选应用及一键排除最近小窗 App，命中时自动撤罩并标注「白名单跳过」。
- [x] **多小窗共存保护（已确认方案）**：探测携带屏内可见小窗列表/数量；**提供用户开关且默认开启「多小窗共存时自动暂停拦截」**，避免点击第 2 个小窗误关顶层小窗。
- [x] **系统栏避让与边界加固**：`MaskGeometryCalculator` 接入 `WindowMetrics.windowInsets` 避让顶部状态栏与底部导航栏（防误触三键导航/手势条）；修复分屏背景下 `fallbackScreenW` 缺失导致贴边判定的边界；修复 `ImeProbe` Path 3 切换悬浮键盘缓存失效与打字静止期 dump 频次调优。
- [x] **主界面重构与权限流程修复**：首页收束为「状态 + 总开关 + 权限（全绿自动折叠）+ 常用配置」，将绑定/刷新/红罩调试/任务树抓取/日志终端折叠进底部「开发者诊断」；修复 Shizuku 未启动一键拉起 App、通知永久拒绝跳转系统通知设置；持久化守护开关偏好并支持 Shizuku 恢复时可选自动启动。

### 里程碑 3：`v1.5.0` —— 进阶手感、透明提示与开源国际化（已完成 ✅）
- [x] **关闭动作与触感增强**：实机验证通过 `IActivityManager.moveTaskToBack` 与 `IMultiTaskingBinder.minimizeTaskById`，支持「彻底关闭 / 退至后台 / 收起为悬浮图标」3 选 1、外点轻震反馈开关（`VIBRATE` + `EFFECT_TICK`）及 `DoubleTapGate`「双击外部再执行」防误触模式。
- [x] **系统受限感知与内置 FAQ**：新增 `OverlayRestrictionProbe` + `OverlayRestrictionParser`（`mIsForceHiddenNonSystemOverlayWindow` 与 `pfl & 0x00080000`），实时识别受保护窗口隐藏状态并在控制台与通知栏展示提示，同时内置 `FaqDialog` 解答受限原因、三种动作与权限使用。
- [x] **全量国际化与多屏调研**：所有界面与服务状态抽离至 `values/strings.xml`（英文默认）与 `values-zh-rCN/strings.xml`（简体中文），清理 `phase2_banner_*` 历史命名；完成三星 DeX / 外接屏边界调研，保持 `displayId == 0` 隔离并在任务树诊断增加 `inDesktopWindowing` 与 `externalDisplayTasks` 输出。
