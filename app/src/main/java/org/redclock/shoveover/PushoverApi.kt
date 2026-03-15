package org.redclock.shoveover

import android.os.Build
import android.util.Log
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object PushoverApi {
    private const val TAG = "PushoverApi"
    private const val BASE = "https://api.pushover.net/1"
    private const val VERSION_NAME = "4.3.1"
    private const val VERSION_CODE = "431"
    private const val USER_AGENT = "ShoveOver/$VERSION_NAME (Android; Open Client)"

    // Mimics the format the official Android app sends: versionName|SDK_INT|OS_RELEASE|MANUFACTURER|MODEL|versionCode
    private val APP_VERSION_HEADER: String get() =
        "$VERSION_NAME|${Build.VERSION.SDK_INT}|${Build.VERSION.RELEASE}|${Build.MANUFACTURER}|${Build.MODEL}|$VERSION_CODE"

    private val loggingInterceptor = Interceptor { chain ->
        val req = chain.request()
        val sb = StringBuilder()
        sb.append("\n>>> ${req.method} ${req.url}")
        req.headers.forEach { (name, value) -> sb.append("\n    $name: $value") }
        req.body?.let { body ->
            val buf = okio.Buffer()
            body.writeTo(buf)
            sb.append("\n    [body] ${buf.readUtf8()}")
        }
        Log.i(TAG, sb.toString())

        val resp: Response = chain.proceed(req)
        val bodyBytes = resp.body?.bytes() ?: byteArrayOf()
        val bodyStr = String(bodyBytes)
        val sb2 = StringBuilder()
        sb2.append("\n<<< ${resp.code} ${req.url}")
        resp.headers.forEach { (name, value) -> sb2.append("\n    $name: $value") }
        sb2.append("\n    [body] $bodyStr")
        Log.i(TAG, sb2.toString())

        // Rebuild response since we consumed the body
        resp.newBuilder()
            .body(bodyBytes.toResponseBody(resp.body?.contentType()))
            .build()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .addInterceptor(loggingInterceptor)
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
        val attachmentContentType: String = "",
        val attachmentUrl: String = ""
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
            .header("X-Pushover-App", APP_VERSION_HEADER)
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

    fun registerDevice(secret: String, name: String, uuid: String): DeviceResult {
        val body = FormBody.Builder()
            .add("name", name)
            .add("os", "A")
            .add("uuid", uuid)
            .build()

        val request = Request.Builder()
            .url("$BASE/devices.json")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $secret")
            .header("X-Pushover-App", APP_VERSION_HEADER)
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
            .url("$BASE/messages.json?device_id=$deviceId")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $secret")
            .header("X-Pushover-App", APP_VERSION_HEADER)
            .get()
            .build()

        val response = client.newCall(request).execute()
        val rawBody = response.body!!.string()
        Log.i(TAG, "fetchMessages raw response: $rawBody")
        val json = JSONObject(rawBody)

        if (json.getInt("status") != 1) {
            throw ApiException("Failed to fetch messages")
        }

        val messages = mutableListOf<Message>()
        val arr = json.getJSONArray("messages")
        Log.i(TAG, "fetchMessages: got ${arr.length()} messages, top-level keys: ${json.keys().asSequence().toList()}")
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
            val attachmentUrl = attachmentObj?.optString("url", "") ?: ""

            if (attachmentUuid.isNotBlank()) {
                Log.i(TAG, "msg $msgId attachment uuid=$attachmentUuid url=$attachmentUrl type=$attachmentContentType file=$attachmentFilename")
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
                    attachmentContentType = attachmentContentType,
                    attachmentUrl = attachmentUrl
                )
            )
        }
        return messages
    }

    fun deleteMessages(secret: String, deviceId: String, highestId: Long) {
        val body = FormBody.Builder()
            .add("message", highestId.toString())
            .build()

        val request = Request.Builder()
            .url("$BASE/devices/$deviceId/update_highest_message.json")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $secret")
            .header("X-Pushover-App", APP_VERSION_HEADER)
            .post(body)
            .build()

        client.newCall(request).execute().close()
    }

    fun snoozeDevice(secret: String, deviceId: String, durationSeconds: Int) {
        val body = FormBody.Builder()
            .add("duration", durationSeconds.toString())
            .build()

        val request = Request.Builder()
            .url("$BASE/devices/$deviceId/snooze.json")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $secret")
            .header("X-Pushover-App", APP_VERSION_HEADER)
            .post(body)
            .build()

        client.newCall(request).execute().close()
    }

    fun acknowledgeEmergency(secret: String, receipt: String) {
        val body = FormBody.Builder()
            .build()

        val request = Request.Builder()
            .url("$BASE/receipts/$receipt/acknowledge.json")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $secret")
            .header("X-Pushover-App", APP_VERSION_HEADER)
            .post(body)
            .build()

        client.newCall(request).execute().close()
    }

    fun downloadAttachment(attachmentUrl: String, uuid: String = ""): ByteArray? {
        val url = if (attachmentUrl.isNotBlank()) attachmentUrl
                  else "https://api.pushover.net/attachments/$uuid"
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
