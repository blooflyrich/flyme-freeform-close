package com.flymeclose.s24.ui

import androidx.appcompat.app.AppCompatActivity
import com.flymeclose.s24.R
import com.flymeclose.s24.databinding.DialogFaqBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object FaqDialog {
    fun show(activity: AppCompatActivity) {
        val binding = DialogFaqBinding.inflate(activity.layoutInflater)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.faq_dialog_title)
            .setView(binding.root)
            .setPositiveButton(R.string.dialog_close, null)
            .show()
    }
}
