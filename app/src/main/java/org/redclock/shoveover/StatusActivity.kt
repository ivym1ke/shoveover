package org.redclock.shoveover

import android.app.AlertDialog
import android.content.*
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class StatusActivity : AppCompatActivity() {

    companion object {
        const val ACTION_NEW_MESSAGES = "org.redclock.shoveover.NEW_MESSAGES"
        const val ACTION_STATUS_UPDATE = "org.redclock.shoveover.STATUS_UPDATE"
        const val EXTRA_STATUS = "status"
    }

    private lateinit var adapter: MessageAdapter
    private lateinit var db: MessageDb
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var emptyText: TextView
    private lateinit var messageList: RecyclerView
    private lateinit var connectionStatus: TextView

    private var allMessages: List<PushoverApi.Message> = emptyList()
    private var searchQuery: String = ""

    private val detailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) refreshMessages()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_NEW_MESSAGES -> refreshMessages()
                ACTION_STATUS_UPDATE -> {
                    connectionStatus.text = intent.getStringExtra(EXTRA_STATUS) ?: ""
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_status)

        db = MessageDb(this)
        swipeRefresh = findViewById(R.id.swipe_refresh)
        emptyText = findViewById(R.id.empty_text)
        messageList = findViewById(R.id.message_list)
        connectionStatus = findViewById(R.id.connection_status)

        val buildSha = findViewById<TextView>(R.id.build_sha)
        buildSha.text = BuildConfig.GIT_SHA

        adapter = MessageAdapter(
            context = this,
            messages = mutableListOf(),
            onAcknowledge = { receipt -> PushoverService.acknowledge(this, receipt) },
            onRowClick = { msg ->
                val intent = Intent(this, MessageDetailActivity::class.java)
                intent.putExtra(MessageDetailActivity.EXTRA_MESSAGE_ID, msg.id)
                detailLauncher.launch(intent)
            }
        )
        messageList.layoutManager = LinearLayoutManager(this)
        messageList.adapter = adapter

        attachSwipeToDelete()

        swipeRefresh.setOnRefreshListener { doRefreshFromNetwork() }

        findViewById<android.widget.Button>(R.id.settings_button).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<android.widget.Button>(R.id.menu_button).setOnClickListener { v ->
            showMenu(v)
        }

        refreshMessages()
        PushoverService.start(this)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Search in action bar only
        val searchItem = menu.add(Menu.NONE, 1, 0, "Search")
        searchItem.setIcon(android.R.drawable.ic_menu_search)
        searchItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
        val searchView = SearchView(this)
        searchItem.actionView = searchView
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(q: String?) = true
            override fun onQueryTextChange(q: String?): Boolean {
                searchQuery = q?.trim() ?: ""
                applyFilter()
                return true
            }
        })
        searchItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem) = true
            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                searchQuery = ""
                applyFilter()
                return true
            }
        })
        return true
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(ACTION_NEW_MESSAGES)
            addAction(ACTION_STATUS_UPDATE)
        }
        LocalBroadcastManager.getInstance(this).registerReceiver(receiver, filter)
        refreshMessages()
    }

    override fun onPause() {
        super.onPause()
        LocalBroadcastManager.getInstance(this).unregisterReceiver(receiver)
    }

    private fun refreshMessages() {
        allMessages = db.getMessages(limit = Prefs.getMaxMessages(this))
        applyFilter()
    }

    private fun applyFilter() {
        val filtered = if (searchQuery.isBlank()) allMessages else {
            val q = searchQuery.lowercase()
            allMessages.filter {
                it.title.lowercase().contains(q) ||
                it.message.lowercase().contains(q) ||
                it.app.lowercase().contains(q)
            }
        }
        adapter.updateMessages(filtered)
        if (filtered.isEmpty()) {
            messageList.visibility = View.GONE
            emptyText.visibility = View.VISIBLE
            emptyText.text = if (searchQuery.isBlank()) "No messages" else "No results for \"$searchQuery\""
        } else {
            messageList.visibility = View.VISIBLE
            emptyText.visibility = View.GONE
        }
    }

    private fun doRefreshFromNetwork() {
        Thread {
            try {
                val secret = Prefs.getSecret(this) ?: return@Thread
                val deviceId = Prefs.getDeviceId(this) ?: return@Thread
                val messages = PushoverApi.fetchMessages(secret, deviceId)
                for (msg in messages) db.insertMessage(msg)
                if (messages.isNotEmpty()) {
                    PushoverApi.deleteMessages(secret, deviceId, messages.maxOf { it.id })
                }
                runOnUiThread {
                    refreshMessages()
                    swipeRefresh.isRefreshing = false
                }
            } catch (e: Exception) {
                runOnUiThread { swipeRefresh.isRefreshing = false }
            }
        }.start()
    }

    private fun showMenu(anchor: View) {
        val popup = androidx.appcompat.widget.PopupMenu(this, anchor)
        popup.menu.apply {
            add(0, 1, 0, "Snooze 15 minutes")
            add(0, 2, 0, "Snooze 30 minutes")
            add(0, 3, 0, "Snooze 1 hour")
            add(0, 4, 0, "Snooze 2 hours")
            add(0, 5, 0, "Snooze 4 hours")
            add(0, 6, 0, "Snooze 8 hours")
            add(0, 7, 0, "Snooze 1 day")
            add(0, 8, 0, "Snooze custom...")
            add(1, 9, 0, "Delete all messages")
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> snooze(15 * 60)
                2 -> snooze(30 * 60)
                3 -> snooze(60 * 60)
                4 -> snooze(2 * 60 * 60)
                5 -> snooze(4 * 60 * 60)
                6 -> snooze(8 * 60 * 60)
                7 -> snooze(24 * 60 * 60)
                8 -> showCustomSnoozeDialog()
                9 -> confirmDeleteAll()
            }
            true
        }
        popup.show()
    }

    private fun snooze(durationSeconds: Int) {
        Thread {
            try {
                val secret = Prefs.getSecret(this) ?: return@Thread
                val deviceId = Prefs.getDeviceId(this) ?: return@Thread
                PushoverApi.snoozeDevice(secret, deviceId, durationSeconds)
                val minutes = durationSeconds / 60
                val label = when {
                    minutes < 60 -> "$minutes min"
                    minutes < 1440 -> "${minutes / 60} hr"
                    else -> "${minutes / 1440} day"
                }
                runOnUiThread {
                    Toast.makeText(this, "Snoozed for $label", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Snooze failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun showCustomSnoozeDialog() {
        val input = EditText(this).apply {
            hint = "Minutes"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("Snooze for how long?")
            .setView(input)
            .setPositiveButton("Snooze") { _, _ ->
                val minutes = input.text.toString().toIntOrNull()
                if (minutes != null && minutes > 0) {
                    snooze(minutes * 60)
                } else {
                    Toast.makeText(this, "Enter a valid number of minutes", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteAll() {
        AlertDialog.Builder(this)
            .setTitle("Delete all messages?")
            .setMessage("This removes all messages from local storage.")
            .setPositiveButton("Delete") { _, _ ->
                db.clear()
                refreshMessages()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun attachSwipeToDelete() {
        val deletePaint = Paint().apply { color = Color.parseColor("#F44336") }
        val callback = object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.adapterPosition
                val msg = adapter.removeAt(pos)
                db.deleteMessage(msg.id)
                allMessages = allMessages.filter { it.id != msg.id }
                if (adapter.itemCount == 0) {
                    messageList.visibility = View.GONE
                    emptyText.visibility = View.VISIBLE
                    emptyText.text = "No messages"
                }
            }

            override fun onChildDraw(
                c: Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder,
                dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
            ) {
                val itemView = viewHolder.itemView
                if (dX > 0) {
                    c.drawRect(itemView.left.toFloat(), itemView.top.toFloat(),
                        itemView.left + dX, itemView.bottom.toFloat(), deletePaint)
                } else if (dX < 0) {
                    c.drawRect(itemView.right + dX, itemView.top.toFloat(),
                        itemView.right.toFloat(), itemView.bottom.toFloat(), deletePaint)
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(messageList)
    }
}
