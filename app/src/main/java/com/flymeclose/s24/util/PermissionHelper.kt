package com.flymeclose.s24.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

enum class ShizukuStatus {
    NOT_RUNNING,
    PERMISSION_DENIED,
    GRANTED
}

data class PermissionSnapshot(
    val shizukuStatus: ShizukuStatus,
    val overlayGranted: Boolean,
    val notificationGranted: Boolean,
    val batteryOptimizationIgnored: Boolean
) {
    val allGranted: Boolean
        get() = shizukuStatus == ShizukuStatus.GRANTED &&
            overlayGranted &&
            notificationGranted &&
            batteryOptimizationIgnored

    val missingCount: Int
        get() = (if (shizukuStatus == ShizukuStatus.GRANTED) 0 else 1) +
            (if (overlayGranted) 0 else 1) +
            (if (notificationGranted) 0 else 1) +
            (if (batteryOptimizationIgnored) 0 else 1)
}

object PermissionHelper {
    const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"

    fun snapshot(context: Context): PermissionSnapshot {
        return PermissionSnapshot(
            shizukuStatus = getShizukuStatus(),
            overlayGranted = Settings.canDrawOverlays(context),
            notificationGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED,
            batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context)
        )
    }

    fun getShizukuStatus(): ShizukuStatus {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) return ShizukuStatus.NOT_RUNNING
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) ShizukuStatus.GRANTED else ShizukuStatus.PERMISSION_DENIED
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun createLaunchShizukuIntent(context: Context): Intent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE_NAME)
            ?: return null
        return launchIntent.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createOverlaySettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun createNotificationSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }

    @SuppressLint("BatteryLife")
    fun createBatteryWhitelistIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun createAppDetailsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun createUnknownAppSourcesIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun shouldRouteToNotificationSettings(
        alreadyRequested: Boolean,
        shouldShowRationale: Boolean
    ): Boolean {
        return alreadyRequested && !shouldShowRationale
    }
}
