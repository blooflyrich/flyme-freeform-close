package com.flymeclose.s24.data

import android.content.Context
import android.content.SharedPreferences
import com.flymeclose.s24.update.UpdateChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DismissAction(val code: Int, val prefValue: String) {
    REMOVE_TASK(0, "remove_task"),
    MOVE_TO_BACK(1, "move_to_back"),
    MINIMIZE_BUBBLE(2, "minimize_bubble");

    companion object {
        fun fromCode(code: Int): DismissAction =
            entries.firstOrNull { it.code == code } ?: REMOVE_TASK

        fun fromPrefValue(value: String?): DismissAction =
            entries.firstOrNull { it.prefValue == value } ?: REMOVE_TASK
    }
}

enum class HandleBarAction(val code: Int, val prefValue: String) {
    NONE(-1, "none"),
    REMOVE_TASK(0, "remove_task"),
    MOVE_TO_BACK(1, "move_to_back"),
    MINIMIZE_BUBBLE(2, "minimize_bubble"),
    EXPAND_FULLSCREEN(3, "expand_fullscreen");

    companion object {
        fun fromCode(code: Int, default: HandleBarAction = NONE): HandleBarAction =
            entries.firstOrNull { it.code == code } ?: default

        fun fromPrefValue(value: String?, default: HandleBarAction = NONE): HandleBarAction =
            entries.firstOrNull { it.prefValue == value } ?: default
    }
}

data class OverlaySettings(
    val freeformMarginDp: Int = DEFAULT_FREEFORM_MARGIN_DP,
    val edgeGestureMarginDp: Int = DEFAULT_EDGE_GESTURE_MARGIN_DP,
    val debugRedOverlay: Boolean = false,
    val excludedPackages: Set<String> = emptySet(),
    val pauseOnMultiFreeform: Boolean = true,
    val guardDesiredEnabled: Boolean = false,
    val autoStartOnShizukuReady: Boolean = true,
    val recentFreeformPackage: String = "",
    val notificationPermissionRequested: Boolean = false,
    val dismissAction: DismissAction = DismissAction.REMOVE_TASK,
    val hapticFeedbackEnabled: Boolean = false,
    val doubleTapToClose: Boolean = false,
    val bottomHandleEnabled: Boolean = false,
    val handleSwipeDownAction: HandleBarAction = HandleBarAction.EXPAND_FULLSCREEN,
    val handleSwipeUpAction: HandleBarAction = HandleBarAction.MINIMIZE_BUBBLE,
    val autoCheckUpdates: Boolean = true,
    val updateChannel: UpdateChannel = UpdateChannel.GITHUB_DIRECT,
    val customUpdateMirror: String = "",
    val lastUpdateCheckMs: Long = 0L
) {
    companion object {
        const val DEFAULT_FREEFORM_MARGIN_DP = 20
        const val DEFAULT_EDGE_GESTURE_MARGIN_DP = 24
        const val MIN_DP = 0
        const val MAX_DP = 40
    }
}

