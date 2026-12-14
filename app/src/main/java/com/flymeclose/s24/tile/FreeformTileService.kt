package com.flymeclose.s24.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.flymeclose.s24.R
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.service.FreeformGuardService
import com.flymeclose.s24.ui.MainActivity
import com.flymeclose.s24.util.PermissionHelper
import com.flymeclose.s24.util.ShizukuStatus

class FreeformTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi(FreeformGuardService.isRunning.value)
    }

    override fun onClick() {
        super.onClick()
        OverlaySettingsRepository.init(this)
        if (FreeformGuardService.isRunning.value) {
            OverlaySettingsRepository.setGuardDesiredEnabled(false)
            FreeformGuardService.stop(this)
            syncTileUi(false)
            return
        }

        val shizukuReady = PermissionHelper.getShizukuStatus() == ShizukuStatus.GRANTED
        val overlayReady = Settings.canDrawOverlays(this)
        if (shizukuReady && overlayReady) {
            OverlaySettingsRepository.setGuardDesiredEnabled(true)
            FreeformGuardService.start(this)
            syncTileUi(true)
        } else {
            openMainActivityAndCollapse()
        }
    }

    private fun syncTileUi(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(
            if (active) R.string.tile_subtitle_running else R.string.tile_subtitle_stopped
        )
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openMainActivityAndCollapse() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                100,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        fun requestTileSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, FreeformTileService::class.java)
                )
            }
        }
    }
}
