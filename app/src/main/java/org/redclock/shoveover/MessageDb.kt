package org.redclock.shoveover

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class MessageDb(context: Context) : SQLiteOpenHelper(context, "messages.db", null, 4) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY,
                title TEXT,
                message TEXT,
                app TEXT,
                date INTEGER,
                priority INTEGER,
                url TEXT,
                url_title TEXT,
                icon TEXT,
                html INTEGER DEFAULT 0,
                receipt TEXT DEFAULT '',
                monospace INTEGER DEFAULT 0,
                attachment_uuid TEXT DEFAULT '',
                attachment_filename TEXT DEFAULT '',
                attachment_content_type TEXT DEFAULT '',
                attachment_url TEXT DEFAULT ''
            )
        """)
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        db.execSQL("DROP TABLE IF EXISTS messages")
        onCreate(db)
    }

    fun insertMessage(msg: PushoverApi.Message) {
        val cv = ContentValues().apply {
            put("id", msg.id)
            put("title", msg.title)
            put("message", msg.message)
            put("app", msg.app)
            put("date", msg.date)
            put("priority", msg.priority)
            put("url", msg.url)
            put("url_title", msg.urlTitle)
            put("icon", msg.icon)
            put("html", msg.html)
            put("receipt", msg.receipt)
            put("monospace", msg.monospace)
            put("attachment_uuid", msg.attachmentUuid)
            put("attachment_filename", msg.attachmentFilename)
            put("attachment_content_type", msg.attachmentContentType)
            put("attachment_url", msg.attachmentUrl)
        }
        writableDatabase.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getMessages(limit: Int = 200): List<PushoverApi.Message> {
        val list = mutableListOf<PushoverApi.Message>()
        val cursor = readableDatabase.rawQuery(
            "SELECT * FROM messages ORDER BY date DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    PushoverApi.Message(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        title = it.getString(it.getColumnIndexOrThrow("title")) ?: "",
                        message = it.getString(it.getColumnIndexOrThrow("message")) ?: "",
                        app = it.getString(it.getColumnIndexOrThrow("app")) ?: "",
                        date = it.getLong(it.getColumnIndexOrThrow("date")),
                        priority = it.getInt(it.getColumnIndexOrThrow("priority")),
                        url = it.getString(it.getColumnIndexOrThrow("url")) ?: "",
                        urlTitle = it.getString(it.getColumnIndexOrThrow("url_title")) ?: "",
                        icon = it.getString(it.getColumnIndexOrThrow("icon")) ?: "",
                        html = it.getInt(it.getColumnIndexOrThrow("html")),
                        receipt = it.getString(it.getColumnIndexOrThrow("receipt")) ?: "",
                        monospace = it.getInt(it.getColumnIndexOrThrow("monospace")),
                        attachmentUuid = it.getString(it.getColumnIndexOrThrow("attachment_uuid")) ?: "",
                        attachmentFilename = it.getString(it.getColumnIndexOrThrow("attachment_filename")) ?: "",
                        attachmentContentType = it.getString(it.getColumnIndexOrThrow("attachment_content_type")) ?: "",
                        attachmentUrl = it.getString(it.getColumnIndexOrThrow("attachment_url")) ?: ""
                    )
                )
            }
        }
        return list
    }

    fun deleteMessage(id: Long) {
        writableDatabase.delete("messages", "id = ?", arrayOf(id.toString()))
    }

    fun clear() {
        writableDatabase.execSQL("DELETE FROM messages")
    }
}
