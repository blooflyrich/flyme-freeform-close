# Flyme小窗外点关闭 (S24U)

[![Latest Release](https://img.shields.io/github/v/release/blooflyrich/flyme-freeform-close?display_name=tag&label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=1B6EF3)](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/blooflyrich/flyme-freeform-close/total?label=%E7%B4%AF%E8%AE%A1%E4%B8%8B%E8%BD%BD&color=1E8E3E)](https://github.com/blooflyrich/flyme-freeform-close/releases)
[![Android](https://img.shields.io/badge/One%20UI-Android%2014--16-3DDC84)](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)
[![APK Size](https://img.shields.io/badge/APK-%E7%BA%A6%202.61%20MB-5E81AC)](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)
[![License](https://img.shields.io/github/license/blooflyrich/flyme-freeform-close?label=%E5%BC%80%E6%BA%90%E5%8D%8F%E8%AE%AE)](LICENSE)

专为 **三星 Galaxy S24 Ultra（One UI / Android 14–16，免 Root、免无障碍服务）** 打造的原生 Kotlin 工具应用，复刻魅族 Flyme 小窗的 **「点击外部空白区域消除悬浮窗」** 与可选的 **「底部小横条手势（下滑全屏 / 上滑悬浮图标）」** 交互。

> [!TIP]
> **安装包下载传送门**
> 👉 **[直达最新正式版 Releases 下载 APK](https://github.com/blooflyrich/flyme-freeform-close/releases/latest)** ｜ [查看全部历史版本](https://github.com/blooflyrich/flyme-freeform-close/releases)
>
> **前置依赖 Shizuku**：本工具免 Root、免无障碍，需搭配 Shizuku 使用 → **[Shizuku 官方下载（GitHub Releases）](https://github.com/RikkaApps/Shizuku/releases/latest)** ｜ [Google Play](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) ｜ [无线调试启动教程](https://shizuku.rikka.app/zh-hans/guide/setup/)
>
> 进入 Releases 页面后在底部 **Assets** 中下载 `flyme-freeform-close-v*.apk` 即可安装。**重要提示**：自 `v1.6.1` 起正式启用固定 Release 签名，从 `v1.6.0` 及更早版本升级需先卸载旧版再安装；`v1.6.1` 及以上版本可直接在首页「应用更新」中点击检查更新，或下载新版 APK 直接覆盖升级，无需卸载（保留 Shizuku 授权）。

## 功能演示

![Flyme小窗外点关闭 v1.7.0 核心功能演示（点击外部消除悬浮窗 & 底部小横条手势）](docs/media/feature-showcase.gif)

🎬 **[查看 / 下载完整 1080p 宣传视频（`v1.7.0`，含配乐与全功能动画演示）](docs/media/flyme-freeform-close-intro-v1.7.0.mp4)**

---

## 核心亮点与实测数据（`v1.7.1`）

| 维度 | 当前实现与实测表现 |
| :--- | :--- |
| **权限架构** | 零 Root / 零无障碍，仅需 Shizuku (`UID 2000`) + 悬浮窗权限 (`SYSTEM_ALERT_WINDOW`) |
| **核心交互** | 4 边透明遮罩外点秒关 + 可选底部小横条 `FlymeCloseMask_HANDLE`（下滑全屏 / 上滑悬浮图标） |
| **开窗挂载延迟** | 冷启动实测 **`47ms` 首条遮罩 / `70ms` 全 4 条 / `87ms` 绘制完成**（优化前基线 `527–632ms`） |
| **防穿透与自愈** | `220ms` 关闭动画连点护盾 + 精确键盘可触控区顶/底双缺口闭合 + `+180ms / +450ms` 僵尸 IME 自愈 |
| **待机功耗** | 无小窗且监听器就绪时纯事件驱动、**0 定时轮询**；息屏/锁屏彻底注销监听 |
| **体积与测试** | R8 裁剪约 **2.61 MB**（`2,741,389` 字节）；**17 个测试套件共 86 项单测全绿**，Lint 0 错误 |
| **升级与签名** | `v1.6.1` 起启用固定 PKCS12 Release 签名，内置应用内检查更新与 SHA-256 校验 |

---

## 核心特性

### 1. 可选「小窗底部小横条（魅族手势）」（`v1.7.0` 新增）
- **独立双对比度胶囊**：默认关闭、按需在首页「常用配置」开启。开启后在小窗底边外侧正下方挂载第 5 个独立窄胶囊悬浮窗 `FlymeCloseMask_HANDLE`（`56dp × 3.2dp`，半透明白填充 `0x99FFFFFF` + `0.75dp` 细描边 `0x26000000`），静止 `1.6s` 自动柔暗至 `0.38f`，触碰即 `70ms` 提亮并微宽 `+10dp`。
- **自定义双向手势**：默认 **下滑调用三星原生过渡动画切换全屏**（`IMultiTaskingBinder.exitMultiWindow(tokenBinder, true)`，按需实时获取 `token`）、**上滑收起为三星悬浮图标**（`minimizeTaskById`）；下滑 / 上滑两方向均可独立自定义为 **全屏 / 悬浮图标 / 彻底关闭 / 退至后台 / 无动作**，支持轻震反馈。
- **拖动淡隐与轻量跟随**：开启 `FLAG_WATCH_OUTSIDE_TOUCH`，拖动小窗瞬间 `65ms` 将绘制层淡隐至 `0f`（保持窗口 `alpha = 1.0f`，规避 Android 16 低透明度丢弃触摸），零遮挡小窗内容；松手后经轻量 `140ms` 唤醒窗口（节流 `600ms`、连续静态触碰上限保护）跟随至新底边并 `160ms` 柔和淡入。
- **全场景自动隐藏**：小窗底边贴近屏幕底部/导航栏、超出屏幕外、弹出软键盘、贴边暂存、多小窗暂停、命中白名单或处于受保护系统页面时自动隐藏，绝不遮挡应用输入区或抢占系统上滑回桌面手势。

### 2. 四边透明拦截遮罩与极速响应
- **精准探测三星弹出视图**：`FreeformUserService` 运行在 Shizuku 子进程，通过 `HiddenApiBypass` 反射 `IActivityTaskManager`（兼容 Android 14/15/16 的 `getAllRootTaskInfosOnDisplay`、`getAllRootTaskInfos` 与多签名 `getTasks`），筛选 `windowingMode == 5` 的可见顶层自由窗口，读取 `taskId`、`packageName` 与精确像素边界 `Rect`。
- **零重绘 4 窗架构（`MaskOverlayManager`）**：无小窗时完全移除视图、零显存/内存占用；活跃小窗挂载 **上、下、左、右 4 条透明 `View`**（`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`），透明态启用 `WILL_NOT_DRAW` 零重绘，规避 Android 16 全屏单窗 `FLAG_WINDOW_IS_OBSCURED` 告警与低透明度丢点。
- **系统栏与无手势条零盲区**：通过 `WindowMetrics.windowInsets` 避让顶部状态栏与底部导航栏；全面屏隐藏手势提示条模式（`NavigationBarModeGesturalNoHint`）下仅扣除 `navigationBars().bottom`，不再误扣 `mandatorySystemGestures.bottom`（`117px`），大尺寸小窗底栏同样能拦截关闭，上滑回桌面不受影响。
- **可调安全边距**：支持小窗外扩安全边距（默认 `20dp`，保留边角缩放热区）与屏幕侧边手势避让宽度（默认 `24dp`，防挡系统侧滑返回 / One Hand Operation + / 三星侧边栏），滑块范围 `0–40dp`。
- **极速挂载与连点护盾**：结合 `TaskInfo.isVisibleRequested` 过渡态提前识别、`12ms` 空闲防抖、`<1ms` `probeImeFastPathOnly()` 轻量快路径（完整 dump 延后 `65ms`、受保护窗口检查延后 `480ms`）、禁用遮罩窗口过渡动画（`windowAnimations = 0` + `PRIVATE_FLAG_NO_MOVE_ANIMATION`）及 `CloseCooldownTracker.remainingMs()` 冷却期满自动补挂，将冷启动挂载压至 **`47ms / 70ms / 87ms`**；点击外部先派发关闭指令，并启用 **`220ms` 关闭动画连点护盾（`PostDismissShieldTracker`）** 静默吸收补点防止穿透底层应用。

### 3. 三大外点动作与防误触手感
- **外点动作 3 选 1**：支持随时切换 **彻底关闭（`removeTask`） / 退至后台（`moveTaskToBack`） / 收起为三星悬浮图标（`minimizeTaskById`）**。
- **精准手势判定**：采用预缓存平方阈值 `touchSlopSq`，仅单指干净轻点（位移 ≤ `scaledTouchSlop` 且按下 `< 300ms`）触发，滑动、长按与多指手势自动忽略。
- **双击防误触 & 轻震反馈**：内置 `DoubleTapGate`（默认 `350ms` 超时 + `scaledDoubleTapSlop` 容差，切窗自动重置），可选开启「双击外部再执行」与 `VibrationEffect.EFFECT_TICK` 轻震反馈。

### 4. 全场景智能避让与僵尸 IME 自愈（`v1.7.1` 强化）
- **贴边暂存自动避让**：小窗左/右滑贴边隐藏（宽度 ≥ 40% 移出屏外，兼容分屏背景 `fallbackScreenW`）时自动撤罩并降至 `1300ms`；点开或拖回屏内触发 `65ms` 唤醒突发窗口（`1.2s`），立刻恢复拦截不穿透。
- **软键盘避让、精确可触控区补缺、热槽位与僵尸状态自愈**：流式解析 Display #0 `mImeControlTarget` 作为键盘可见性权威来源，并按名称过滤抓取 `dumpsys window InputMethod`（体积较全量 `windows` 降 5.3 倍，兼容不支持名称过滤的 ROM 自动回退，稳态缓存 TTL `5000ms` / 瞬态重试 `200ms`）独立解析单矩形 `touchable region`（不受 `mGivenVisibleInsets` 短路，严格校验 `isVisible=true`、`mHasSurface!=false`、`mGivenInsetsPending!=true`）；有精确 `imeTouchableBounds` 时顶沿缓冲从 `10dp` 收紧至 **`2dp`**（缺失/多矩形/全屏容器自动回退 `10dp`），且当 `imeTouchableBounds.bottom < navSafeBottom` 时复用既有 `Slot.BOTTOM` 原地补齐键盘底部留空带（如 CyIME 底部 `12dp` 空白），零新增悬浮窗且收起时原地平滑扩回不闪帧；悬浮键盘或边界未知时整组隐藏。激活期采用三段式退避快检（**`75ms / 120ms / 220ms`**，`IME_FULL_REFRESH_MODULO = 8`）并保留 `View.GONE` 热槽位，收起后按 **`BOTTOM → RIGHT → LEFT → TOP`** 优先恢复并执行 **`60ms / 220ms`** 双阶段复检。关闭小窗后执行 **`+180ms / +450ms`** 两次零闲置开销的僵尸 IME 自愈检测，避免 One UI / Android 16 收起键盘立刻关窗导致的输入法卡死，**修复 FV 悬浮球返回失效与三星侧边栏隐藏**。
- **多小窗共存 & 应用白名单**：默认开启「多小窗共存时自动暂停拦截」（屏内 ≥ 2 个可见小窗自动撤罩）；仅通过 `<queries>` 枚举桌面应用（免 `QUERY_ALL_PACKAGES`），支持搜索勾选与首页一键排除最近小窗应用。
- **受保护系统窗口感知 & DeX 隔离**：`OverlayRestrictionProbe` 事件驱动监测 `HIDE_NON_SYSTEM_OVERLAY_WINDOWS`，受系统保护隐藏悬浮窗时主动提示并在离开后自动恢复；探测与遮罩刻意限定主屏（`Display #0`），避免干扰三星 DeX / 外接桌面模式。

### 5. 应用内检查更新与多渠道安全下载（`v1.6.0`）
- **纯 Kotlin 零新增依赖**：支持启动静默检查（默认开启，24 小时节流）与手动检查，首页展示新版提示横幅与「应用更新」卡片。
- **多渠道与双重安全校验**：内置 **GitHub 直连**（API → Web 302 重定向回退）、**自定义 HTTPS 加速镜像**与**浏览器兜底**；流式下载强制 `https://`、拒绝 HTML 错误页、限制 5 跳与 50 MB 上限，自动校验 **SHA-256 摘要**与**包名一致性**，经 `FileProvider` 调用系统安装器覆盖升级（授权未知来源后返回自动续装）。

### 6. 控制台、进程守护与省电优化
- **分层 5 卡片控制台**：状态总开关 + FAQ、运行权限（`4/4` 全绿自动折叠）、常用配置（含底部小横条开关与双向手势设置）、开发者诊断（默认折叠：绑定/重连、红罩/蓝热区调试、任务树抓取与日志终端）、应用更新。
- **孤儿清理与自愈**：`ProbeProcessGuard` 在探针启动时自动清理旧版孤儿 `:freeform_probe` 进程并配备 0 回调 `15s` 自退守护；`UserService` 断连退避重连（`1s → 2s → 5s → 10s → 15s`）；息屏/锁屏彻底注销监听，使用 `ContextCompat.RECEIVER_EXPORTED` 适配 One UI `ACTION_USER_PRESENT` 解锁恢复；屏幕旋转双阶段重算坐标；支持控制中心快捷磁贴与 Shizuku 就绪自动启动。
- **全量中英文国际化 & 底层轻量**：`values/strings.xml`（英文默认）与 `values-zh-rCN/strings.xml`（简体中文）1:1 覆盖，内置 7 项 FAQ；全反射缓存、原始类型剪枝跳过约 90% 后台任务、主界面退后台后仅几何变化广播 IPC、`oneway` 异步 Binder、通知 `PendingIntent` 缓存与静音跳过。

---

## 快速使用

1. 前往 [Releases 最新版本页](https://github.com/blooflyrich/flyme-freeform-close/releases/latest) 下载最新 `APK` 并安装到三星手机。
2. 安装并启动 **Shizuku**（[GitHub Releases 下载](https://github.com/RikkaApps/Shizuku/releases/latest) ｜ [Google Play](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) ｜ [中文官网](https://shizuku.rikka.app/zh-hans/)）：
   - **免电脑无线调试启动（Android 11+）**：在手机 `设置 → 开发者选项` 开启 **无线调试**，按 [Shizuku 官方中文启动指南](https://shizuku.rikka.app/zh-hans/guide/setup/) 完成配对并点击「启动」（也支持电脑 ADB 或 Root 启动）。
3. 打开本应用，依次授予 **Shizuku 授权**、**悬浮窗权限**、**通知权限** 与 **电池优化白名单（不受限制）**（就绪后权限卡片自动折叠为 `4/4`）。
4. 开启 **服务总开关**（或下拉控制中心添加 **「小窗外点关闭」** 快捷磁贴一键启停）；如需魅族小窗底部横条手势，可在「常用配置」按需开启 **「小窗底部小白条（魅族手势）」**。
5. **隐藏常驻通知条（可选）**：Android 13–16 下可长按通知栏常驻通知 → 设置 → 关闭该通知类别（或关闭本应用通知权限），服务仍可保持前台保活优先级且不会闪退。
6. **搭配三星侧边栏 / 第三方悬浮球建议**：建议将「屏幕边缘避让」保持在 `20–24dp`，避免遮罩压住三星侧边栏把手边缘；无小窗时为 0 悬浮窗、0 轮询，且 `v1.6.2+` 已内置关闭后僵尸 IME 自愈机制，确保 FV 悬浮球返回手势与三星侧边栏正常呼出。
7. **应用内检查更新**：`v1.6.1+` 用户可直接在首页「应用更新」卡片中检查并下载更新（支持 GitHub 直连与自定义 HTTPS 镜像），直接覆盖安装并保留 Shizuku 授权。

---

## 本地构建

- **环境要求**：JDK 17、Android SDK (`compileSdk = 35` / `minSdk = 33`)。
- 在工程根目录执行：

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

> **Windows 提示**：如果本机路径包含中文字符，AGP 编译 `.aidl` 时可能触发 `MalformedInputException`。请将工程放在纯英文路径下构建，或使用 `subst` 映射临时英文盘符后再执行 Gradle。

### Release 签名配置（可选，默认回退 debug）

- **本地固定签名**：在仓库根目录创建已被 `.gitignore` 忽略的 `keystore.properties`（包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），Gradle 会自动切换为固定 Release 签名以支持持续覆盖升级；未配置时自动回退默认 `debug.keystore`。
- **GitHub Actions 自动发版**：在仓库 Secrets 中配置 `RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`，发版工作流将自动校验 Tag 与 `versionName` 一致性，通过 `:app:lintRelease` 门禁并使用正式密钥签名发布。

---

## 项目进度

版本演进、性能优化明细与 S24 Ultra 实机验收记录请参见 [PROGRESS.md](PROGRESS.md)，后续版本迭代规划与接力约定请参见 [ROADMAP.md](ROADMAP.md)。

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
