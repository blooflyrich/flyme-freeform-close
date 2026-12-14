package com.flymeclose.s24.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.flymeclose.s24.BuildConfig
import com.flymeclose.s24.R
import com.flymeclose.s24.data.OverlaySettingsRepository
import com.flymeclose.s24.databinding.DialogAppWhitelistBinding
import com.flymeclose.s24.databinding.ItemAppWhitelistBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object AppWhitelistDialog {

    private data class AppEntry(
        val packageName: String,
        val label: String,
        val icon: Drawable?,
        val initiallyExcluded: Boolean
    )

    private data class WhitelistRow(
        val entry: AppEntry,
        val checked: Boolean
    )

    private class WhitelistAdapter(
        private val onToggle: (String) -> Unit
    ) : ListAdapter<WhitelistRow, WhitelistAdapter.ViewHolder>(DIFF_CALLBACK) {

        class ViewHolder(val binding: ItemAppWhitelistBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemAppWhitelistBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val row = getItem(position)
            val entry = row.entry
            holder.binding.ivAppIcon.setImageDrawable(entry.icon)
            holder.binding.tvAppLabel.text = entry.label
            holder.binding.tvAppPackage.text = entry.packageName
            holder.binding.cbAppExcluded.isChecked = row.checked
            holder.itemView.setOnClickListener {
                onToggle(entry.packageName)
            }
        }

        companion object {
            private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<WhitelistRow>() {
                override fun areItemsTheSame(oldItem: WhitelistRow, newItem: WhitelistRow): Boolean {
                    return oldItem.entry.packageName == newItem.entry.packageName
                }

                override fun areContentsTheSame(oldItem: WhitelistRow, newItem: WhitelistRow): Boolean {
                    return oldItem.checked == newItem.checked &&
                        oldItem.entry.label == newItem.entry.label
                }
            }
        }
    }

    fun show(activity: AppCompatActivity) {
        val dialogBinding = DialogAppWhitelistBinding.inflate(activity.layoutInflater)
        val draftExcluded = OverlaySettingsRepository.settings.value.excludedPackages.toMutableSet()
        var allEntries: List<AppEntry> = emptyList()
        var currentQuery = ""

        fun updateCountLabel() {
            dialogBinding.tvWhitelistDialogCount.text =
                activity.getString(R.string.whitelist_count_fmt, draftExcluded.size)
        }

        lateinit var adapter: WhitelistAdapter

        fun submitFiltered() {
            val q = currentQuery.trim().lowercase()
            val filtered = if (q.isEmpty()) {
                allEntries
            } else {
                allEntries.filter { entry ->
                    entry.label.lowercase().contains(q) || entry.packageName.lowercase().contains(q)
                }
            }
            val rows = filtered.map { entry ->
                WhitelistRow(entry = entry, checked = entry.packageName in draftExcluded)
            }
            adapter.submitList(rows)
            dialogBinding.tvWhitelistEmpty.visibility =
                if (allEntries.isNotEmpty() && rows.isEmpty()) View.VISIBLE else View.GONE
            updateCountLabel()
        }

        adapter = WhitelistAdapter { pkg ->
            if (!draftExcluded.add(pkg)) {
                draftExcluded.remove(pkg)
            }
            submitFiltered()
        }

        dialogBinding.rvWhitelistApps.layoutManager = LinearLayoutManager(activity)
        dialogBinding.rvWhitelistApps.adapter = adapter
        updateCountLabel()

        dialogBinding.etWhitelistSearch.doAfterTextChanged { editable ->
            currentQuery = editable?.toString().orEmpty()
            submitFiltered()
        }

        dialogBinding.btnWhitelistClearAll.setOnClickListener {
            draftExcluded.clear()
            submitFiltered()
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.whitelist_dialog_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save) { _, _ ->
                OverlaySettingsRepository.setExcludedPackages(draftExcluded)
            }
            .create()

        dialog.show()

        activity.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                loadLaunchableAndExcludedApps(activity.packageManager, draftExcluded)
            }
            if (!dialog.isShowing) return@launch
            allEntries = loaded
            dialogBinding.pbWhitelistLoading.visibility = View.GONE
            submitFiltered()
        }
    }

    private fun loadLaunchableAndExcludedApps(
        pm: PackageManager,
        initiallyExcluded: Set<String>
    ): List<AppEntry> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(
            launcherIntent,
            PackageManager.ResolveInfoFlags.of(0L)
        )
        val entriesByPkg = LinkedHashMap<String, AppEntry>(resolveInfos.size + initiallyExcluded.size)
        for (ri in resolveInfos) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == BuildConfig.APPLICATION_ID && pkg !in initiallyExcluded) continue
            if (pkg in entriesByPkg) continue
            val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
            val icon = runCatching { ri.loadIcon(pm) }.getOrNull()
            entriesByPkg[pkg] = AppEntry(
                packageName = pkg,
                label = label,
                icon = icon,
                initiallyExcluded = pkg in initiallyExcluded
            )
        }

        for (pkg in initiallyExcluded) {
            if (pkg in entriesByPkg) continue
            val appInfo = runCatching {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            }.getOrNull()
            val label = appInfo?.let {
                runCatching { pm.getApplicationLabel(it).toString().trim() }.getOrNull()
            }.takeUnless { it.isNullOrEmpty() } ?: pkg
            val icon = appInfo?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() }
            entriesByPkg[pkg] = AppEntry(
                packageName = pkg,
                label = label,
                icon = icon,
                initiallyExcluded = true
            )
        }

        return entriesByPkg.values.sortedWith(
            compareByDescending<AppEntry> { it.initiallyExcluded }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                .thenBy { it.packageName }
        )
    }
}
