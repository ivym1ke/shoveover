package org.redclock.shoveover

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import okhttp3.*
import okio.ByteString
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class PushoverService : Service() {

    companion object {
        private const val TAG = "PushoverService"
        private const val CHANNEL_SERVICE = "pushover_service"
        private const val CHANNEL_MESSAGES = "pushover_messages"
        private const val CHANNEL_HIGH = "pushover_high"
        private const val CHANNEL_EMERGENCY = "pushover_emergency"
        private const val CHANNEL_LOW = "pushover_low"
        private const val NOTIF_SERVICE_ID = 1
        private const val WS_URL = "wss://client.pushover.net/push"

        const val ACTION_ACKNOWLEDGE = "org.redclock.shoveover.ACKNOWLEDGE"
        const val EXTRA_RECEIPT = "receipt"

        fun start(ctx: Context) {
            val intent = Intent(ctx, PushoverService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, PushoverService::class.java))
        }

        fun acknowledge(ctx: Context, receipt: String) {
            val intent = Intent(ctx, PushoverService::class.java).apply {
                action = ACTION_ACKNOWLEDGE
                putExtra(EXTRA_RECEIPT, receipt)
            }
            ctx.startService(intent)
        }
    }

    private var ws: WebSocket? = null
    private val running = AtomicBoolean(false)
    private val polling = AtomicBoolean(false)
    private var wakeLock: PowerManager.WakeLock? = null
    private var notifId = 100
    private var db: MessageDb? = null
    private val okClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    override fun onCreate() {
        super.onCreate()
        createChannels()
        db = MessageDb(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_ACKNOWLEDGE) {
            val receipt = intent.getStringExtra(EXTRA_RECEIPT) ?: return START_STICKY
            Thread {
                try {
                    val secret = Prefs.getSecret(this) ?: return@Thread
                    PushoverApi.acknowledgeEmergency(secret, receipt)
                    Log.i(TAG, "Acknowledged receipt $receipt")
                } catch (e: Exception) {
                    Log.e(TAG, "Acknowledge failed", e)
                }
            }.start()
            return START_STICKY
        }

        val notification = buildServiceNotification("Connecting...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_SERVICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
        } else {
            startForeground(NOTIF_SERVICE_ID, notification)
        }

        if (running.compareAndSet(false, true)) {
            acquireWakeLock()
            connectWebSocket()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running.set(false)
        ws?.close(1000, "Service stopped")
        ws = null
        releaseWakeLock()
        db?.close()
        super.onDestroy()
    }

    private fun connectWebSocket() {
        val secret = Prefs.getSecret(this) ?: return
        val deviceId = Prefs.getDeviceId(this) ?: return

        // Close any existing socket before opening a new one
        ws?.close(1000, "Reconnecting")
        ws = null

        val request = Request.Builder()
            .url(WS_URL)
            .header("User-Agent", "ShoveOver/1.0 (Android; Open Client)")
            .build()

        ws = okClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "WebSocket open, sending login device=$deviceId")
                webSocket.send("login:$deviceId:$secret\n")
                updateServiceNotification("Connected")
                broadcastStatus("Connected")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                Log.d(TAG, "WS text: ${text.trim()}")
                handleServerMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val text = bytes.utf8()
                Log.d(TAG, "WS binary: ${text.trim()}")
                handleServerMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WebSocket failure: ${t.message}")
                updateServiceNotification("Disconnected, retrying...")
                broadcastStatus("Reconnecting...")
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "WebSocket closed: $code $reason")
                if (running.get()) {
                    updateServiceNotification("Disconnected, retrying...")
                    broadcastStatus("Reconnecting...")
                    scheduleReconnect()
                }
            }
        })
    }

    private fun handleServerMessage(text: String) {
        when {
            text.startsWith("#") -> Log.d(TAG, "Keepalive")
            text.startsWith("!") -> onNewMessage()
            text.startsWith("R") -> reconnect()
            text.startsWith("E") -> {
                Log.w(TAG, "WebSocket rejected by server (os=A device) — switching to polling")
                ws?.close(1000, "Switching to polling")
                ws = null
                startPolling()
            }
            text.startsWith("A") -> {
                Log.w(TAG, "Logged in elsewhere")
                updateServiceNotification("Logged in on another device")
                broadcastStatus("Logged in elsewhere")
            }
            else -> Log.w(TAG, "Unknown server message: ${text.trim()}")
        }
    }

    private fun onNewMessage() {
        Thread {
            try {
                val secret = Prefs.getSecret(this) ?: return@Thread
                val deviceId = Prefs.getDeviceId(this) ?: return@Thread

                val messages = PushoverApi.fetchMessages(secret, deviceId)
                if (messages.isEmpty()) return@Thread

                var highestId = 0L
                for (msg in messages) {
                    db?.insertMessage(msg)
                    Log.i(TAG, "processing msg id=${msg.id} app=${msg.app} attachmentUuid='${msg.attachmentUuid}' attachmentUrl='${msg.attachmentUrl}' attachmentType='${msg.attachmentContentType}'")
                    val hasAttachment = msg.attachmentUrl.isNotBlank() || msg.attachmentUuid.isNotBlank()
                    val attachmentBitmap = if (hasAttachment) {
                        if (msg.attachmentContentType.isNotBlank() && !msg.attachmentContentType.startsWith("image/")) {
                            Log.w(TAG, "attachment is not an image (type=${msg.attachmentContentType}), skipping bitmap")
                            null
                        } else {
                            try {
                                Log.i(TAG, "downloading attachment url='${msg.attachmentUrl}' uuid='${msg.attachmentUuid}'")
                                val bytes = PushoverApi.downloadAttachment(msg.attachmentUrl, msg.attachmentUuid)
                                if (bytes != null && bytes.isNotEmpty()) {
                                    val saveKey = msg.attachmentUuid.ifBlank { msg.id.toString() }
                                    saveAttachment(saveKey, bytes)
                                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    if (bmp == null) Log.e(TAG, "BitmapFactory.decodeByteArray returned null (${ bytes.size} bytes)")
                                    else Log.i(TAG, "decoded bitmap ${bmp.width}x${bmp.height}")
                                    bmp
                                } else {
                                    Log.e(TAG, "downloadAttachment returned null/empty bytes")
                                    null
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "exception downloading attachment", e)
                                null
                            }
                        }
                    } else {
                        Log.d(TAG, "msg id=${msg.id} has no attachment")
                        null
                    }
                    showNotification(msg, attachmentBitmap)
                    if (msg.id > highestId) highestId = msg.id
                }

                // Mark messages as read on server
                if (highestId > 0) {
                    PushoverApi.deleteMessages(secret, deviceId, highestId)
                }

                // Notify UI
                LocalBroadcastManager.getInstance(this)
                    .sendBroadcast(Intent(StatusActivity.ACTION_NEW_MESSAGES))

            } catch (e: Exception) {
                Log.e(TAG, "Error fetching messages", e)
            }
        }.start()
    }

    private fun startPolling() {
        if (!polling.compareAndSet(false, true)) return
        Log.i(TAG, "Starting polling mode (30s interval)")
        updateServiceNotification("Connected")
        broadcastStatus("Connected")
        Thread {
            while (running.get()) {
                onNewMessage()
                try { Thread.sleep(30_000) } catch (_: InterruptedException) { break }
            }
            polling.set(false)
        }.start()
    }

    private fun saveAttachment(uuid: String, bytes: ByteArray) {
        try {
            val dir = getExternalFilesDir("Attachments") ?: return
            if (!dir.exists()) dir.mkdir()
            val file = File(dir, uuid)
            FileOutputStream(file).use { it.write(bytes) }
            Log.i(TAG, "Saved attachment $uuid (${bytes.size} bytes)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save attachment $uuid", e)
        }
    }

    private fun showNotification(msg: PushoverApi.Message, attachmentBitmap: android.graphics.Bitmap? = null) {
        val title = msg.title.ifBlank { msg.app }

        val channel = when {
            msg.priority >= 2 -> CHANNEL_EMERGENCY
            msg.priority >= 1 -> CHANNEL_HIGH
            msg.priority <= -1 -> CHANNEL_LOW
            else -> CHANNEL_MESSAGES
        }

        val style = if (attachmentBitmap != null) {
            NotificationCompat.BigPictureStyle()
                .bigPicture(attachmentBitmap)
                .setBigContentTitle(title)
                .setSummaryText(msg.message)
        } else {
            NotificationCompat.BigTextStyle()
                .bigText(msg.message)
                .setBigContentTitle(title)
                .setSummaryText(msg.app)
        }

        val soundEnabled = Prefs.isSoundEnabled(this)
        val vibrationEnabled = Prefs.isVibrationEnabled(this)
        val groupNotifs = Prefs.isGroupNotifications(this)

        val builder = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(msg.message)
            .setSubText(msg.app)
            .setStyle(style)
            .setAutoCancel(true)
            .setWhen(msg.date * 1000)
            .setShowWhen(true)
            .apply {
                if (groupNotifs) setGroup("pushover_messages")
                if (!soundEnabled) setSilent(true)
                if (!vibrationEnabled) setVibrate(null)
            }

        // Priority mapping
        when {
            msg.priority >= 2 -> {
                builder.priority = NotificationCompat.PRIORITY_MAX
                builder.setCategory(NotificationCompat.CATEGORY_ALARM)
                builder.color = 0xFFFF0000.toInt()
                // Wake the screen for emergency messages
                val fullScreenIntent = Intent(this, StatusActivity::class.java)
                val fullScreenPi = PendingIntent.getActivity(
                    this, notifId + 2000, fullScreenIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                builder.setFullScreenIntent(fullScreenPi, true)
                // Emergency: add Acknowledge action if we have a receipt
                if (msg.receipt.isNotBlank()) {
                    val ackIntent = Intent(this, PushoverService::class.java).apply {
                        action = ACTION_ACKNOWLEDGE
                        putExtra(EXTRA_RECEIPT, msg.receipt)
                    }
                    val ackPi = PendingIntent.getService(
                        this, notifId + 1000, ackIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    builder.addAction(android.R.drawable.ic_menu_send, "Acknowledge", ackPi)
                }
            }
            msg.priority >= 1 -> {
                builder.priority = NotificationCompat.PRIORITY_HIGH
                builder.color = 0xFFFF4444.toInt()
            }
            msg.priority <= -1 -> {
                builder.priority = NotificationCompat.PRIORITY_LOW
            }
            else -> {
                builder.priority = NotificationCompat.PRIORITY_DEFAULT
            }
        }

        // URL action
        if (msg.url.isNotBlank()) {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(msg.url))
            val pi = PendingIntent.getActivity(
                this, notifId, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.setContentIntent(pi)
        } else {
            // Open app on tap
            val intent = Intent(this, StatusActivity::class.java)
            val pi = PendingIntent.getActivity(
                this, notifId, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.setContentIntent(pi)
        }

        try {
            NotificationManagerCompat.from(this).notify(notifId++, builder.build())
        } catch (e: SecurityException) {
            Log.w(TAG, "No notification permission", e)
        }
    }

    private fun reconnect() {
        connectWebSocket()
    }

    private fun scheduleReconnect() {
        if (!running.get()) return
        Thread {
            try {
                Thread.sleep(5000)
            } catch (_: InterruptedException) {}
            if (running.get()) {
                connectWebSocket()
            }
        }.start()
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ShoveOver::WebSocket"
        ).apply { acquire() }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)

        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "Service Status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Persistent notification showing connection status"
                setShowBadge(false)
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MESSAGES, "Messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Normal priority Pushover messages"
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_HIGH, "High Priority", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "High priority Pushover messages"
            }
        )

        val alarmAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_EMERGENCY, "Emergency", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Emergency priority Pushover messages — plays through silent mode"
                setSound(alarmSound, alarmAudioAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
                setBypassDnd(true)
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LOW, "Low Priority", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Low priority Pushover messages"
            }
        )
    }

    private fun buildServiceNotification(text: String): Notification {
        val intent = Intent(this, StatusActivity::class.java)
        val pi = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ShoveOver")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateServiceNotification(text: String) {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_SERVICE_ID, buildServiceNotification(text))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update notification", e)
        }
    }

    private fun broadcastStatus(status: String) {
        LocalBroadcastManager.getInstance(this)
            .sendBroadcast(Intent(StatusActivity.ACTION_STATUS_UPDATE).apply {
                putExtra(StatusActivity.EXTRA_STATUS, status)
            })
    }
}
