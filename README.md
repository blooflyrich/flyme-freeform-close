# Flyme小窗外点关闭 (S24U)

专为 **三星 Galaxy S24 Ultra（One UI / Android 14–16，免 Root、免无障碍服务）** 设计的原生 Kotlin 工具应用，复刻魅族 Flyme 小窗的**「点击悬浮窗外部空白区域，不穿透到底层应用，并立刻关闭当前悬浮窗」**交互。

---

## 核心特性

- **零 Root / 零无障碍权限**：全程采用 **Shizuku（UID 2000）+ 普通悬浮窗（`SYSTEM_ALERT_WINDOW`）** 架构。
- **精准探测三星弹出视图**：
  - `FreeformUserService` 运行在 Shizuku 子进程，通过 `HiddenApiBypass` 反射 `IActivityTaskManager`（兼容 Android 14/15/16 的 `getAllRootTaskInfosOnDisplay`、`getAllRootTaskInfos` 与多签名 `getTasks`），筛选 `windowingMode == 5` 的可见顶层自由窗口，读取 `taskId`、`packageName` 与精确像素边界 `Rect`。
  - 版本无关的 `oneway ITaskStackListener` Binder 监听任务栈变化，并配合活动期轻量轮询同步拖拽/缩放后的窗口位置。
- **四边透明拦截遮罩（`MaskOverlayManager`）**：
  - 无小窗时完全移除视图、零内存/显存占用；仅在存在活跃小窗时动态挂载 **上、下、左、右 4 条透明 `View`**（`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`，不使用 `FLAG_NOT_TOUCHABLE`）。
  - 支持围绕小窗外扩安全边距（默认 `20dp`，保留边角缩放热区）与屏幕侧边手势避让（默认 `24dp`，避免挡住系统侧滑返回 / One Hand Operation +）。
  - 仅单指干净轻点（位移 ≤ `scaledTouchSlop` 且按下 `< 300ms`）触发 `IActivityTaskManager.removeTask(taskId)` 秒关小窗并立即撤除遮罩；滑动或长按忽略。
- **贴边暂存自动避让**：当三星小窗被左滑或右滑拖到屏幕边缘「贴边隐藏/暂存」（窗口宽度 ≥ 40% 移出屏外）时自动撤除遮罩、通知显示「贴边暂停」，避免点击外部误关；点开或拖回屏内后自动恢复遮罩（多小窗并存时优先屏内正常小窗）。
- **软键盘智能避让与无缝恢复**：通过 `IInputMethodManager` 反射（及流式 `IBinder.dump` 兜底）实时感知软键盘弹出与边界，底部键盘自动收缩下遮罩，悬浮键盘或边界未知时整组隐藏遮罩，打字不误关；键盘弹出期间启用 `80ms` 超轻量 IME 快检，收起键盘后无缝恢复遮罩。
- **极致轻量化与省电优化**：
  - 无小窗时纯事件驱动、**0 定时轮询**；息屏自动撤罩并暂停探针；关闭总开关且退后台后自动解绑退出 Shizuku 子进程。
  - `FreeformProbeEngine` 全反射字段/方法缓存、非小窗任务快速跳过、贴边挂机跳过 IME 探测、后台按需日志 IPC，Release APK 经 R8 裁剪仅约 **2.3 MB**。
  - 提供 `specialUse` 前台保活服务、控制中心快捷磁贴、以及半透明红色调试可视化开关（`#33FF0000`）。

---

## 快速使用

1. 前往 [Releases](../../releases) 下载最新 `APK` 并安装到三星手机。
2. 先在 **Shizuku** 中启动服务（无线调试或 ADB）。
3. 打开本应用，依次授予 **Shizuku 授权**、**悬浮窗权限** 与 **电池优化白名单（不受限制）**。
4. 开启 **服务总开关**（或直接下拉控制中心添加 **「小窗外点关闭」** 快捷磁贴一键启停）。
5. **隐藏常驻通知条（可选）**：Android 13–16 下可直接长按通知栏常驻通知 → 设置 → 关闭该通知类别（或关闭本应用通知权限），服务仍可保持前台保活优先级且不会闪退。

---

## 本地构建

- **环境要求**：JDK 17、Android SDK (`compileSdk = 35` / `minSdk = 33`)。
- 在工程根目录执行：

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

> **Windows 提示**：如果本机路径包含中文字符，AGP 编译 `.aidl` 时可能触发 `MalformedInputException`。请将工程放在纯英文路径下构建，或使用 `subst` 映射临时英文盘符后再执行 Gradle。

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
