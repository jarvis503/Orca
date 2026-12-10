package com.orca.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HistoryActivity : Activity() {

    private sealed class HistoryRow {
        data class Header(val label: String) : HistoryRow()
        data class Entry(val entry: HistoryEntry) : HistoryRow()
    }

    private lateinit var contentContainer: View
    private lateinit var btnBack: ImageButton
    private lateinit var btnClearAll: Button
    private lateinit var searchField: EditText
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var footerText: TextView

    private var historyStore: HistoryStore? = null
    private var adapter: HistoryAdapter? = null
    private val searchHandler = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null
    private var activePopup: PopupMenu? = null
    private var activeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        contentContainer = findViewById(R.id.content_container)
        ResponsiveUi.applyCenteredContentWidth(contentContainer, this)
        btnBack = findViewById(R.id.btn_history_back)
        btnClearAll = findViewById(R.id.btn_clear_all)
        searchField = findViewById(R.id.history_search)
        listView = findViewById(R.id.history_list)
        emptyView = findViewById(R.id.history_empty)

        val footerView = layoutInflater.inflate(R.layout.item_history_footer, listView, false)
        footerText = footerView.findViewById(R.id.history_footer_text)
        listView.addFooterView(footerView, null, false)

        val historyAdapter = HistoryAdapter(layoutInflater)
        adapter = historyAdapter
        listView.adapter = historyAdapter

        historyStore = HistoryStore.getInstance(this)

        setupListeners()
        loadHistory(null)
    }

    private fun setupListeners() {
        btnBack.setOnClickListener { finish() }

        btnClearAll.setOnClickListener { confirmClearAll() }

        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                val previous = pendingSearch
                if (previous != null) {
                    searchHandler.removeCallbacks(previous)
                }
                val queryText = s?.toString()
                val task = Runnable { loadHistory(queryText) }
                pendingSearch = task
                searchHandler.postDelayed(task, SEARCH_DEBOUNCE_MS)
            }
        })

        listView.setOnItemClickListener { _, _, position, _ ->
            val currentAdapter = adapter ?: return@setOnItemClickListener
            if (position !in 0 until currentAdapter.count) return@setOnItemClickListener
            val row = currentAdapter.getItem(position) as? HistoryRow.Entry ?: return@setOnItemClickListener
            returnUrl(row.entry.url, openInNewTab = false)
        }

        listView.setOnItemLongClickListener { _, view, position, _ ->
            val currentAdapter = adapter ?: return@setOnItemLongClickListener false
            if (position !in 0 until currentAdapter.count) return@setOnItemLongClickListener false
            val row = currentAdapter.getItem(position) as? HistoryRow.Entry
                ?: return@setOnItemLongClickListener false
            showEntryMenu(view, row.entry)
            true
        }
    }

    private fun loadHistory(searchText: String?) {
        historyStore?.query(searchText, HistoryStore.DEFAULT_QUERY_LIMIT) { entries ->
            if (isFinishing || isDestroyed) return@query
            val currentAdapter = adapter ?: return@query
            val rows = buildGroupedRows(entries)
            currentAdapter.setRows(rows)
            emptyView.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
            footerText.visibility =
                if (entries.size >= HistoryStore.DEFAULT_QUERY_LIMIT) View.VISIBLE else View.GONE
        }
    }

    private fun showEntryMenu(anchor: View, entry: HistoryEntry) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, MENU_OPEN_NEW_TAB, 0, R.string.link_open_new_tab)
        popup.menu.add(0, MENU_COPY_LINK, 1, R.string.link_copy)
        popup.menu.add(0, MENU_DELETE, 2, R.string.delete)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_OPEN_NEW_TAB -> {
                    returnUrl(entry.url, openInNewTab = true)
                    true
                }
                MENU_COPY_LINK -> {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Link", entry.url))
                    Toast.makeText(this, R.string.link_copied_toast, Toast.LENGTH_SHORT).show()
                    true
                }
                MENU_DELETE -> {
                    deleteEntry(entry)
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

    private fun deleteEntry(entry: HistoryEntry) {
        historyStore?.delete(entry.id)
        val currentAdapter = adapter ?: return
        currentAdapter.removeEntry(entry.id)
        val remainingEntries = currentAdapter.entryCount()
        emptyView.visibility = if (remainingEntries == 0) View.VISIBLE else View.GONE
        if (remainingEntries < HistoryStore.DEFAULT_QUERY_LIMIT) {
            footerText.visibility = View.GONE
        }
    }

    private fun confirmClearAll() {
        val dialog = AlertDialog.Builder(this)
            .setMessage(R.string.clear_history_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                historyStore?.clearAll {
                    if (isFinishing || isDestroyed) return@clearAll
                    adapter?.setRows(emptyList())
                    emptyView.visibility = View.VISIBLE
                    footerText.visibility = View.GONE
                }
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

    private fun returnUrl(url: String, openInNewTab: Boolean) {
        val data = Intent().apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_NEW_TAB, openInNewTab)
        }
        setResult(RESULT_OK, data)
        finish()
    }

    private fun buildGroupedRows(entries: List<HistoryEntry>): List<HistoryRow> {
        if (entries.isEmpty()) return emptyList()

        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = todayCal.timeInMillis
        todayCal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterdayStart = todayCal.timeInMillis

        val todayLabel = getString(R.string.history_today)
        val yesterdayLabel = getString(R.string.history_yesterday)
        val dateFormat = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

        val rows = ArrayList<HistoryRow>(entries.size + 8)
        var lastHeader: String? = null

        for (entry in entries) {
            val label = when {
                entry.lastVisit >= todayStart -> todayLabel
                entry.lastVisit >= yesterdayStart -> yesterdayLabel
                else -> dateFormat.format(Date(entry.lastVisit))
            }
            if (label != lastHeader) {
                rows.add(HistoryRow.Header(label))
                lastHeader = label
            }
            rows.add(HistoryRow.Entry(entry))
        }
        return rows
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
        searchHandler.removeCallbacksAndMessages(null)
        pendingSearch = null
        adapter?.clear()
        listView.adapter = null
        adapter = null
        historyStore = null
        super.onDestroy()
    }

    private class HistoryAdapter(
        private val inflater: LayoutInflater
    ) : BaseAdapter() {

        private val rows = mutableListOf<HistoryRow>()

        fun setRows(newRows: List<HistoryRow>) {
            rows.clear()
            rows.addAll(newRows)
            notifyDataSetChanged()
        }

        fun removeEntry(entryId: Long) {
            val idx = rows.indexOfFirst { it is HistoryRow.Entry && it.entry.id == entryId }
            if (idx < 0) return
            rows.removeAt(idx)

            val prevIdx = idx - 1
            if (prevIdx >= 0 && rows[prevIdx] is HistoryRow.Header) {
                val hasNextEntryInGroup = idx < rows.size && rows[idx] is HistoryRow.Entry
                if (!hasNextEntryInGroup) {
                    rows.removeAt(prevIdx)
                }
            }
            notifyDataSetChanged()
        }

        fun entryCount(): Int {
            var count = 0
            for (row in rows) {
                if (row is HistoryRow.Entry) count++
            }
            return count
        }

        fun clear() {
            rows.clear()
            notifyDataSetChanged()
        }

        override fun getCount(): Int = rows.size

        override fun getItem(position: Int): HistoryRow = rows[position]

        override fun getItemId(position: Int): Long {
            return when (val row = rows[position]) {
                is HistoryRow.Entry -> row.entry.id
                is HistoryRow.Header -> -position.toLong() - 1L
            }
        }

        override fun getViewTypeCount(): Int = 2

        override fun getItemViewType(position: Int): Int {
            return when (rows[position]) {
                is HistoryRow.Header -> VIEW_TYPE_HEADER
                is HistoryRow.Entry -> VIEW_TYPE_ENTRY
            }
        }

        override fun areAllItemsEnabled(): Boolean = false

        override fun isEnabled(position: Int): Boolean = rows[position] is HistoryRow.Entry

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            return when (val row = rows[position]) {
                is HistoryRow.Header -> {
                    val view = convertView
                        ?: inflater.inflate(R.layout.item_history_header, parent, false)
                    val titleView = view as TextView
                    titleView.text = row.label
                    view
                }
                is HistoryRow.Entry -> {
                    val view: View
                    val holder: EntryViewHolder
                    if (convertView == null) {
                        view = inflater.inflate(R.layout.item_history_entry, parent, false)
                        holder = EntryViewHolder(
                            titleView = view.findViewById(R.id.history_entry_title),
                            urlView = view.findViewById(R.id.history_entry_url)
                        )
                        view.tag = holder
                    } else {
                        view = convertView
                        holder = view.tag as EntryViewHolder
                    }
                    holder.titleView.text = row.entry.title
                    holder.urlView.text = row.entry.url
                    view
                }
            }
        }

        private class EntryViewHolder(
            val titleView: TextView,
            val urlView: TextView
        )

        companion object {
            private const val VIEW_TYPE_HEADER = 0
            private const val VIEW_TYPE_ENTRY = 1
        }
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_NEW_TAB = "new_tab"

        private const val SEARCH_DEBOUNCE_MS = 250L
        private const val MENU_OPEN_NEW_TAB = 1
        private const val MENU_COPY_LINK = 2
        private const val MENU_DELETE = 3
    }
}
