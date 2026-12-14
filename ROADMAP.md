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
3. **下阶段开局接力提示词（做 `v1.4.0` 时新建对话直接复制）**：

```text
请先只读阅读 d:\harness\app-s24u 下的 ROADMAP.md、PROGRESS.md 和 LOCAL_ENV.md（如有需要再按文档指向读具体源码），按既定规划与本机 D 盘环境约束实施 v1.4.0。
```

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

### 里程碑 2：`v1.4.0` —— 日常产品体验与多场景边界（待实施 ⬜）
- [ ] **应用排除列表 / 白名单**：`AndroidManifest.xml` 仅声明 `<queries>`（`MAIN/LAUNCHER`，不申请 `QUERY_ALL_PACKAGES`），持久化排除包名集合，UI 支持搜索勾选应用及一键排除最近小窗 App，命中时自动撤罩并标注「白名单跳过」。
- [ ] **多小窗共存保护（已确认方案）**：探测携带屏内可见小窗列表/数量；**提供用户开关且默认开启「多小窗共存时自动暂停拦截」**，避免点击第 2 个小窗误关顶层小窗。
- [ ] **系统栏避让与边界加固**：`MaskGeometryCalculator` 接入 `WindowMetrics.windowInsets` 避让顶部状态栏与底部导航栏（防误触三键导航/手势条）；修复分屏背景下 `fallbackScreenW` 缺失导致贴边判定的边界；修复 `ImeProbe` Path 3 切换悬浮键盘缓存失效与打字静止期 dump 频次调优。
- [ ] **主界面重构与权限流程修复**：首页收束为「状态 + 总开关 + 权限（全绿自动折叠）+ 常用配置」，将绑定/刷新/红罩调试/任务树抓取/日志终端折叠进底部「开发者诊断」；修复 Shizuku 未启动一键拉起 App、通知永久拒绝跳转系统通知设置；持久化守护开关偏好并支持 Shizuku 恢复时可选自动启动。

### 里程碑 3：`v1.5.0` —— 进阶手感、透明提示与开源国际化（待实施 ⬜）
- [ ] **关闭动作与触感增强**：实机调研 `moveTaskToBack` / 退后台可行性，支持「彻底关闭 vs 退后台（若系统可行）」、轻触震动反馈（Haptic）开关、可选「双击外部关闭」防误触模式。
- [ ] **设置页受限感知与内置 FAQ**：识别底层安全窗口（如 `com.android.settings`）导致的系统隐藏，界面提供清晰状态说明与简明 FAQ。
- [ ] **全量国际化与多屏调研**：抽离所有硬编码文本至 `values/strings.xml`（英文）与 `values-zh-rCN/strings.xml`（中文），清理 `phase2_banner_*` 等历史命名；调研三星 DeX / 外接屏动态 `displayId` 适配边界。
