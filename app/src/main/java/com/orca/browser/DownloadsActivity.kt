package com.orca.browser

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

class DownloadsActivity : Activity(), DownloadCenter.Listener {

    private lateinit var contentContainer: View
    private lateinit var btnBack: ImageButton
    private lateinit var btnClearFinished: Button
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView

    private var downloadCenter: DownloadCenter? = null
    private var adapter: DownloadsAdapter? = null
    private var pendingResumeTaskId: String? = null
    private var activePopup: PopupMenu? = null
    private var activeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloads)

        contentContainer = findViewById(R.id.content_container)
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)
        btnBack = findViewById(R.id.btn_downloads_back)
        btnClearFinished = findViewById(R.id.btn_clear_finished)
        listView = findViewById(R.id.downloads_list)
        emptyView = findViewById(R.id.downloads_empty)

        val downloadsAdapter = DownloadsAdapter(layoutInflater) { task ->
            onActionClicked(task)
        }
        adapter = downloadsAdapter
        listView.adapter = downloadsAdapter

        btnBack.setOnClickListener { finish() }
        btnClearFinished.setOnClickListener {
            downloadCenter?.clearFinished()
        }

        listView.setOnItemLongClickListener { _, view, position, _ ->
            val currentAdapter = adapter ?: return@setOnItemLongClickListener false
            if (position !in 0 until currentAdapter.count) return@setOnItemLongClickListener false
            val task = currentAdapter.getItem(position)
            showRowMenu(view, task)
            true
        }

        downloadCenter = DownloadCenter.getInstance(this).also {
            it.addListener(this)
        }
    }

    override fun onDownloadsChanged(tasks: List<DownloadTask>) {
        if (isFinishing || isDestroyed) return
        adapter?.setTasks(tasks)
        emptyView.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onActionClicked(task: DownloadTask) {
        when (task.state) {
            DownloadState.RUNNING,
            DownloadState.QUEUED -> downloadCenter?.pause(task.id)
            DownloadState.PAUSED,
            DownloadState.FAILED -> resumeWithPermissionCheck(task.id)
            DownloadState.COMPLETED -> openDownloadedFile(task)
        }
    }

    private fun resumeWithPermissionCheck(taskId: String) {
        if (FileSaver.needsRuntimeStoragePermission() && !FileSaver.hasStoragePermission(this)) {
            pendingResumeTaskId = taskId
            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_STORAGE_PERMISSION
            )
            return
        }
        downloadCenter?.resume(taskId)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_STORAGE_PERMISSION) {
            val taskId = pendingResumeTaskId
            pendingResumeTaskId = null
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted && taskId != null) {
                downloadCenter?.resume(taskId)
            } else if (!granted) {
                Toast.makeText(this, R.string.storage_permission_needed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openDownloadedFile(task: DownloadTask) {
        val intent = FileSaver.buildOpenIntent(this, task)
        if (intent == null) {
            Toast.makeText(this, R.string.no_app_can_open, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.no_app_can_open, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showRowMenu(anchor: View, task: DownloadTask) {
        val popup = PopupMenu(this, anchor)
        if (task.state == DownloadState.QUEUED ||
            task.state == DownloadState.RUNNING ||
            task.state == DownloadState.PAUSED
        ) {
            popup.menu.add(0, MENU_CANCEL, 0, R.string.download_cancel)
        }
        popup.menu.add(0, MENU_COPY_LINK, 1, R.string.link_copy)
        popup.menu.add(0, MENU_REMOVE_LIST, 2, R.string.download_remove_list)
        if (task.state == DownloadState.COMPLETED) {
            popup.menu.add(0, MENU_DELETE_FILE, 3, R.string.download_delete_file)
        }

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_CANCEL -> {
                    downloadCenter?.cancel(task.id)
                    true
                }
                MENU_COPY_LINK -> {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Link", task.url))
                    Toast.makeText(this, R.string.link_copied_toast, Toast.LENGTH_SHORT).show()
                    true
                }
                MENU_REMOVE_LIST -> {
                    downloadCenter?.removeFromList(task.id)
                    true
                }
                MENU_DELETE_FILE -> {
                    confirmDeleteFile(task)
                    true
                }
                else -> false
            }
        }
        activePopup = popup
        popup.setOnDismissListener {
            if (activePopup === popup) {
                activePopup = null
            }
        }
        popup.show()
    }

    private fun confirmDeleteFile(task: DownloadTask) {
        val dialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.delete_file_confirm, task.fileName))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                downloadCenter?.deleteCompletedFile(task.id)
            }
            .create()
        activeDialog = dialog
        dialog.setOnDismissListener {
            if (activeDialog === dialog) {
                activeDialog = null
            }
        }
        dialog.show()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        activePopup?.dismiss()
        activePopup = null
        activeDialog?.dismiss()
        activeDialog = null
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)
    }

    override fun onDestroy() {
        activePopup?.dismiss()
        activePopup = null
        activeDialog?.dismiss()
        activeDialog = null
        downloadCenter?.removeListener(this)
        downloadCenter = null
        adapter?.clear()
        listView.adapter = null
        adapter = null
        super.onDestroy()
    }

    private class DownloadsAdapter(
        private val inflater: LayoutInflater,
        private val onActionClick: (DownloadTask) -> Unit
    ) : BaseAdapter() {

        private val items = mutableListOf<DownloadTask>()

        fun setTasks(newTasks: List<DownloadTask>) {
            items.clear()
            items.addAll(newTasks)
            notifyDataSetChanged()
        }

        fun clear() {
            items.clear()
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): DownloadTask = items[position]

        override fun getItemId(position: Int): Long = items[position].id.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view: View
            val holder: ViewHolder
            if (convertView == null) {
                view = inflater.inflate(R.layout.item_download_row, parent, false)
                holder = ViewHolder(
                    nameView = view.findViewById(R.id.download_name),
                    statusView = view.findViewById(R.id.download_status),
                    progressBar = view.findViewById(R.id.download_progress),
                    actionButton = view.findViewById(R.id.download_action_btn)
                )
                view.tag = holder
            } else {
                view = convertView
                holder = view.tag as ViewHolder
            }

            val task = items[position]
            holder.nameView.text = task.fileName
            holder.statusView.text = task.statusText()

            val showProgress = task.state == DownloadState.RUNNING ||
                task.state == DownloadState.PAUSED ||
                task.state == DownloadState.QUEUED
            if (showProgress) {
                holder.progressBar.visibility = View.VISIBLE
                val pct = task.progressPercent()
                if (pct < 0) {
                    holder.progressBar.isIndeterminate = (task.state == DownloadState.RUNNING ||
                        task.state == DownloadState.QUEUED)
                    if (!holder.progressBar.isIndeterminate) {
                        holder.progressBar.progress = 0
                    }
                } else {
                    holder.progressBar.isIndeterminate = false
                    holder.progressBar.progress = pct
                }
            } else {
                holder.progressBar.visibility = View.GONE
            }

            holder.actionButton.setText(
                when (task.state) {
                    DownloadState.RUNNING,
                    DownloadState.QUEUED -> R.string.download_pause
                    DownloadState.PAUSED,
                    DownloadState.FAILED -> R.string.download_resume
                    DownloadState.COMPLETED -> R.string.download_open
                }
            )
            holder.actionButton.setOnClickListener { onActionClick(task) }
            return view
        }

        private class ViewHolder(
            val nameView: TextView,
            val statusView: TextView,
            val progressBar: ProgressBar,
            val actionButton: Button
        )
    }

    companion object {
        private const val REQUEST_STORAGE_PERMISSION = 3001
        private const val MENU_CANCEL = 1
        private const val MENU_COPY_LINK = 2
        private const val MENU_REMOVE_LIST = 3
        private const val MENU_DELETE_FILE = 4
    }
}
