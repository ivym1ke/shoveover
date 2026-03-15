package org.redclock.shoveover

import android.util.Log
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object PushoverApi {
    private const val TAG = "PushoverApi"
    private const val BASE = "https://api.pushover.net/1"
    private const val USER_AGENT = "ShoveOver/1.0 (Android; Open Client)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    data class LoginResult(val secret: String, val userId: String)
    data class DeviceResult(val deviceId: String)
    data class Message(
        val id: Long,
        val title: String,
        val message: String,
        val app: String,
        val date: Long,
        val priority: Int,
        val url: String,
        val urlTitle: String,
        val icon: String,
        val html: Int,
        val receipt: String = "",
        val monospace: Int = 0,
        val attachmentUuid: String = "",
        val attachmentFilename: String = "",
        val attachmentContentType: String = ""
    )

    fun login(email: String, password: String, twofa: String? = null): LoginResult {
        val body = FormBody.Builder()
            .add("email", email)
            .add("password", password)
        if (!twofa.isNullOrBlank()) {
            body.add("twofa", twofa)
        }

        val request = Request.Builder()
            .url("$BASE/users/login.json")
            .header("User-Agent", USER_AGENT)
            .post(body.build())
            .build()

        val response = client.newCall(request).execute()
        val json = JSONObject(response.body!!.string())

        if (response.code == 412) {
            throw TwoFactorRequiredException()
        }
        if (json.getInt("status") != 1) {
            val errors = json.optJSONObject("errors")
            val msg = errors?.keys()?.asSequence()?.map { key ->
                "$key: ${errors.getJSONArray(key).join(", ")}"
            }?.joinToString("; ") ?: "Login failed"
            throw ApiException(msg)
        }

        return LoginResult(
            secret = json.getString("secret"),
            userId = json.getString("id")
        )
    }

    fun registerDevice(secret: String, name: String): DeviceResult {
        val body = FormBody.Builder()
            .add("secret", secret)
            .add("name", name)
            .add("os", "O")
            .build()

        val request = Request.Builder()
            .url("$BASE/devices.json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()

        val response = client.newCall(request).execute()
        val json = JSONObject(response.body!!.string())

        if (json.getInt("status") != 1) {
            val errors = json.optJSONObject("errors")
            val msg = errors?.keys()?.asSequence()?.map { key ->
                "$key: ${errors.getJSONArray(key).join(", ")}"
            }?.joinToString("; ") ?: "Device registration failed"
            throw ApiException(msg)
        }

        return DeviceResult(deviceId = json.getString("id"))
    }

    fun fetchMessages(secret: String, deviceId: String): List<Message> {
        val request = Request.Builder()
            .url("$BASE/messages.json?secret=$secret&device_id=$deviceId")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        val response = client.newCall(request).execute()
        val json = JSONObject(response.body!!.string())

        if (json.getInt("status") != 1) {
            throw ApiException("Failed to fetch messages")
        }

        val messages = mutableListOf<Message>()
        val arr = json.getJSONArray("messages")
        Log.i(TAG, "fetchMessages: got ${arr.length()} messages")
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val msgId = m.getLong("id")

            // Log the full raw message JSON so we can see exactly what fields are present
            Log.i(TAG, "raw msg $msgId JSON: $m")

            // Log attachment fields explicitly for debugging
            val attachmentObj = if (!m.isNull("attachment")) m.optJSONObject("attachment") else null
            if (attachmentObj != null) {
                Log.i(TAG, "msg $msgId has attachment object: $attachmentObj")
            } else if (m.has("attachment")) {
                Log.w(TAG, "msg $msgId has 'attachment' key but value is null/non-object: ${m.opt("attachment")}")
            } else {
                Log.d(TAG, "msg $msgId has no attachment field at all. All keys: ${m.keys().asSequence().toList()}")
            }

            val attachmentUuid = attachmentObj?.optString("id", "") ?: ""
            val attachmentFilename = attachmentObj?.optString("filename", "") ?: ""
            val attachmentContentType = attachmentObj?.optString("content_type", "") ?: ""

            if (attachmentUuid.isNotBlank()) {
                Log.i(TAG, "msg $msgId attachment uuid=$attachmentUuid type=$attachmentContentType file=$attachmentFilename")
            }

            messages.add(
                Message(
                    id = msgId,
                    title = m.optString("title", ""),
                    message = m.optString("message", ""),
                    app = m.optString("app", "Pushover"),
                    date = m.optLong("date", 0),
                    priority = m.optInt("priority", 0),
                    url = m.optString("url", ""),
                    urlTitle = m.optString("url_title", ""),
                    icon = m.optString("icon", ""),
                    html = m.optInt("html", 0),
                    receipt = m.optString("receipt", ""),
                    monospace = m.optInt("monospace", 0),
                    attachmentUuid = attachmentUuid,
                    attachmentFilename = attachmentFilename,
                    attachmentContentType = attachmentContentType
                )
            )
        }
        return messages
    }

    fun deleteMessages(secret: String, deviceId: String, highestId: Long) {
        val body = FormBody.Builder()
            .add("secret", secret)
            .add("message", highestId.toString())
            .build()

        val request = Request.Builder()
            .url("$BASE/devices/$deviceId/update_highest_message.json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()

        client.newCall(request).execute().close()
    }

    fun snoozeDevice(secret: String, deviceId: String, durationSeconds: Int) {
        val body = FormBody.Builder()
            .add("secret", secret)
            .add("duration", durationSeconds.toString())
            .build()

        val request = Request.Builder()
            .url("$BASE/devices/$deviceId/snooze.json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()

        client.newCall(request).execute().close()
    }

    fun acknowledgeEmergency(secret: String, receipt: String) {
        val body = FormBody.Builder()
            .add("secret", secret)
            .build()

        val request = Request.Builder()
            .url("$BASE/receipts/$receipt/acknowledge.json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()

        client.newCall(request).execute().close()
    }

    fun downloadAttachment(uuid: String): ByteArray? {
        val url = "https://api.pushover.net/attachments/$uuid"
        Log.i(TAG, "downloadAttachment: GET $url")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val response = client.newCall(request).execute()
        Log.i(TAG, "downloadAttachment: HTTP ${response.code} for $uuid")
        if (!response.isSuccessful) {
            Log.e(TAG, "downloadAttachment: failed HTTP ${response.code} body=${response.body?.string()}")
            response.close()
            return null
        }
        val bytes = response.body?.bytes()
        response.close()
        Log.i(TAG, "downloadAttachment: got ${bytes?.size ?: 0} bytes for $uuid")
        return bytes
    }

    class TwoFactorRequiredException : Exception("2FA required")
    class ApiException(message: String) : Exception(message)
}
