# Flyme小窗外点关闭 (S24U)

[![Latest Release](https://img.shields.io/github/v/release/blooflyrich/flyme-freeform-close?display_name=tag&label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=1B6EF3)](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/blooflyrich/flyme-freeform-close/total?label=%E7%B4%AF%E8%AE%A1%E4%B8%8B%E8%BD%BD&color=1E8E3E)](https://github.com/blooflyrich/flyme-freeform-close/releases)
[![Android](https://img.shields.io/badge/One%20UI-Android%2014--16-3DDC84)](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)
[![License](https://img.shields.io/github/license/blooflyrich/flyme-freeform-close?label=%E5%BC%80%E6%BA%90%E5%8D%8F%E8%AE%AE)](LICENSE)

专为 **三星 Galaxy S24 Ultra（One UI / Android 14–16，免 Root、免无障碍服务）** 设计的原生 Kotlin 工具应用，复刻魅族 Flyme 小窗的**「点击悬浮窗外部空白区域，不穿透到底层应用，并立刻关闭当前悬浮窗」**交互。

> [!TIP]
> **安装包下载传送门**
> 👉 **[直达最新正式版 Releases 下载 APK](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)** ｜ [查看全部历史版本](https://github.com/blooflyrich/flyme-freeform-close/releases)
>
> **前置依赖 Shizuku**：本工具免 Root、免无障碍，需搭配 Shizuku 使用 → **[Shizuku 官方下载（GitHub Releases）](https://github.com/RikkaApps/Shizuku/releases/latest)** ｜ [Google Play](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) ｜ [无线调试启动教程](https://shizuku.rikka.app/zh-hans/guide/setup/)
>
> 进入 Releases 页面后在底部 **Assets** 中下载 `flyme-freeform-close-v*.apk` 即可安装。**重要提示**：自 `v1.6.1` 起正式启用固定 Release 签名，从 `v1.6.0` 及更早版本升级需先卸载旧版再安装；`v1.6.1` 及以上版本可直接在首页「应用更新」中点击检查更新，或下载新版 APK 直接覆盖升级，无需卸载（保留 Shizuku 授权）。

## 功能演示

![Flyme小窗外点关闭功能演示](docs/media/feature-showcase.gif)

---

## 核心特性

- **零 Root / 零无障碍权限**：全程采用 **Shizuku（UID 2000）+ 普通悬浮窗（`SYSTEM_ALERT_WINDOW`）** 架构。
- **精准探测三星弹出视图**：
  - `FreeformUserService` 运行在 Shizuku 子进程，通过 `HiddenApiBypass` 反射 `IActivityTaskManager`（兼容 Android 14/15/16 的 `getAllRootTaskInfosOnDisplay`、`getAllRootTaskInfos` 与多签名 `getTasks`），筛选 `windowingMode == 5` 的可见顶层自由窗口，读取 `taskId`、`packageName` 与精确像素边界 `Rect`。
  - 版本无关的 `oneway ITaskStackListener` Binder 监听任务栈变化，并配合活动期轻量轮询同步拖拽/缩放后的窗口位置。
- **四边透明拦截遮罩（`MaskOverlayManager`）**：
  - 无小窗时完全移除视图、零内存/显存占用；仅在存在活跃小窗时动态挂载 **上、下、左、右 4 条透明 `View`**（`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`，不使用 `FLAG_NOT_TOUCHABLE`）。
  - 透明态清空背景并启用 `WILL_NOT_DRAW` 实现挂载后零重绘，同时规避 Android 16 全屏单窗模式触发的 `FLAG_WINDOW_IS_OBSCURED` 拦截干扰。
  - 通过 `WindowMetrics.windowInsets` 自动避让顶部状态栏与底部导航/手势条，并支持围绕小窗外扩安全边距（默认 `20dp`，保留边角缩放热区）与屏幕侧边手势避让（默认 `24dp`，避免挡住系统侧滑返回 / One Hand Operation +）。
  - 触摸判定采用预缓存的平方阈值 `touchSlopSq`，仅单指干净轻点（位移 ≤ `scaledTouchSlop` 且按下 `< 300ms`）触发外点动作，先派发关闭指令并启用 `220ms` 关闭动画连点护盾（`PostDismissShieldTracker`）静默吸收补点防止穿透后再撤除遮罩；支持**「彻底关闭（`removeTask`） / 退至后台（`moveTaskToBack`） / 收起为三星悬浮图标（`minimizeTaskById`）」** 3 种动作、**双击外部防误触**（`350ms`）以及**轻震反馈**；滑动或长按忽略。
- **系统安全受限感知与内置 FAQ**：
  - `OverlayRestrictionProbe` 事件驱动流式监测 `HIDE_NON_SYSTEM_OVERLAY_WINDOWS` 与 `mIsForceHiddenNonSystemOverlayWindow`，在系统权限/安全页面强制隐藏悬浮窗时主动提示用户，并在离开受保护界面后自动恢复；首页内置常见使用问题 FAQ 弹窗。
- **应用内检查更新与多渠道下载**：支持启动静默检查与手动检查更新，内置 GitHub 直连、自定义 HTTPS 加速镜像与浏览器兜底，下载自动校验 SHA-256 摘要与包名一致性并通过系统安装器完成覆盖升级。
- **全量中英文国际化与多屏边界隔离**：
  - 全量抽取 `values/strings.xml`（英文默认）与 `values-zh-rCN/strings.xml`（简体中文）；小窗与遮罩隔离内置主屏（`Display #0`），避免三星 DeX / 外接桌面模式误触发关闭，并在开发者诊断中输出 `inDesktopWindowing` 与外接屏任务统计。
- **应用白名单与多小窗共存保护**：
  - 仅通过 `<queries>` 查询桌面可启动应用（不申请 `QUERY_ALL_PACKAGES`），支持搜索勾选排除应用及在首页一键排除最近打开的小窗应用，命中白名单时自动撤罩。
  - 默认开启「多小窗共存时自动暂停拦截」开关：检测到屏内同时存在 2 个及以上可见自由窗口时自动暂停遮罩，避免点击第 2 个小窗时误关顶层小窗。
- **贴边暂存自动避让**：当三星小窗被左滑或右滑拖到屏幕边缘「贴边隐藏/暂存」（窗口宽度 ≥ 40% 移出屏外，兼容分屏背景下的屏幕宽度回退）时自动撤除遮罩、通知显示「贴边暂停」，挂机期间轮询自动降至 `1300ms`；点开或拖回屏内触发状态事件时立即开启短时 `65ms` 唤醒突发窗口（`1.2s`），确保拖回后极速恢复遮罩、立刻点击外部不穿透（多小窗并存时优先屏内正常小窗）。
- **软键盘智能避让、无缝恢复与僵尸状态自愈**：通过 `IInputMethodManager` 反射及 Display #0 流式 `IBinder.dump`（`window displays` `mImeControlTarget` / `InsetsSource type=ime` 与早停解析，结合 `mGivenVisibleInsets` / `mGivenContentInsets` 精确计算实际可见高度，兼容 CyIME 等第三方输入法）实时感知软键盘弹出与收起，底部键盘自动收缩下遮罩，悬浮键盘或边界未知时整组隐藏遮罩，打字不误关；键盘激活期采用三段式退避快检（`75ms / 120ms / 220ms`）并保留 `View.GONE` 热槽位，收起后按 `BOTTOM → RIGHT → LEFT → TOP` 优先恢复并执行 `60ms / 220ms` 双阶段边界复检；同时在关闭小窗后执行 `+180ms / +450ms` 两次零闲置开销的僵尸 IME 自愈检测，避免 One UI / Android 16 收起键盘后立刻关窗触发的输入法卡死导致 **FV 悬浮球返回失效**或**三星侧边栏隐藏**。
- **可选「小窗底部小白条（魅族手势）」（`v1.7.0+`）**：
  - 默认关闭、按需开启；开启后在小窗底边外侧正下方挂载独立窄胶囊窗口 `FlymeCloseMask_HANDLE`（黑白双对比度 + 阻尼拉长 + 轻震反馈），默认**下滑调用三星原生过渡动画切换全屏**（`IMultiTaskingBinder.exitMultiWindow`）、**上滑收起为悬浮图标**，两方向均支持自定义为全屏 / 悬浮图标 / 彻底关闭 / 退至后台 / 无动作。
  - 当小窗底边贴近屏幕底部/导航栏、超出屏幕外、弹出软键盘、贴边暂存、多小窗暂停或处于受保护页面时自动隐藏，绝不遮挡应用输入区或抢占系统回桌面手势。
- **极致轻量化与省电优化**：
  - 无小窗且监听器就绪时纯事件驱动、**0 定时轮询**；正常小窗活跃期 `300ms` 灵敏跟踪，静止 ≥ `3s` 自动平滑退避至 `800ms`；息屏彻底注销 `ITaskStackListener` 并撤罩暂停探针，亮屏即时恢复；突发任务栈回调通过 `AtomicBoolean` 合并防抖（活跃期 `35ms` / 空闲期 `12ms`），配合开窗过渡态提前识别（`isVisibleRequested`）、首次挂载仅走超轻量 IME 快路径、关闭指令先于撤罩与震动派发、禁用遮罩窗口过渡动画及冷却期满自动补挂，大幅缩短开窗挂载与外点关闭延迟。
  - `FreeformProbeEngine` 全反射字段/方法缓存、先以原始类型剪枝跳过约 90% 后台不可见任务、`FreeformWindowInfo` 在主界面退后台后仅几何变化才广播 IPC，配合异步 `oneway` Binder 调用消除主线程阻塞。
  - 缓存通知 `PendingIntent` 并在应用通知/渠道关闭时跳过通知更新；`ProbeProcessGuard` 在探针启动时自动清理旧版孤儿 `:freeform_probe` 进程并配备 0 回调 `15s` 自退守护；提供 `specialUse` 前台保活服务、控制中心快捷磁贴、Shizuku 恢复自动启动与折叠式「开发者诊断」调试区，Release APK 经 R8 裁剪约 **2.61 MB**。

---

## 快速使用

1. 前往 [Releases 最新版本页](https://github.com/blooflyrich/flyme-freeform-close/releases/latest) 下载最新 `APK` 并安装到三星手机。
2. 安装并启动 **Shizuku**（[GitHub Releases 下载](https://github.com/RikkaApps/Shizuku/releases/latest) ｜ [Google Play](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) ｜ [中文官网](https://shizuku.rikka.app/zh-hans/)）：
   - **免电脑无线调试启动（Android 11+）**：在手机 `设置 → 开发者选项` 开启 **无线调试**，按 [Shizuku 官方中文启动指南](https://shizuku.rikka.app/zh-hans/guide/setup/) 完成配对并点击「启动」（也支持电脑 ADB 或 Root 启动）。
3. 打开本应用，依次授予 **Shizuku 授权**、**悬浮窗权限** 与 **电池优化白名单（不受限制）**。
4. 开启 **服务总开关**（或直接下拉控制中心添加 **「小窗外点关闭」** 快捷磁贴一键启停）。
5. **隐藏常驻通知条（可选）**：Android 13–16 下可直接长按通知栏常驻通知 → 设置 → 关闭该通知类别（或关闭本应用通知权限），服务仍可保持前台保活优先级且不会闪退。
6. **搭配三星侧边栏 / 第三方悬浮球建议**：开启小窗时建议将「屏幕边缘避让」保持在 `20–24dp`，避免遮罩压住三星侧边栏把手边缘；无小窗时本应用为 0 悬浮窗、0 轮询，且 `v1.6.2+` 已内置关闭后僵尸 IME 自愈机制，可确保 FV 悬浮球返回手势与三星侧边栏正常呼出。
7. **应用内检查更新**：`v1.6.1+` 用户可直接在首页「应用更新」卡片中检查并下载更新（支持 GitHub 直连与自定义 HTTPS 镜像），直接覆盖安装并保留 Shizuku 授权。

---

## 本地构建

- **环境要求**：JDK 17、Android SDK (`compileSdk = 35` / `minSdk = 33`)。
- 在工程根目录执行：

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

> **Windows 提示**：如果本机路径包含中文字符，AGP 编译 `.aidl` 时可能触发 `MalformedInputException`。请将工程放在纯英文路径下构建，或使用 `subst` 映射临时英文盘符后再执行 Gradle。

### Release 签名配置（可选，默认回退 debug）

- **本地固定签名**：在仓库根目录创建已被 `.gitignore` 忽略的 `keystore.properties`（包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），Gradle 会自动切换为固定 Release 签名以支持持续覆盖升级；未配置时自动回退默认 `debug.keystore`。
- **GitHub Actions 自动发版**：在仓库 Secrets 中配置 `RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`，发版工作流将自动校验 Tag 与 `versionName` 一致性并使用正式密钥签名。

---

## 项目进度

版本演进、性能优化明细与 S24 Ultra 实机验收记录请参见 [PROGRESS.md](PROGRESS.md)，后续版本迭代规划与接力约定请参见 [ROADMAP.md](ROADMAP.md)。

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
