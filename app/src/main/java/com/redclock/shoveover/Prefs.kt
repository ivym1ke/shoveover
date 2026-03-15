package com.redclock.shoveover

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val NAME = "pushover"
    private const val KEY_SECRET = "secret"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_DEVICE_NAME = "device_name"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getSecret(ctx: Context): String? = prefs(ctx).getString(KEY_SECRET, null)
    fun getDeviceId(ctx: Context): String? = prefs(ctx).getString(KEY_DEVICE_ID, null)
    fun getUserId(ctx: Context): String? = prefs(ctx).getString(KEY_USER_ID, null)
    fun getDeviceName(ctx: Context): String? = prefs(ctx).getString(KEY_DEVICE_NAME, null)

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
