package org.redclock.shoveover

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

object Prefs {
    private const val NAME = "pushover"
    private const val KEY_SECRET = "secret"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_DEVICE_NAME = "device_name"
    private const val KEY_DEVICE_UUID = "device_uuid"

    // Settings keys
    const val KEY_SOUND_ENABLED = "sound_enabled"
    const val KEY_VIBRATION_ENABLED = "vibration_enabled"
    const val KEY_SOUND_IN_FOREGROUND = "sound_in_foreground"
    const val KEY_GROUP_NOTIFICATIONS = "group_notifications"
    const val KEY_DARK_THEME = "dark_theme"           // "system" | "light" | "dark"
    const val KEY_MAX_MESSAGES = "max_messages"       // int, default 200
    const val KEY_PREVIEW_LINES = "preview_lines"     // int 0=all, 1-5
    const val KEY_SHOW_FULL_DATE = "show_full_date"
    const val KEY_COPY_TITLES = "copy_titles"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getSecret(ctx: Context): String? = prefs(ctx).getString(KEY_SECRET, null)
    fun getDeviceId(ctx: Context): String? = prefs(ctx).getString(KEY_DEVICE_ID, null)
    fun getUserId(ctx: Context): String? = prefs(ctx).getString(KEY_USER_ID, null)
    fun getDeviceName(ctx: Context): String? = prefs(ctx).getString(KEY_DEVICE_NAME, null)

    /** Returns a stable UUID for this install, generating one on first call. */
    fun getDeviceUuid(ctx: Context): String {
        val existing = prefs(ctx).getString(KEY_DEVICE_UUID, null)
        if (!existing.isNullOrBlank()) return existing
        val uuid = UUID.randomUUID().toString().replace("-", "")
        prefs(ctx).edit().putString(KEY_DEVICE_UUID, uuid).apply()
        return uuid
    }

    fun isSoundEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_SOUND_ENABLED, true)
    fun isVibrationEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_VIBRATION_ENABLED, true)
    fun isSoundInForeground(ctx: Context) = prefs(ctx).getBoolean(KEY_SOUND_IN_FOREGROUND, false)
    fun isGroupNotifications(ctx: Context) = prefs(ctx).getBoolean(KEY_GROUP_NOTIFICATIONS, false)
    fun getDarkTheme(ctx: Context): String = prefs(ctx).getString(KEY_DARK_THEME, "system") ?: "system"
    fun getMaxMessages(ctx: Context) = prefs(ctx).getInt(KEY_MAX_MESSAGES, 200)
    fun getPreviewLines(ctx: Context) = prefs(ctx).getInt(KEY_PREVIEW_LINES, 0)
    fun isShowFullDate(ctx: Context) = prefs(ctx).getBoolean(KEY_SHOW_FULL_DATE, false)
    fun isCopyTitles(ctx: Context) = prefs(ctx).getBoolean(KEY_COPY_TITLES, true)

    fun setSetting(ctx: Context, key: String, value: Boolean) {
        prefs(ctx).edit().putBoolean(key, value).apply()
    }

    fun setSetting(ctx: Context, key: String, value: Int) {
        prefs(ctx).edit().putInt(key, value).apply()
    }

    fun setSetting(ctx: Context, key: String, value: String) {
        prefs(ctx).edit().putString(key, value).apply()
    }

    fun isLoggedIn(ctx: Context): Boolean =
        !getSecret(ctx).isNullOrBlank() && !getDeviceId(ctx).isNullOrBlank()

    fun save(ctx: Context, secret: String, userId: String, deviceId: String, deviceName: String) {
        prefs(ctx).edit()
            .putString(KEY_SECRET, secret)
            .putString(KEY_USER_ID, userId)
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_DEVICE_NAME, deviceName)
            .apply()
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}
