package com.flymeclose.s24.ui

import android.content.DialogInterface
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.flymeclose.s24.BuildConfig
import com.flymeclose.s24.R
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.databinding.DialogUpdateBinding
import com.flymeclose.s24.update.AppUpdateManager
import com.flymeclose.s24.update.DownloadErrorReason
import com.flymeclose.s24.update.DownloadProgress
import com.flymeclose.s24.update.ReleaseInfo
import com.flymeclose.s24.update.UpdateChannel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object UpdateDialog {

    fun show(
        activity: androidx.appcompat.app.AppCompatActivity,
        release: ReleaseInfo,
        settings: OverlaySettings,
        onOpenBrowser: (String) -> Unit,
        onRequestInstall: (File) -> Unit
    ): AlertDialog {
        val context = activity
        val binding = DialogUpdateBinding.inflate(LayoutInflater.from(context))

        val channelLabel = context.getString(
            if (settings.updateChannel == UpdateChannel.CUSTOM_MIRROR) {
                R.string.channel_custom_mirror
            } else {
                R.string.channel_github_direct
            }
        )
        val sizeSuffix = if (release.apkSizeBytes > 0L) {
            context.getString(
                R.string.dialog_update_size_suffix,
                Formatter.formatShortFileSize(context, release.apkSizeBytes)
            )
        } else {
            ""
        }
        binding.tvUpdateMeta.text = context.getString(
            R.string.dialog_update_meta,
            BuildConfig.VERSION_NAME,
            release.tagName,
            channelLabel,
            sizeSuffix
        )
        binding.tvUpdateShaHint.text = context.getString(
            if (!release.expectedSha256.isNullOrBlank()) {
                R.string.dialog_update_sha_verified_hint
            } else {
                R.string.dialog_update_sha_missing_hint
            }
        )
        binding.tvUpdateChangelog.text = release.body.trim()
            .ifBlank { context.getString(R.string.dialog_update_changelog_empty) }

        var readyApkFile: File? = null
        var downloadJob: Job? = null

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.dialog_update_title, release.tagName))
            .setView(binding.root)
            .setPositiveButton(R.string.btn_update_download, null)
            .setNeutralButton(R.string.btn_update_open_browser) { _, _ ->
                onOpenBrowser(release.htmlUrl)
            }
            .setNegativeButton(R.string.btn_update_later, null)
            .create()

        fun refreshPositiveButton() {
            val positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE) ?: return
            val apk = readyApkFile
            when {
                apk != null -> {
                    binding.layoutDownloadProgress.isVisible = true
                    binding.progressDownload.isIndeterminate = false
                    binding.progressDownload.progress = 100
                    val canInstall = context.packageManager.canRequestPackageInstalls()
                    if (canInstall) {
                        positive.setText(R.string.btn_update_install_now)
                        binding.tvDownloadStatus.setText(R.string.dialog_update_ready_install)
                    } else {
                        positive.setText(R.string.btn_update_grant_install)
                        binding.tvDownloadStatus.setText(R.string.dialog_update_unknown_sources_hint)
                    }
                }
                downloadJob?.isActive == true -> {
                    positive.setText(R.string.btn_update_cancel_download)
                }
                else -> {
                    positive.setText(R.string.btn_update_download)
                }
            }
        }

        fun renderProgress(progress: DownloadProgress) {
            binding.layoutDownloadProgress.visibility = View.VISIBLE
            when (progress) {
                is DownloadProgress.Idle -> Unit
                is DownloadProgress.Downloading -> {
                    val total = progress.totalBytes
                    if (total > 0L) {
                        val pct = ((progress.downloadedBytes * 100L) / total).toInt().coerceIn(0, 100)
                        binding.progressDownload.isIndeterminate = false
                        binding.progressDownload.progress = pct
                        binding.tvDownloadStatus.text = context.getString(
                            R.string.dialog_update_progress_downloading,
                            pct,
                            Formatter.formatShortFileSize(context, progress.downloadedBytes),
                            Formatter.formatShortFileSize(context, total)
                        )
                    } else {
                        binding.progressDownload.isIndeterminate = true
                        binding.tvDownloadStatus.text = context.getString(
                            R.string.dialog_update_progress_indeterminate,
                            Formatter.formatShortFileSize(context, progress.downloadedBytes)
                        )
                    }
                }
                is DownloadProgress.Verifying -> {
                    binding.progressDownload.isIndeterminate = true
                    binding.tvDownloadStatus.setText(R.string.dialog_update_progress_verifying)
                }
                is DownloadProgress.ReadyToInstall -> {
                    readyApkFile = File(progress.apkFilePath)
                    refreshPositiveButton()
                }
                is DownloadProgress.Failed -> {
                    binding.progressDownload.isIndeterminate = false
                    binding.progressDownload.progress = 0
                    val detail = when (progress.reason) {
                        DownloadErrorReason.NETWORK ->
                            context.getString(R.string.update_dl_err_network, progress.detail)
                        DownloadErrorReason.INVALID_URL ->
                            context.getString(R.string.update_dl_err_invalid_url)
                        DownloadErrorReason.UNEXPECTED_CONTENT_TYPE ->
                            context.getString(R.string.update_dl_err_html)
                        DownloadErrorReason.FILE_TOO_LARGE ->
                            context.getString(R.string.update_dl_err_too_large)
                        DownloadErrorReason.SHA256_MISMATCH ->
                            context.getString(R.string.update_dl_err_sha256)
                        DownloadErrorReason.PACKAGE_MISMATCH ->
                            context.getString(R.string.update_dl_err_pkg)
                        DownloadErrorReason.CANCELLED ->
                            context.getString(R.string.update_dl_err_cancelled)
                        DownloadErrorReason.IO_ERROR ->
                            context.getString(R.string.update_dl_err_io, progress.detail)
                    }
                    binding.tvDownloadStatus.text =
                        context.getString(R.string.dialog_update_error_prefix, detail)
                    refreshPositiveButton()
                }
            }
        }

        fun startDownload(lifecycleOwner: LifecycleOwner) {
            downloadJob?.cancel()
            binding.layoutDownloadProgress.isVisible = true
            binding.progressDownload.isIndeterminate = true
            binding.tvDownloadStatus.text = context.getString(
                R.string.dialog_update_progress_indeterminate,
                "0 B"
            )
            lateinit var launched: Job
            launched = lifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                val result = AppUpdateManager.downloadAndVerifyApk(
                    context = context.applicationContext,
                    release = release,
                    channel = settings.updateChannel,
                    customMirror = settings.customUpdateMirror,
                    isCancelled = { !isActive }
                ) { progress ->
                    activity.runOnUiThread {
                        if (dialog.isShowing) {
                            renderProgress(progress)
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    downloadJob = null
                    if (dialog.isShowing) {
                        renderProgress(result)
                    }
                }
            }
            downloadJob = launched
            refreshPositiveButton()
        }

        dialog.setOnShowListener {
            refreshPositiveButton()
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val cached = AppUpdateManager.findVerifiedCachedApk(context.applicationContext, release)
                if (cached != null) {
                    withContext(Dispatchers.Main) {
                        if (dialog.isShowing && downloadJob == null && readyApkFile == null) {
                            readyApkFile = cached
                            refreshPositiveButton()
                        }
                    }
                }
            }
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
                val apk = readyApkFile
                if (apk != null && apk.exists()) {
                    dialog.dismiss()
                    onRequestInstall(apk)
                    return@setOnClickListener
                }
                val activeJob = downloadJob
                if (activeJob != null && activeJob.isActive) {
                    activeJob.cancel()
                    downloadJob = null
                    renderProgress(DownloadProgress.Failed(DownloadErrorReason.CANCELLED))
                    return@setOnClickListener
                }
                startDownload(activity)
            }
        }

        dialog.setOnDismissListener {
            downloadJob?.cancel()
            downloadJob = null
        }

        dialog.show()
        return dialog
    }
}
