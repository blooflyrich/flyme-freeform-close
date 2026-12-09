package com.flymeclose.s24.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.flymeclose.s24.R
import com.flymeclose.s24.aidl.FreeformWindowInfo
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.databinding.ActivityMainBinding
import com.flymeclose.s24.service.FreeformGuardService
import com.flymeclose.s24.shizuku.ServiceConnectionState
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import com.flymeclose.s24.util.PermissionHelper
import com.flymeclose.s24.util.ShizukuStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var updatingServiceSwitch = false
    private var updatingDebugSwitch = false
    private var updatingSliders = false

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        ShizukuFreeformClient.appendClientLog("POST_NOTIFICATIONS permission result: $granted")
        refreshPermissionUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        OverlaySettingsRepository.init(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()
        ShizukuFreeformClient.init()
        setupListeners()
        observeClientFlows()
    }

    override fun onStart() {
        super.onStart()
        ShizukuFreeformClient.setUiForegroundActive(true)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionUi()
        ShizukuFreeformClient.evaluateConnectionState()
    }

    override fun onStop() {
        ShizukuFreeformClient.setUiForegroundActive(false)
        super.onStop()
    }

    private fun applySystemBarInsets() {
        val initialPaddingLeft = binding.rootScroll.paddingLeft
        val initialPaddingTop = binding.rootScroll.paddingTop
        val initialPaddingRight = binding.rootScroll.paddingRight
        val initialPaddingBottom = binding.rootScroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                initialPaddingLeft + bars.left,
                initialPaddingTop + bars.top,
                initialPaddingRight + bars.right,
                initialPaddingBottom + bars.bottom
            )
            insets
        }
    }

    private fun setupListeners() {
        binding.btnBindService.setOnClickListener {
            when (ShizukuFreeformClient.connectionState.value) {
                ServiceConnectionState.SHIZUKU_NOT_RUNNING -> {
                    Toast.makeText(this, "请先启动 Shizuku 服务", Toast.LENGTH_SHORT).show()
                }
                ServiceConnectionState.PERMISSION_REQUIRED -> {
                    ShizukuFreeformClient.requestPermission()
                }
                else -> {
                    ShizukuFreeformClient.bind()
                }
            }
        }

        binding.btnRefreshNow.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) {
                val info = ShizukuFreeformClient.refreshNow()
                withContext(Dispatchers.Main) {
                    if (info == null) {
                        Toast.makeText(this@MainActivity, "UserService 未连接", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            if (info.hasFreeform) "已刷新: taskId=${info.taskId}" else "已刷新: 当前无小窗",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        binding.switchGuardService.setOnCheckedChangeListener { _, isChecked ->
            if (updatingServiceSwitch) return@setOnCheckedChangeListener
            if (isChecked) {
                val shizukuStatus = PermissionHelper.getShizukuStatus()
                val overlayGranted = Settings.canDrawOverlays(this)
                when {
                    shizukuStatus != ShizukuStatus.GRANTED -> {
                        revertServiceSwitch(false)
                        Toast.makeText(this, "请先启动并授权 Shizuku", Toast.LENGTH_SHORT).show()
                    }
                    !overlayGranted -> {
                        revertServiceSwitch(false)
                        Toast.makeText(this, "请先授予悬浮窗权限 (SYSTEM_ALERT_WINDOW)", Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        FreeformGuardService.start(this)
                    }
                }
            } else {
                FreeformGuardService.stop(this)
            }
        }

        binding.switchDebugRed.setOnCheckedChangeListener { _, isChecked ->
            if (updatingDebugSwitch) return@setOnCheckedChangeListener
            OverlaySettingsRepository.setDebugRedOverlay(isChecked)
        }

        binding.sliderFreeformMargin.addOnChangeListener { _, value, fromUser ->
            if (updatingSliders || !fromUser) return@addOnChangeListener
            val dp = value.toInt()
            binding.tvFreeformMarginValue.text = "$dp dp"
            OverlaySettingsRepository.setFreeformMarginDp(dp)
        }

        binding.sliderEdgeMargin.addOnChangeListener { _, value, fromUser ->
            if (updatingSliders || !fromUser) return@addOnChangeListener
            val dp = value.toInt()
            binding.tvEdgeMarginValue.text = "$dp dp"
            OverlaySettingsRepository.setEdgeGestureMarginDp(dp)
        }

        binding.btnGrantShizuku.setOnClickListener {
            ShizukuFreeformClient.requestPermission()
        }

        binding.btnGrantOverlay.setOnClickListener {
            runCatching {
                startActivity(PermissionHelper.createOverlaySettingsIntent(this))
            }.onFailure {
                startActivity(PermissionHelper.createAppDetailsIntent(this))
            }
        }

        binding.btnGrantNotification.setOnClickListener {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        binding.btnGrantBattery.setOnClickListener {
            runCatching {
                startActivity(PermissionHelper.createBatteryWhitelistIntent(this))
            }.onFailure {
                startActivity(PermissionHelper.createAppDetailsIntent(this))
            }
        }

        binding.btnCloseFreeform.setOnClickListener {
            val current = ShizukuFreeformClient.windowInfo.value
            if (!current.hasFreeform || current.taskId <= 0) {
                Toast.makeText(this, "当前未检测到活跃小窗", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            lifecycleScope.launch(Dispatchers.IO) {
                val (ok, elapsedMs) = ShizukuFreeformClient.closeCurrentFreeform()
                withContext(Dispatchers.Main) {
                    val msg = if (ok) {
                        "已关闭小窗 taskId=${current.taskId} (${elapsedMs}ms)"
                    } else {
                        "关闭失败 taskId=${current.taskId}，请查看下方日志"
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnDumpAllTasks.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) {
                val dump = ShizukuFreeformClient.dumpDiagnostics()
                ShizukuFreeformClient.appendClientLog("TaskDump:\n$dump")
                withContext(Dispatchers.Main) {
                    copyToClipboard("FreeformDiagnostics", dump)
                    Toast.makeText(this@MainActivity, "全量任务诊断已写入日志并复制到剪贴板", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnCopyLogs.setOnClickListener {
            val text = ShizukuFreeformClient.logs.value.joinToString("\n")
            copyToClipboard("FreeformLogs", text)
            Toast.makeText(this, "日志已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLogs.setOnClickListener {
            ShizukuFreeformClient.clearLogs()
        }
    }

    private fun observeClientFlows() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    ShizukuFreeformClient.connectionState.collect { state ->
                        renderConnectionState(state)
                    }
                }
                launch {
                    FreeformGuardService.isRunning.collect { running ->
                        revertServiceSwitch(running)
                    }
                }
                launch {
                    FreeformGuardService.maskStatus.collect { status ->
                        binding.tvMaskStateSummary.text = status
                        renderWindowInfo(ShizukuFreeformClient.windowInfo.value)
                    }
                }
                launch {
                    OverlaySettingsRepository.settings.collect { settings ->
                        updatingDebugSwitch = true
                        binding.switchDebugRed.isChecked = settings.debugRedOverlay
                        updatingDebugSwitch = false

                        updatingSliders = true
                        binding.sliderFreeformMargin.value = settings.freeformMarginDp.toFloat()
                        binding.tvFreeformMarginValue.text = "${settings.freeformMarginDp} dp"
                        binding.sliderEdgeMargin.value = settings.edgeGestureMarginDp.toFloat()
                        binding.tvEdgeMarginValue.text = "${settings.edgeGestureMarginDp} dp"
                        updatingSliders = false
                    }
                }
                launch {
                    ShizukuFreeformClient.windowInfo.collect { info ->
                        renderWindowInfo(info)
                    }
                }
                launch {
                    ShizukuFreeformClient.logs.collect { lines ->
                        val tail = lines.takeLast(30)
                        binding.tvLogConsole.text = if (tail.isEmpty()) {
                            "暂无日志"
                        } else {
                            tail.joinToString("\n")
                        }
                    }
                }
            }
        }
    }

    private fun revertServiceSwitch(checked: Boolean) {
        updatingServiceSwitch = true
        binding.switchGuardService.isChecked = checked
        updatingServiceSwitch = false
    }

    private fun refreshPermissionUi() {
        val snap = PermissionHelper.snapshot(this)
        val okColor = ContextCompat.getColor(this, R.color.status_ok)
        val warnColor = ContextCompat.getColor(this, R.color.status_warn)
        val errColor = ContextCompat.getColor(this, R.color.status_err)

        when (snap.shizukuStatus) {
            ShizukuStatus.GRANTED -> {
                binding.tvShizukuPerm.text = "已授权 (UID 2000 就绪)"
                binding.tvShizukuPerm.setTextColor(okColor)
                binding.btnGrantShizuku.isEnabled = false
            }
            ShizukuStatus.PERMISSION_DENIED -> {
                binding.tvShizukuPerm.text = "未授权 — 点击右侧按钮弹窗授权"
                binding.tvShizukuPerm.setTextColor(warnColor)
                binding.btnGrantShizuku.isEnabled = true
            }
            ShizukuStatus.NOT_RUNNING -> {
                binding.tvShizukuPerm.text = "Shizuku 服务未运行 — 请先在 Shizuku App 中启动"
                binding.tvShizukuPerm.setTextColor(errColor)
                binding.btnGrantShizuku.isEnabled = true
            }
        }

        binding.tvOverlayPerm.text = if (snap.overlayGranted) "已授予" else "未授予 (四边遮罩必需)"
        binding.tvOverlayPerm.setTextColor(if (snap.overlayGranted) okColor else warnColor)
        binding.btnGrantOverlay.isEnabled = !snap.overlayGranted

        binding.tvNotificationPerm.text = if (snap.notificationGranted) "已授予" else "未授予 (前台服务通知需要)"
        binding.tvNotificationPerm.setTextColor(if (snap.notificationGranted) okColor else warnColor)
        binding.btnGrantNotification.isEnabled = !snap.notificationGranted

        binding.tvBatteryPerm.text = if (snap.batteryOptimizationIgnored) "已加入白名单" else "未加入 (建议开启防杀)"
        binding.tvBatteryPerm.setTextColor(if (snap.batteryOptimizationIgnored) okColor else warnColor)
        binding.btnGrantBattery.isEnabled = !snap.batteryOptimizationIgnored
    }

    private fun renderConnectionState(state: ServiceConnectionState) {
        val okColor = ContextCompat.getColor(this, R.color.status_ok)
        val warnColor = ContextCompat.getColor(this, R.color.status_warn)
        val errColor = ContextCompat.getColor(this, R.color.status_err)

        when (state) {
            ServiceConnectionState.CONNECTED -> {
                binding.tvServiceState.text = "已连接 (Shizuku UserService 运行中)"
                binding.tvServiceState.setTextColor(okColor)
            }
            ServiceConnectionState.BINDING -> {
                binding.tvServiceState.text = "正在绑定 UserService..."
                binding.tvServiceState.setTextColor(warnColor)
            }
            ServiceConnectionState.DISCONNECTED -> {
                binding.tvServiceState.text = "已授权，未绑定 (点击绑定)"
                binding.tvServiceState.setTextColor(warnColor)
            }
            ServiceConnectionState.PERMISSION_REQUIRED -> {
                binding.tvServiceState.text = "等待 Shizuku 授权"
                binding.tvServiceState.setTextColor(warnColor)
            }
            ServiceConnectionState.SHIZUKU_NOT_RUNNING -> {
                binding.tvServiceState.text = "Shizuku 未启动"
                binding.tvServiceState.setTextColor(errColor)
            }
        }
    }

    private fun renderWindowInfo(info: FreeformWindowInfo) {
        val okColor = ContextCompat.getColor(this, R.color.status_ok)
        val warnColor = ContextCompat.getColor(this, R.color.status_warn)
        val maskSummary = FreeformGuardService.maskStatus.value

        if (info.hasFreeform) {
            binding.tvFreeformBadge.text = "活跃小窗"
            binding.tvFreeformBadge.setTextColor(okColor)
            binding.btnCloseFreeform.isEnabled = true

            val b = info.bounds
            val rb = info.rootBounds
            val ab = info.appBounds
            binding.tvDiagnosticDetails.text = buildString {
                appendLine("遮罩状态: $maskSummary")
                appendLine("taskId: ${info.taskId}  (mode=${info.windowingMode}, display=${info.displayId}, focused=${info.focused})")
                appendLine("packageName: ${info.packageName}")
                appendLine("activity: ${info.activityName.ifBlank { "-" }}")
                appendLine("bounds (winCfg): [${b.left}, ${b.top}, ${b.right}, ${b.bottom}]  (${b.width()}x${b.height()} px)")
                appendLine("rootBounds: [${rb.left}, ${rb.top}, ${rb.right}, ${rb.bottom}]  (${rb.width()}x${rb.height()} px)")
                appendLine("appBounds: [${ab.left}, ${ab.top}, ${ab.right}, ${ab.bottom}]")
                appendLine("IME: visible=${info.imeVisible}, height=${info.imeHeight}px, bounds=${info.imeBounds.toShortString()} (${info.imeSource})")
                append("probeApi: ${info.sourceApi}")
            }
        } else {
            binding.tvFreeformBadge.text = "未检测到小窗"
            binding.tvFreeformBadge.setTextColor(warnColor)
            binding.btnCloseFreeform.isEnabled = false
            binding.tvDiagnosticDetails.text = buildString {
                appendLine("遮罩状态: $maskSummary")
                appendLine("taskId: -")
                appendLine("packageName: - (开启服务总开关后，切出到任意界面打开三星弹出视图测试)")
                appendLine("bounds (winCfg): -")
                appendLine("rootBounds: -")
                appendLine("IME: -")
                append("probeApi: ${info.sourceApi}")
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
