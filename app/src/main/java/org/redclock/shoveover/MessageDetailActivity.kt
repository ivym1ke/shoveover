package org.redclock.shoveover

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Bundle
import android.text.Html
import android.text.format.DateFormat
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Date

class MessageDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MESSAGE_ID = "message_id"
    }

    private lateinit var db: MessageDb
    private var message: PushoverApi.Message? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_message_detail)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        db = MessageDb(this)
        val msgId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
        if (msgId == -1L) { finish(); return }

        message = db.getMessages(limit = Prefs.getMaxMessages(this)).find { it.id == msgId }
        if (message == null) { finish(); return }

        bindMessage(message!!)
    }

    private fun bindMessage(msg: PushoverApi.Message) {
        title = msg.title.ifBlank { msg.app }

        // Icon
        val iconView = findViewById<ImageView>(R.id.detail_icon)
        IconCache.loadInto(iconView, msg.icon)

        // Title
        val titleView = findViewById<TextView>(R.id.detail_title)
        titleView.text = msg.title.ifBlank { msg.app }

        // App + Date
        val appDateView = findViewById<TextView>(R.id.detail_app_date)
        val dateStr = if (Prefs.isShowFullDate(this)) {
            DateFormat.format("MMM d, yyyy h:mm a", Date(msg.date * 1000)).toString()
        } else {
            android.text.format.DateUtils.getRelativeTimeSpanString(
                msg.date * 1000, System.currentTimeMillis(),
                android.text.format.DateUtils.MINUTE_IN_MILLIS
            ).toString()
        }
        appDateView.text = "${msg.app} · $dateStr"

        // Message body
        val msgView = findViewById<TextView>(R.id.detail_message)
        msgView.text = if (msg.html > 0) {
            Html.fromHtml(msg.message, Html.FROM_HTML_MODE_COMPACT)
        } else {
            msg.message
        }
        if (msg.monospace > 0) msgView.typeface = Typeface.MONOSPACE

        // Attachment image
        val attachView = findViewById<ImageView>(R.id.detail_attachment)
        val hasAttachment = msg.attachmentUuid.isNotBlank() || msg.attachmentUrl.isNotBlank()
        if (hasAttachment) {
            val fileKey = msg.attachmentUuid.ifBlank { msg.id.toString() }
            Log.i("MessageDetail", "attachment key=$fileKey type=${msg.attachmentContentType}")
            val file = File(getExternalFilesDir("Attachments"), fileKey)
            Log.i("MessageDetail", "looking for file: ${file.absolutePath} exists=${file.exists()} size=${if (file.exists()) file.length() else -1}")
            val isImage = msg.attachmentContentType.isBlank() || msg.attachmentContentType.startsWith("image/")
            if (file.exists() && isImage) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    Log.i("MessageDetail", "decoded bitmap ${bmp.width}x${bmp.height}")
                    attachView.setImageBitmap(bmp)
                    attachView.visibility = View.VISIBLE
                } else {
                    Log.e("MessageDetail", "BitmapFactory.decodeFile returned null for ${file.absolutePath}")
                }
            } else if (!file.exists()) {
                Log.w("MessageDetail", "attachment file not found — was it downloaded?")
            }
        }

        // URL
        val urlView = findViewById<TextView>(R.id.detail_url)
        if (msg.url.isNotBlank()) {
            urlView.text = msg.urlTitle.ifBlank { msg.url }
            urlView.visibility = View.VISIBLE
            urlView.setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(msg.url)))
            }
        }

        // Acknowledge button
        val ackBtn = findViewById<Button>(R.id.detail_ack_button)
        if (msg.priority >= 2 && msg.receipt.isNotBlank()) {
            ackBtn.visibility = View.VISIBLE
            ackBtn.setOnClickListener {
                ackBtn.isEnabled = false
                ackBtn.text = "Acknowledging..."
                PushoverService.acknowledge(this, msg.receipt)
                Toast.makeText(this, "Acknowledged", Toast.LENGTH_SHORT).show()
            }
        }

        // Copy
        findViewById<Button>(R.id.detail_copy).setOnClickListener {
            val text = buildString {
                if (Prefs.isCopyTitles(this@MessageDetailActivity) && msg.title.isNotBlank()) {
                    append(msg.title)
                    append("\n")
                }
                append(msg.message)
            }
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("Pushover message", text))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        }

        // Share
        findViewById<Button>(R.id.detail_share).setOnClickListener {
            val text = buildString {
                if (msg.title.isNotBlank()) { append(msg.title); append("\n") }
                append(msg.message)
                if (msg.url.isNotBlank()) { append("\n"); append(msg.url) }
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                if (msg.title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, msg.title)
            }
            startActivity(Intent.createChooser(intent, "Share message"))
        }

        // Delete
        findViewById<Button>(R.id.detail_delete).setOnClickListener {
            db.deleteMessage(msg.id)
            setResult(RESULT_OK)
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