object OverlaySettingsRepository {
    private const val PREFS_NAME = "flyme_close_prefs"
    private const val KEY_FREEFORM_MARGIN_DP = "freeform_margin_dp"
    private const val KEY_EDGE_MARGIN_DP = "edge_gesture_margin_dp"
    private const val KEY_DEBUG_RED = "debug_red_overlay"
    private const val KEY_EXCLUDED_PACKAGES = "excluded_packages"
    private const val KEY_PAUSE_MULTI_FREEFORM = "pause_on_multi_freeform"
    private const val KEY_GUARD_DESIRED_ENABLED = "guard_desired_enabled"
    private const val KEY_AUTO_START_SHIZUKU = "auto_start_on_shizuku_ready"
    private const val KEY_RECENT_FREEFORM_PACKAGE = "recent_freeform_package"
    private const val KEY_NOTIFICATION_PERM_REQUESTED = "notification_perm_requested"
    private const val KEY_DISMISS_ACTION = "dismiss_action"
    private const val KEY_HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled"
    private const val KEY_DOUBLE_TAP_TO_CLOSE = "double_tap_to_close"
    private const val KEY_BOTTOM_HANDLE_ENABLED = "bottom_handle_enabled"
    private const val KEY_HANDLE_SWIPE_DOWN_ACTION = "handle_swipe_down_action"
    private const val KEY_HANDLE_SWIPE_UP_ACTION = "handle_swipe_up_action"
    private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
    private const val KEY_UPDATE_CHANNEL = "update_channel"
    private const val KEY_CUSTOM_UPDATE_MIRROR = "custom_update_mirror"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _settings = MutableStateFlow(OverlaySettings())
    val settings: StateFlow<OverlaySettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val excluded = sp.getStringSet(KEY_EXCLUDED_PACKAGES, null)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.toSet()
                .orEmpty()
            _settings.value = OverlaySettings(
                freeformMarginDp = sp.getInt(
                    KEY_FREEFORM_MARGIN_DP,
                    OverlaySettings.DEFAULT_FREEFORM_MARGIN_DP
                ).coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP),
                edgeGestureMarginDp = sp.getInt(
                    KEY_EDGE_MARGIN_DP,
                    OverlaySettings.DEFAULT_EDGE_GESTURE_MARGIN_DP
                ).coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP),
                debugRedOverlay = sp.getBoolean(KEY_DEBUG_RED, false),
                excludedPackages = excluded,
                pauseOnMultiFreeform = sp.getBoolean(KEY_PAUSE_MULTI_FREEFORM, true),
                guardDesiredEnabled = sp.getBoolean(KEY_GUARD_DESIRED_ENABLED, false),
                autoStartOnShizukuReady = sp.getBoolean(KEY_AUTO_START_SHIZUKU, true),
                recentFreeformPackage = sp.getString(KEY_RECENT_FREEFORM_PACKAGE, "")?.trim().orEmpty(),
                notificationPermissionRequested = sp.getBoolean(KEY_NOTIFICATION_PERM_REQUESTED, false),
                dismissAction = DismissAction.fromPrefValue(sp.getString(KEY_DISMISS_ACTION, null)),
                hapticFeedbackEnabled = sp.getBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, false),
                doubleTapToClose = sp.getBoolean(KEY_DOUBLE_TAP_TO_CLOSE, false),
                bottomHandleEnabled = sp.getBoolean(KEY_BOTTOM_HANDLE_ENABLED, false),
                handleSwipeDownAction = HandleBarAction.fromPrefValue(
                    sp.getString(KEY_HANDLE_SWIPE_DOWN_ACTION, null),
                    default = HandleBarAction.EXPAND_FULLSCREEN
                ),
                handleSwipeUpAction = HandleBarAction.fromPrefValue(
                    sp.getString(KEY_HANDLE_SWIPE_UP_ACTION, null),
                    default = HandleBarAction.MINIMIZE_BUBBLE
                ),
                autoCheckUpdates = sp.getBoolean(KEY_AUTO_CHECK_UPDATES, true),
                updateChannel = UpdateChannel.fromPrefValue(sp.getString(KEY_UPDATE_CHANNEL, null)),
                customUpdateMirror = sp.getString(KEY_CUSTOM_UPDATE_MIRROR, "")?.trim().orEmpty(),
                lastUpdateCheckMs = sp.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
            )
        }
    }

    fun setFreeformMarginDp(dp: Int) {
        val clamped = dp.coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP)
        synchronized(this) {
            val current = _settings.value
            if (current.freeformMarginDp == clamped) return
            _settings.value = current.copy(freeformMarginDp = clamped)
            prefs?.edit()?.putInt(KEY_FREEFORM_MARGIN_DP, clamped)?.apply()
        }
    }

    fun setEdgeGestureMarginDp(dp: Int) {
        val clamped = dp.coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP)
        synchronized(this) {
            val current = _settings.value
            if (current.edgeGestureMarginDp == clamped) return
            _settings.value = current.copy(edgeGestureMarginDp = clamped)
            prefs?.edit()?.putInt(KEY_EDGE_MARGIN_DP, clamped)?.apply()
        }
    }

    fun setDebugRedOverlay(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.debugRedOverlay == enabled) return
            _settings.value = current.copy(debugRedOverlay = enabled)
            prefs?.edit()?.putBoolean(KEY_DEBUG_RED, enabled)?.apply()
        }
    }

    fun setExcludedPackages(packages: Set<String>) {
        val cleaned = packages.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        synchronized(this) {
            val current = _settings.value
            if (current.excludedPackages == cleaned) return
            _settings.value = current.copy(excludedPackages = cleaned)
            prefs?.edit()?.putStringSet(KEY_EXCLUDED_PACKAGES, HashSet(cleaned))?.apply()
        }
    }

    fun addExcludedPackage(pkg: String) {
        val trimmed = pkg.trim()
        if (trimmed.isBlank()) return
        synchronized(this) {
            val current = _settings.value
            if (trimmed in current.excludedPackages) return
            val updated = current.excludedPackages + trimmed
            _settings.value = current.copy(excludedPackages = updated)
            prefs?.edit()?.putStringSet(KEY_EXCLUDED_PACKAGES, HashSet(updated))?.apply()
        }
    }

    fun removeExcludedPackage(pkg: String) {
        val trimmed = pkg.trim()
        if (trimmed.isBlank()) return
        synchronized(this) {
            val current = _settings.value
            if (trimmed !in current.excludedPackages) return
            val updated = current.excludedPackages - trimmed
            _settings.value = current.copy(excludedPackages = updated)
            prefs?.edit()?.putStringSet(KEY_EXCLUDED_PACKAGES, HashSet(updated))?.apply()
        }
    }

    fun toggleExcludedPackage(pkg: String): Boolean {
        val trimmed = pkg.trim()
        if (trimmed.isBlank()) return false
        synchronized(this) {
            val current = _settings.value
            val nowExcluded = trimmed !in current.excludedPackages
            val updated = if (nowExcluded) {
                current.excludedPackages + trimmed
            } else {
                current.excludedPackages - trimmed
            }
            _settings.value = current.copy(excludedPackages = updated)
            prefs?.edit()?.putStringSet(KEY_EXCLUDED_PACKAGES, HashSet(updated))?.apply()
            return nowExcluded
        }
    }

    fun setPauseOnMultiFreeform(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.pauseOnMultiFreeform == enabled) return
            _settings.value = current.copy(pauseOnMultiFreeform = enabled)
            prefs?.edit()?.putBoolean(KEY_PAUSE_MULTI_FREEFORM, enabled)?.apply()
        }
    }

    fun setGuardDesiredEnabled(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.guardDesiredEnabled == enabled) return
            _settings.value = current.copy(guardDesiredEnabled = enabled)
            prefs?.edit()?.putBoolean(KEY_GUARD_DESIRED_ENABLED, enabled)?.apply()
        }
    }

    fun setAutoStartOnShizukuReady(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.autoStartOnShizukuReady == enabled) return
            _settings.value = current.copy(autoStartOnShizukuReady = enabled)
            prefs?.edit()?.putBoolean(KEY_AUTO_START_SHIZUKU, enabled)?.apply()
        }
    }

    fun recordRecentFreeformPackage(pkg: String) {
        val trimmed = pkg.trim()
        if (trimmed.isBlank()) return
        if (_settings.value.recentFreeformPackage == trimmed) return
        synchronized(this) {
            val current = _settings.value
            if (current.recentFreeformPackage == trimmed) return
            _settings.value = current.copy(recentFreeformPackage = trimmed)
            prefs?.edit()?.putString(KEY_RECENT_FREEFORM_PACKAGE, trimmed)?.apply()
        }
    }

    fun setNotificationPermissionRequested(requested: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.notificationPermissionRequested == requested) return
            _settings.value = current.copy(notificationPermissionRequested = requested)
            prefs?.edit()?.putBoolean(KEY_NOTIFICATION_PERM_REQUESTED, requested)?.apply()
        }
    }

    fun setDismissAction(action: DismissAction) {
        synchronized(this) {
            val current = _settings.value
            if (current.dismissAction == action) return
            _settings.value = current.copy(dismissAction = action)
            prefs?.edit()?.putString(KEY_DISMISS_ACTION, action.prefValue)?.apply()
        }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.hapticFeedbackEnabled == enabled) return
            _settings.value = current.copy(hapticFeedbackEnabled = enabled)
            prefs?.edit()?.putBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, enabled)?.apply()
        }
    }

    fun setDoubleTapToClose(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.doubleTapToClose == enabled) return
            _settings.value = current.copy(doubleTapToClose = enabled)
            prefs?.edit()?.putBoolean(KEY_DOUBLE_TAP_TO_CLOSE, enabled)?.apply()
        }
    }

    fun setBottomHandleEnabled(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.bottomHandleEnabled == enabled) return
            _settings.value = current.copy(bottomHandleEnabled = enabled)
            prefs?.edit()?.putBoolean(KEY_BOTTOM_HANDLE_ENABLED, enabled)?.apply()
        }
    }

    fun setHandleSwipeDownAction(action: HandleBarAction) {
        synchronized(this) {
            val current = _settings.value
            if (current.handleSwipeDownAction == action) return
            _settings.value = current.copy(handleSwipeDownAction = action)
            prefs?.edit()?.putString(KEY_HANDLE_SWIPE_DOWN_ACTION, action.prefValue)?.apply()
        }
    }

    fun setHandleSwipeUpAction(action: HandleBarAction) {
        synchronized(this) {
            val current = _settings.value
            if (current.handleSwipeUpAction == action) return
            _settings.value = current.copy(handleSwipeUpAction = action)
            prefs?.edit()?.putString(KEY_HANDLE_SWIPE_UP_ACTION, action.prefValue)?.apply()
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        synchronized(this) {
            val current = _settings.value
            if (current.autoCheckUpdates == enabled) return
            _settings.value = current.copy(autoCheckUpdates = enabled)
            prefs?.edit()?.putBoolean(KEY_AUTO_CHECK_UPDATES, enabled)?.apply()
        }
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        synchronized(this) {
            val current = _settings.value
            if (current.updateChannel == channel) return
            _settings.value = current.copy(updateChannel = channel)
            prefs?.edit()?.putString(KEY_UPDATE_CHANNEL, channel.prefValue)?.apply()
        }
    }

    fun setCustomUpdateMirror(mirror: String) {
        val clean = mirror.trim()
        synchronized(this) {
            val current = _settings.value
            if (current.customUpdateMirror == clean) return
            _settings.value = current.copy(customUpdateMirror = clean)
            prefs?.edit()?.putString(KEY_CUSTOM_UPDATE_MIRROR, clean)?.apply()
        }
    }

    fun setLastUpdateCheckMs(timestampMs: Long) {
        synchronized(this) {
            val current = _settings.value
            if (current.lastUpdateCheckMs == timestampMs) return
            _settings.value = current.copy(lastUpdateCheckMs = timestampMs)
            prefs?.edit()?.putLong(KEY_LAST_UPDATE_CHECK_MS, timestampMs)?.apply()
        }
    }
}
