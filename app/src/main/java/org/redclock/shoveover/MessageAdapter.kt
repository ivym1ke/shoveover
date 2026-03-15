package org.redclock.shoveover

import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.text.Html
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.Date

class MessageAdapter(
    private val context: Context,
    private var messages: MutableList<PushoverApi.Message>,
    private val onAcknowledge: (receipt: String) -> Unit = {},
    private val onRowClick: (message: PushoverApi.Message) -> Unit = {}
) : RecyclerView.Adapter<MessageAdapter.ViewHolder>() {

    private val isDark: Boolean
        get() = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val bg: RelativeLayout = view.findViewById(R.id.msg_background)
        val icon: ImageView = view.findViewById(R.id.msg_icon)
        val title: TextView = view.findViewById(R.id.msg_title)
        val date: TextView = view.findViewById(R.id.msg_date)
        val message: TextView = view.findViewById(R.id.msg_message)
        val url: TextView = view.findViewById(R.id.msg_url)
        val attachment: ImageView = view.findViewById(R.id.msg_attachment)
        val ackButton: Button = view.findViewById(R.id.msg_acknowledge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(context).inflate(R.layout.message_row, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount() = messages.size

    fun getItem(position: Int): PushoverApi.Message = messages[position]

    fun removeAt(position: Int): PushoverApi.Message {
        val msg = messages.removeAt(position)
        notifyItemRemoved(position)
        return msg
    }

    fun updateMessages(newMessages: List<PushoverApi.Message>) {
        messages = newMessages.toMutableList()
        notifyDataSetChanged()
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val msg = messages[position]

        // App icon
        holder.icon.setImageResource(android.R.drawable.ic_dialog_info)
        if (msg.icon.isNotBlank()) {
            IconCache.loadInto(holder.icon, msg.icon)
        }

        holder.title.text = msg.title.ifBlank { msg.app }

        // Date: full or relative
        if (Prefs.isShowFullDate(context)) {
            holder.date.text = DateFormat.format("MMM d, h:mm a", Date(msg.date * 1000))
        } else {
            holder.date.text = DateUtils.getRelativeTimeSpanString(
                msg.date * 1000,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE
            )
        }

        // Message body with optional HTML and monospace
        val msgText = if (msg.html > 0) {
            Html.fromHtml(msg.message, Html.FROM_HTML_MODE_COMPACT)
        } else {
            msg.message
        }
        holder.message.text = msgText
        holder.message.typeface = if (msg.monospace > 0) Typeface.MONOSPACE else Typeface.DEFAULT

        // Preview lines limit
        val previewLines = Prefs.getPreviewLines(context)
        if (previewLines > 0) {
            holder.message.maxLines = previewLines
            holder.message.ellipsize = android.text.TextUtils.TruncateAt.END
        } else {
            holder.message.maxLines = Int.MAX_VALUE
            holder.message.ellipsize = null
        }

        // URL
        if (msg.url.isNotBlank()) {
            holder.url.visibility = View.VISIBLE
            holder.url.text = msg.urlTitle.ifBlank { msg.url }
        } else {
            holder.url.visibility = View.GONE
        }

        // Attachment image
        if (msg.attachmentUuid.isNotBlank() && msg.attachmentContentType.startsWith("image/")) {
            val file = File(context.getExternalFilesDir("Attachments"), msg.attachmentUuid)
            if (file.exists()) {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                if (bitmap != null) {
                    holder.attachment.setImageBitmap(bitmap)
                    holder.attachment.visibility = View.VISIBLE
                } else {
                    holder.attachment.visibility = View.GONE
                }
            } else {
                holder.attachment.visibility = View.GONE
            }
        } else {
            holder.attachment.visibility = View.GONE
        }

        // Acknowledge button (emergency only)
        if (msg.priority >= 2 && msg.receipt.isNotBlank()) {
            holder.ackButton.visibility = View.VISIBLE
            holder.ackButton.isEnabled = true
            holder.ackButton.text = "Acknowledge"
            holder.ackButton.setOnClickListener {
                holder.ackButton.isEnabled = false
                holder.ackButton.text = "Acknowledging..."
                onAcknowledge(msg.receipt)
            }
        } else {
            holder.ackButton.visibility = View.GONE
        }

        // Row click → detail
        holder.bg.setOnClickListener { onRowClick(msg) }

        // Background color by priority
        val bgColor = when {
            msg.priority >= 2 -> if (isDark) 0xFF660000.toInt() else 0xFFFECCCD.toInt()
            msg.priority == 1 -> if (isDark) 0xFF7F0000.toInt() else 0xFFFEE5E5.toInt()
            else -> if (isDark) 0xFF1B1B1B.toInt() else 0xFFFAFAFA.toInt()
        }
        holder.bg.setBackgroundColor(bgColor)

        val titleColor = if (isDark) 0xFFBBBBBB.toInt() else 0xFF333333.toInt()
        val msgColor = if (isDark) 0xFFBBBBBB.toInt() else 0xFF333333.toInt()
        val dateColor = if (isDark) 0xFF888888.toInt() else 0xFFBBBBBB.toInt()
        holder.title.setTextColor(titleColor)
        holder.message.setTextColor(msgColor)
        holder.date.setTextColor(dateColor)
    }
}
