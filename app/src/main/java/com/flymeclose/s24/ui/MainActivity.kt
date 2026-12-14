package com.flymeclose.s24.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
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
import com.flymeclose.s24.data.DismissAction
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.databinding.ActivityMainBinding
import com.flymeclose.s24.overlay.MaskPauseReason
import com.flymeclose.s24.service.FreeformGuardService
import com.flymeclose.s24.shizuku.ServiceConnectionState
import com.flymeclose.s24.shizuku.ShizukuFreeformClient
import com.flymeclose.s24.util.PermissionHelper
import com.flymeclose.s24.util.ShizukuStatus
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var updatingServiceSwitch = false
    private var updatingDoubleTapSwitch = false
    private var updatingHapticSwitch = false
    private var updatingMultiFreeformSwitch = false
    private var updatingAutoStartSwitch = false
    private var updatingDebugSwitch = false
    private var updatingSliders = false

    private var permissionsExpanded = true
    private var userToggledPermissions = false
    private var devDiagnosticsExpanded = false
    private var lastNotificationPromptMs = 0L

    private val appLabelCache = HashMap<String, String>()

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        ShizukuFreeformClient.appendClientLog("POST_NOTIFICATIONS permission result: $granted")
        if (!granted) {
            val elapsedMs = SystemClock.elapsedRealtime() - lastNotificationPromptMs
            val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            if (!showRationale && elapsedMs < 350L) {
                openNotificationSettings()
            }
        }
        refreshPermissionUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        OverlaySettingsRepository.init(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()
        ShizukuFreeformClient.init(this)
        setupListeners()
        observeClientFlows()
        renderDevDiagnosticsVisibility()
    }

    override fun onStart() {
        super.onStart()
        ShizukuFreeformClient.setUiForegroundActive(true)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionUi()
        FreeformGuardService.syncScreenStateIfRunning()
        ShizukuFreeformClient.evaluateConnectionState()
        ShizukuFreeformClient.tryAutoStartGuardIfEligible("main_resume")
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
        binding.layoutPermissionsHeader.setOnClickListener {
            permissionsExpanded = !permissionsExpanded
            userToggledPermissions = true
            renderPermissionsExpandedState()
        }

        binding.layoutDevDiagnosticsHeader.setOnClickListener {
            devDiagnosticsExpanded = !devDiagnosticsExpanded
            renderDevDiagnosticsVisibility()
        }

        binding.btnOpenFaq.setOnClickListener {
            FaqDialog.show(this)
        }

        binding.btnRestrictedFaq.setOnClickListener {
            FaqDialog.show(this)
        }

        binding.btnSelectDismissAction.setOnClickListener {
            showDismissActionDialog()
        }

        binding.btnBindService.setOnClickListener {
            when (ShizukuFreeformClient.connectionState.value) {
                ServiceConnectionState.SHIZUKU_NOT_RUNNING -> {
                    Toast.makeText(this, R.string.toast_start_shizuku_first, Toast.LENGTH_SHORT).show()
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
                        Toast.makeText(
                            this@MainActivity,
                            R.string.toast_userservice_disconnected,
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val msg = if (info.hasFreeform) {
                            getString(R.string.toast_refreshed_task, info.taskId)
                        } else {
                            getString(R.string.toast_refreshed_none)
                        }
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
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
                        Toast.makeText(this, R.string.toast_grant_shizuku_first, Toast.LENGTH_SHORT).show()
                    }
                    !overlayGranted -> {
                        revertServiceSwitch(false)
                        Toast.makeText(this, R.string.toast_grant_overlay_first, Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        OverlaySettingsRepository.setGuardDesiredEnabled(true)
                        FreeformGuardService.start(this)
                    }
                }
            } else {
                OverlaySettingsRepository.setGuardDesiredEnabled(false)
                FreeformGuardService.stop(this)
            }
        }

        binding.switchDoubleTapClose.setOnCheckedChangeListener { _, isChecked ->
            if (updatingDoubleTapSwitch) return@setOnCheckedChangeListener
            OverlaySettingsRepository.setDoubleTapToClose(isChecked)
        }

        binding.switchHapticFeedback.setOnCheckedChangeListener { _, isChecked ->
            if (updatingHapticSwitch) return@setOnCheckedChangeListener
            OverlaySettingsRepository.setHapticFeedbackEnabled(isChecked)
        }

        binding.switchPauseMultiFreeform.setOnCheckedChangeListener { _, isChecked ->
            if (updatingMultiFreeformSwitch) return@setOnCheckedChangeListener
            OverlaySettingsRepository.setPauseOnMultiFreeform(isChecked)
        }

        binding.switchAutoStartShizuku.setOnCheckedChangeListener { _, isChecked ->
            if (updatingAutoStartSwitch) return@setOnCheckedChangeListener
            OverlaySettingsRepository.setAutoStartOnShizukuReady(isChecked)
        }

        binding.btnManageWhitelist.setOnClickListener {
            AppWhitelistDialog.show(this)
        }

        binding.btnToggleRecentWhitelist.setOnClickListener {
            val recentPkg = OverlaySettingsRepository.settings.value.recentFreeformPackage
            if (recentPkg.isBlank()) return@setOnClickListener
            val nowExcluded = OverlaySettingsRepository.toggleExcludedPackage(recentPkg)
            val label = resolveAppLabel(recentPkg)
            val msg = if (nowExcluded) {
                getString(R.string.toast_whitelist_added, label)
            } else {
                getString(R.string.toast_whitelist_removed, label)
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        binding.switchDebugRed.setOnCheckedChangeListener { _, isChecked ->
            if (updatingDebugSwitch) return@setOnCheckedChangeListener
            OverlaySettingsRepository.setDebugRedOverlay(isChecked)
        }

        binding.sliderFreeformMargin.addOnChangeListener { _, value, fromUser ->
            if (updatingSliders || !fromUser) return@addOnChangeListener
            val dp = value.toInt()
            binding.tvFreeformMarginValue.text = getString(R.string.value_dp_fmt, dp)
            OverlaySettingsRepository.setFreeformMarginDp(dp)
        }

        binding.sliderEdgeMargin.addOnChangeListener { _, value, fromUser ->
            if (updatingSliders || !fromUser) return@addOnChangeListener
            val dp = value.toInt()
            binding.tvEdgeMarginValue.text = getString(R.string.value_dp_fmt, dp)
            OverlaySettingsRepository.setEdgeGestureMarginDp(dp)
        }

        binding.btnGrantShizuku.setOnClickListener {
            when (PermissionHelper.getShizukuStatus()) {
                ShizukuStatus.NOT_RUNNING -> {
                    val launchIntent = PermissionHelper.createLaunchShizukuIntent(this)
                    if (launchIntent != null) {
                        runCatching { startActivity(launchIntent) }.onFailure {
                            Toast.makeText(
                                this,
                                getString(R.string.toast_open_shizuku_failed, it.message ?: ""),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        Toast.makeText(this, R.string.toast_shizuku_not_installed, Toast.LENGTH_SHORT).show()
                    }
                }
                ShizukuStatus.PERMISSION_DENIED -> ShizukuFreeformClient.requestPermission()
                ShizukuStatus.GRANTED -> refreshPermissionUi()
            }
        }

        binding.btnGrantOverlay.setOnClickListener {
            runCatching {
                startActivity(PermissionHelper.createOverlaySettingsIntent(this))
            }.onFailure {
                startActivity(PermissionHelper.createAppDetailsIntent(this))
            }
        }

        binding.btnGrantNotification.setOnClickListener {
            val settings = OverlaySettingsRepository.settings.value
            val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            if (PermissionHelper.shouldRouteToNotificationSettings(settings.notificationPermissionRequested, showRationale)) {
                openNotificationSettings()
            } else {
                OverlaySettingsRepository.setNotificationPermissionRequested(true)
                lastNotificationPromptMs = SystemClock.elapsedRealtime()
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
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
                Toast.makeText(this, R.string.toast_no_active_freeform, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val action = OverlaySettingsRepository.settings.value.dismissAction
            lifecycleScope.launch(Dispatchers.IO) {
                val (ok, elapsedMs) = ShizukuFreeformClient.dismissCurrentFreeform(action)
                withContext(Dispatchers.Main) {
                    val msg = if (ok) {
                        getString(R.string.toast_dismiss_ok, current.taskId, elapsedMs)
                    } else {
                        getString(R.string.toast_dismiss_failed, current.taskId)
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
                    Toast.makeText(this@MainActivity, R.string.toast_dump_copied, Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnCopyLogs.setOnClickListener {
            val text = ShizukuFreeformClient.logs.value.joinToString("\n")
            copyToClipboard("FreeformLogs", text)
            Toast.makeText(this, R.string.toast_logs_copied, Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLogs.setOnClickListener {
            ShizukuFreeformClient.clearLogs()
        }
    }

    private fun showDismissActionDialog() {
        val actions = DismissAction.entries.toTypedArray()
        val labels = arrayOf(
            "${getString(R.string.dismiss_action_remove_title)}\n${getString(R.string.dismiss_action_remove_desc)}",
            "${getString(R.string.dismiss_action_back_title)}\n${getString(R.string.dismiss_action_back_desc)}",
            "${getString(R.string.dismiss_action_minimize_title)}\n${getString(R.string.dismiss_action_minimize_desc)}"
        )
        val current = OverlaySettingsRepository.settings.value.dismissAction
        val checkedIndex = actions.indexOf(current).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dismiss_action_dialog_title)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                OverlaySettingsRepository.setDismissAction(actions[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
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
                        binding.tvMaskStateSummary.text = status.ifBlank {
                            getString(R.string.mask_status_service_stopped)
                        }
                        renderWindowInfo(ShizukuFreeformClient.windowInfo.value)
                    }
                }
                launch {
                    FreeformGuardService.pauseReason.collect {
                        renderWindowInfo(ShizukuFreeformClient.windowInfo.value)
                    }
                }
                launch {
                    OverlaySettingsRepository.settings.collect { settings ->
                        renderSettings(settings)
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
                            getString(R.string.logs_empty)
                        } else {
                            tail.joinToString("\n")
                        }
                    }
                }
            }
        }
    }

    private fun renderSettings(settings: OverlaySettings) {
        binding.tvDismissActionSummary.text = when (settings.dismissAction) {
            DismissAction.REMOVE_TASK -> getString(R.string.dismiss_action_remove_title)
            DismissAction.MOVE_TO_BACK -> getString(R.string.dismiss_action_back_title)
            DismissAction.MINIMIZE_BUBBLE -> getString(R.string.dismiss_action_minimize_title)
        }

        updatingDoubleTapSwitch = true
        binding.switchDoubleTapClose.isChecked = settings.doubleTapToClose
        updatingDoubleTapSwitch = false

        updatingHapticSwitch = true
        binding.switchHapticFeedback.isChecked = settings.hapticFeedbackEnabled
        updatingHapticSwitch = false

        updatingMultiFreeformSwitch = true
        binding.switchPauseMultiFreeform.isChecked = settings.pauseOnMultiFreeform
        updatingMultiFreeformSwitch = false

        updatingAutoStartSwitch = true
        binding.switchAutoStartShizuku.isChecked = settings.autoStartOnShizukuReady
        updatingAutoStartSwitch = false

        updatingDebugSwitch = true
        binding.switchDebugRed.isChecked = settings.debugRedOverlay
        updatingDebugSwitch = false

        updatingSliders = true
        binding.sliderFreeformMargin.value = settings.freeformMarginDp.toFloat()
        binding.tvFreeformMarginValue.text = getString(R.string.value_dp_fmt, settings.freeformMarginDp)
        binding.sliderEdgeMargin.value = settings.edgeGestureMarginDp.toFloat()
        binding.tvEdgeMarginValue.text = getString(R.string.value_dp_fmt, settings.edgeGestureMarginDp)
        updatingSliders = false

        val excluded = settings.excludedPackages
        binding.tvWhitelistSummary.text = if (excluded.isEmpty()) {
            getString(R.string.whitelist_summary_empty)
        } else {
            val preview = excluded.take(2).joinToString(getString(R.string.list_separator)) { resolveAppLabel(it) }
            if (excluded.size > 2) {
                getString(R.string.whitelist_summary_some_many, preview, excluded.size)
            } else {
                getString(R.string.whitelist_summary_some_few, preview, excluded.size)
            }
        }

        val recentPkg = settings.recentFreeformPackage
        if (recentPkg.isBlank()) {
            binding.tvRecentFreeformInfo.text = getString(R.string.recent_freeform_empty)
            binding.btnToggleRecentWhitelist.isEnabled = false
            binding.btnToggleRecentWhitelist.setText(R.string.btn_quick_exclude)
        } else {
            val label = resolveAppLabel(recentPkg)
            val alreadyExcluded = recentPkg in excluded
            binding.tvRecentFreeformInfo.text = getString(R.string.recent_freeform_fmt, label, recentPkg)
            binding.btnToggleRecentWhitelist.isEnabled = true
            binding.btnToggleRecentWhitelist.setText(
                if (alreadyExcluded) R.string.btn_quick_remove_exclude else R.string.btn_quick_exclude
            )
        }

        refreshNotificationButtonLabel(settings)
    }

    private fun resolveAppLabel(packageName: String): String {
        appLabelCache[packageName]?.let { return it }
        val resolved = runCatching {
            val appInfo = packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(0L)
            )
            packageManager.getApplicationLabel(appInfo).toString().trim()
        }.getOrNull().takeUnless { it.isNullOrEmpty() } ?: packageName
        appLabelCache[packageName] = resolved
        return resolved
    }

    private fun revertServiceSwitch(checked: Boolean) {
        updatingServiceSwitch = true
        binding.switchGuardService.isChecked = checked
        updatingServiceSwitch = false
    }

    private fun openNotificationSettings() {
        runCatching {
            startActivity(PermissionHelper.createNotificationSettingsIntent(this))
        }.onFailure {
            startActivity(PermissionHelper.createAppDetailsIntent(this))
        }
    }

    private fun refreshPermissionUi() {
        val snap = PermissionHelper.snapshot(this)
        val settings = OverlaySettingsRepository.settings.value
        val okColor = ContextCompat.getColor(this, R.color.status_ok)
        val warnColor = ContextCompat.getColor(this, R.color.status_warn)
        val errColor = ContextCompat.getColor(this, R.color.status_err)

        when (snap.shizukuStatus) {
            ShizukuStatus.GRANTED -> {
                binding.tvShizukuPerm.setText(R.string.perm_shizuku_granted)
                binding.tvShizukuPerm.setTextColor(okColor)
                binding.btnGrantShizuku.setText(R.string.perm_btn_granted)
                binding.btnGrantShizuku.isEnabled = false
            }
            ShizukuStatus.PERMISSION_DENIED -> {
                binding.tvShizukuPerm.setText(R.string.perm_shizuku_denied)
                binding.tvShizukuPerm.setTextColor(warnColor)
                binding.btnGrantShizuku.setText(R.string.perm_btn_grant)
                binding.btnGrantShizuku.isEnabled = true
            }
            ShizukuStatus.NOT_RUNNING -> {
                binding.tvShizukuPerm.setText(R.string.perm_shizuku_not_running)
                binding.tvShizukuPerm.setTextColor(errColor)
                binding.btnGrantShizuku.setText(R.string.perm_btn_open_shizuku)
                binding.btnGrantShizuku.isEnabled = true
            }
        }

        binding.tvOverlayPerm.setText(
            if (snap.overlayGranted) R.string.perm_overlay_granted else R.string.perm_overlay_missing
        )
        binding.tvOverlayPerm.setTextColor(if (snap.overlayGranted) okColor else warnColor)
        binding.btnGrantOverlay.isEnabled = !snap.overlayGranted

        binding.tvNotificationPerm.setText(
            if (snap.notificationGranted) R.string.perm_notification_granted else R.string.perm_notification_missing
        )
        binding.tvNotificationPerm.setTextColor(if (snap.notificationGranted) okColor else warnColor)
        binding.btnGrantNotification.isEnabled = !snap.notificationGranted
        refreshNotificationButtonLabel(settings, snap.notificationGranted)

        binding.tvBatteryPerm.setText(
            if (snap.batteryOptimizationIgnored) R.string.perm_battery_granted else R.string.perm_battery_missing
        )
        binding.tvBatteryPerm.setTextColor(if (snap.batteryOptimizationIgnored) okColor else warnColor)
        binding.btnGrantBattery.isEnabled = !snap.batteryOptimizationIgnored

        if (snap.allGranted) {
            binding.tvPermissionSummary.setText(R.string.perm_summary_all_ready)
            binding.tvPermissionSummary.setTextColor(okColor)
            if (!userToggledPermissions) {
                permissionsExpanded = false
            }
        } else {
            binding.tvPermissionSummary.text = getString(R.string.perm_summary_missing, snap.missingCount)
            binding.tvPermissionSummary.setTextColor(warnColor)
            permissionsExpanded = true
            userToggledPermissions = false
        }
        renderPermissionsExpandedState()
    }

    private fun refreshNotificationButtonLabel(
        settings: OverlaySettings,
        notificationGranted: Boolean = PermissionHelper.snapshot(this).notificationGranted
    ) {
        if (notificationGranted) {
            binding.btnGrantNotification.setText(R.string.perm_btn_granted)
            return
        }
        val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        val routeToSettings = PermissionHelper.shouldRouteToNotificationSettings(
            alreadyRequested = settings.notificationPermissionRequested,
            shouldShowRationale = showRationale
        )
        binding.btnGrantNotification.setText(
            if (routeToSettings) R.string.perm_btn_go_settings else R.string.perm_btn_grant
        )
    }

    private fun renderPermissionsExpandedState() {
        binding.layoutPermissionsBody.visibility = if (permissionsExpanded) View.VISIBLE else View.GONE
        binding.tvPermissionsToggle.setText(
            if (permissionsExpanded) R.string.perm_toggle_collapse else R.string.perm_toggle_expand
        )
    }

    private fun renderDevDiagnosticsVisibility() {
        binding.layoutDevDiagnosticsBody.visibility = if (devDiagnosticsExpanded) View.VISIBLE else View.GONE
        binding.tvDevDiagnosticsToggle.setText(
            if (devDiagnosticsExpanded) R.string.perm_toggle_collapse else R.string.perm_toggle_expand
        )
    }

    private fun renderConnectionState(state: ServiceConnectionState) {
        val okColor = ContextCompat.getColor(this, R.color.status_ok)
        val warnColor = ContextCompat.getColor(this, R.color.status_warn)
        val errColor = ContextCompat.getColor(this, R.color.status_err)

        when (state) {
            ServiceConnectionState.CONNECTED -> {
                binding.tvServiceState.setText(R.string.probe_state_connected)
                binding.tvServiceState.setTextColor(okColor)
            }
            ServiceConnectionState.BINDING -> {
                binding.tvServiceState.setText(R.string.probe_state_binding)
                binding.tvServiceState.setTextColor(warnColor)
            }
            ServiceConnectionState.DISCONNECTED -> {
                binding.tvServiceState.setText(R.string.probe_state_authorized_unbound)
                binding.tvServiceState.setTextColor(warnColor)
            }
            ServiceConnectionState.PERMISSION_REQUIRED -> {
                binding.tvServiceState.setText(R.string.probe_state_perm_required)
                binding.tvServiceState.setTextColor(warnColor)
            }
            ServiceConnectionState.SHIZUKU_NOT_RUNNING -> {
                binding.tvServiceState.setText(R.string.probe_state_shizuku_not_running)
                binding.tvServiceState.setTextColor(errColor)
            }
        }
    }

    private fun renderWindowInfo(info: FreeformWindowInfo) {
        val okColor = ContextCompat.getColor(this, R.color.status_ok)
        val warnColor = ContextCompat.getColor(this, R.color.status_warn)
        val maskSummary = FreeformGuardService.maskStatus.value.ifBlank {
            getString(R.string.mask_status_service_stopped)
        }
        val pauseReason = FreeformGuardService.pauseReason.value

        val isRestricted = info.hasFreeform &&
            (pauseReason == MaskPauseReason.SYSTEM_OVERLAY_HIDDEN || info.overlayForceHidden)
        if (isRestricted) {
            binding.layoutRestrictedNotice.visibility = View.VISIBLE
            binding.tvRestrictedNoticeDesc.text = if (info.overlayHiddenByPackage.isNotBlank()) {
                val label = resolveAppLabel(info.overlayHiddenByPackage)
                getString(R.string.restricted_notice_desc_pkg, "$label (${info.overlayHiddenByPackage})")
            } else {
                getString(R.string.restricted_notice_desc)
            }
        } else {
            binding.layoutRestrictedNotice.visibility = View.GONE
        }

        if (info.hasFreeform) {
            when (pauseReason) {
                MaskPauseReason.WHITELISTED -> {
                    binding.tvFreeformBadge.setText(R.string.badge_whitelisted)
                    binding.tvFreeformBadge.setTextColor(warnColor)
                }
                MaskPauseReason.MULTI_FREEFORM -> {
                    binding.tvFreeformBadge.text = getString(R.string.badge_multi_freeform, info.inScreenFreeformCount)
                    binding.tvFreeformBadge.setTextColor(warnColor)
                }
                MaskPauseReason.EDGE_DOCKED -> {
                    binding.tvFreeformBadge.setText(R.string.badge_edge_docked)
                    binding.tvFreeformBadge.setTextColor(warnColor)
                }
                MaskPauseReason.SYSTEM_OVERLAY_HIDDEN -> {
                    binding.tvFreeformBadge.setText(R.string.badge_system_restricted)
                    binding.tvFreeformBadge.setTextColor(warnColor)
                }
                else -> {
                    binding.tvFreeformBadge.setText(R.string.badge_active_freeform)
                    binding.tvFreeformBadge.setTextColor(okColor)
                }
            }
            binding.btnCloseFreeform.isEnabled = true

            val b = info.bounds
            val rb = info.rootBounds
            val ab = info.appBounds
            val inScreenPkgs = if (info.inScreenFreeformPackages.isEmpty()) {
                "-"
            } else {
                info.inScreenFreeformPackages.joinToString(", ")
            }
            val restrictedStr = when {
                !info.overlayForceHidden -> "false"
                info.overlayHiddenByPackage.isNotBlank() ->
                    getString(R.string.diag_restricted_true_pkg, info.overlayHiddenByPackage)
                else -> "true"
            }
            binding.tvDiagnosticDetails.text = getString(
                R.string.diag_details_active_fmt,
                maskSummary,
                info.inScreenFreeformCount,
                inScreenPkgs,
                restrictedStr,
                info.taskId,
                info.windowingMode,
                info.displayId,
                info.focused,
                info.packageName,
                info.activityName.ifBlank { "-" },
                b.left,
                b.top,
                b.right,
                b.bottom,
                b.width(),
                b.height(),
                rb.left,
                rb.top,
                rb.right,
                rb.bottom,
                rb.width(),
                rb.height(),
                ab.left,
                ab.top,
                ab.right,
                ab.bottom,
                info.imeVisible,
                info.imeHeight,
                info.imeBounds.toShortString(),
                info.imeSource,
                info.sourceApi
            )
        } else {
            binding.tvFreeformBadge.setText(R.string.badge_no_freeform)
            binding.tvFreeformBadge.setTextColor(warnColor)
            binding.btnCloseFreeform.isEnabled = false
            binding.tvDiagnosticDetails.text = getString(
                R.string.diag_details_idle_fmt,
                maskSummary,
                info.sourceApi
            )
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
