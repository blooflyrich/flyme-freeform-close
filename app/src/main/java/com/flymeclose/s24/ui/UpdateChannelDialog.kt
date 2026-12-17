package com.flymeclose.s24.ui

import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import androidx.core.view.isVisible
import com.flymeclose.s24.R
import com.flymeclose.s24.data.OverlaySettings
import com.flymeclose.s24.databinding.DialogUpdateChannelBinding
import com.flymeclose.s24.update.AppUpdateManager
import com.flymeclose.s24.update.UpdateChannel
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object UpdateChannelDialog {

    fun show(
        context: Context,
        settings: OverlaySettings,
        onOpenReleases: () -> Unit,
        onSave: (UpdateChannel, String) -> Unit
    ) {
        val binding = DialogUpdateChannelBinding.inflate(LayoutInflater.from(context))
        if (settings.updateChannel == UpdateChannel.CUSTOM_MIRROR) {
            binding.rbCustomMirror.isChecked = true
        } else {
            binding.rbGithubDirect.isChecked = true
        }
        binding.etCustomMirror.setText(settings.customUpdateMirror)

        fun updateMirrorVisibility() {
            val isMirror = binding.rbCustomMirror.isChecked
            binding.tilCustomMirror.isVisible = isMirror
            if (!isMirror) {
                binding.tilCustomMirror.error = null
            }
        }
        updateMirrorVisibility()

        binding.rgUpdateChannel.setOnCheckedChangeListener { _, _ ->
            updateMirrorVisibility()
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dialog_channel_title)
            .setView(binding.root)
            .setPositiveButton(R.string.btn_channel_save, null)
            .setNeutralButton(R.string.btn_channel_open_releases) { _, _ ->
                onOpenReleases()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
                val chosenChannel = if (binding.rbCustomMirror.isChecked) {
                    UpdateChannel.CUSTOM_MIRROR
                } else {
                    UpdateChannel.GITHUB_DIRECT
                }
                val mirrorUrl = binding.etCustomMirror.text?.toString()?.trim().orEmpty()
                if (chosenChannel == UpdateChannel.CUSTOM_MIRROR && !AppUpdateManager.isValidHttpsUrl(mirrorUrl)) {
                    binding.tilCustomMirror.error = context.getString(R.string.error_mirror_required_https)
                    return@setOnClickListener
                }
                binding.tilCustomMirror.error = null
                dialog.dismiss()
                onSave(chosenChannel, mirrorUrl)
            }
        }

        dialog.show()
    }
}
