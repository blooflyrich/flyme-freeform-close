package com.flymeclose.s24.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OverlaySettings(
    val freeformMarginDp: Int = DEFAULT_FREEFORM_MARGIN_DP,
    val edgeGestureMarginDp: Int = DEFAULT_EDGE_GESTURE_MARGIN_DP,
    val debugRedOverlay: Boolean = false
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
            _settings.value = OverlaySettings(
                freeformMarginDp = sp.getInt(
                    KEY_FREEFORM_MARGIN_DP,
                    OverlaySettings.DEFAULT_FREEFORM_MARGIN_DP
                ).coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP),
                edgeGestureMarginDp = sp.getInt(
                    KEY_EDGE_MARGIN_DP,
                    OverlaySettings.DEFAULT_EDGE_GESTURE_MARGIN_DP
                ).coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP),
                debugRedOverlay = sp.getBoolean(KEY_DEBUG_RED, false)
            )
        }
    }

    fun setFreeformMarginDp(dp: Int) {
        val clamped = dp.coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP)
        val current = _settings.value
        if (current.freeformMarginDp == clamped) return
        _settings.value = current.copy(freeformMarginDp = clamped)
        prefs?.edit()?.putInt(KEY_FREEFORM_MARGIN_DP, clamped)?.apply()
    }

    fun setEdgeGestureMarginDp(dp: Int) {
        val clamped = dp.coerceIn(OverlaySettings.MIN_DP, OverlaySettings.MAX_DP)
        val current = _settings.value
        if (current.edgeGestureMarginDp == clamped) return
        _settings.value = current.copy(edgeGestureMarginDp = clamped)
        prefs?.edit()?.putInt(KEY_EDGE_MARGIN_DP, clamped)?.apply()
    }

    fun setDebugRedOverlay(enabled: Boolean) {
        val current = _settings.value
        if (current.debugRedOverlay == enabled) return
        _settings.value = current.copy(debugRedOverlay = enabled)
        prefs?.edit()?.putBoolean(KEY_DEBUG_RED, enabled)?.apply()
    }
}
