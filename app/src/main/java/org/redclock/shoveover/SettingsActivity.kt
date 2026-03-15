package org.redclock.shoveover

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Settings"

        // --- Alerts ---
        val soundSwitch = findViewById<SwitchCompat>(R.id.pref_sound_enabled)
        soundSwitch.isChecked = Prefs.isSoundEnabled(this)
        soundSwitch.setOnCheckedChangeListener { _, v ->
            Prefs.setSetting(this, Prefs.KEY_SOUND_ENABLED, v)
        }

        val vibSwitch = findViewById<SwitchCompat>(R.id.pref_vibration)
        vibSwitch.isChecked = Prefs.isVibrationEnabled(this)
        vibSwitch.setOnCheckedChangeListener { _, v ->
            Prefs.setSetting(this, Prefs.KEY_VIBRATION_ENABLED, v)
        }

        val fgSwitch = findViewById<SwitchCompat>(R.id.pref_sound_foreground)
        fgSwitch.isChecked = Prefs.isSoundInForeground(this)
        fgSwitch.setOnCheckedChangeListener { _, v ->
            Prefs.setSetting(this, Prefs.KEY_SOUND_IN_FOREGROUND, v)
        }

        val groupSwitch = findViewById<SwitchCompat>(R.id.pref_group_notifs)
        groupSwitch.isChecked = Prefs.isGroupNotifications(this)
        groupSwitch.setOnCheckedChangeListener { _, v ->
            Prefs.setSetting(this, Prefs.KEY_GROUP_NOTIFICATIONS, v)
        }

        // --- Theme ---
        val themeSummary = findViewById<TextView>(R.id.pref_theme_summary)
        fun updateThemeSummary() {
            themeSummary.text = when (Prefs.getDarkTheme(this)) {
                "dark" -> "Dark"
                "light" -> "Light"
                else -> "System default"
            }
        }
        updateThemeSummary()
        findViewById<android.view.View>(R.id.pref_theme_row).setOnClickListener {
            val options = arrayOf("System default", "Light", "Dark")
            val values = arrayOf("system", "light", "dark")
            val current = values.indexOf(Prefs.getDarkTheme(this)).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Theme")
                .setSingleChoiceItems(options, current) { dialog, which ->
                    Prefs.setSetting(this, Prefs.KEY_DARK_THEME, values[which])
                    AppCompatDelegate.setDefaultNightMode(when (values[which]) {
                        "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                        "light" -> AppCompatDelegate.MODE_NIGHT_NO
                        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    })
                    updateThemeSummary()
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // --- Max Messages ---
        val maxSummary = findViewById<TextView>(R.id.pref_max_messages_summary)
        val maxOptions = intArrayOf(50, 100, 200, 500, 1000, Int.MAX_VALUE)
        val maxLabels = arrayOf("50", "100", "200", "500", "1000", "All")
        fun updateMaxSummary() {
            val v = Prefs.getMaxMessages(this)
            val label = if (v == Int.MAX_VALUE) "All" else "$v"
            maxSummary.text = label
        }
        updateMaxSummary()
        findViewById<android.view.View>(R.id.pref_max_messages_row).setOnClickListener {
            val current = maxOptions.indexOfFirst { it == Prefs.getMaxMessages(this) }.coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Max messages to keep")
                .setSingleChoiceItems(maxLabels, current) { dialog, which ->
                    Prefs.setSetting(this, Prefs.KEY_MAX_MESSAGES, maxOptions[which])
                    updateMaxSummary()
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // --- Preview Lines ---
        val linesSummary = findViewById<TextView>(R.id.pref_preview_lines_summary)
        val linesOptions = intArrayOf(0, 1, 2, 3, 4, 5)
        val linesLabels = arrayOf("All lines", "1 line", "2 lines", "3 lines", "4 lines", "5 lines")
        fun updateLinesSummary() {
            val v = Prefs.getPreviewLines(this)
            linesSummary.text = if (v == 0) "All lines" else "$v line${if (v == 1) "" else "s"}"
        }
        updateLinesSummary()
        findViewById<android.view.View>(R.id.pref_preview_lines_row).setOnClickListener {
            val current = linesOptions.indexOf(Prefs.getPreviewLines(this)).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Preview lines")
                .setSingleChoiceItems(linesLabels, current) { dialog, which ->
                    Prefs.setSetting(this, Prefs.KEY_PREVIEW_LINES, linesOptions[which])
                    updateLinesSummary()
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // --- Show full date ---
        val fullDateSwitch = findViewById<SwitchCompat>(R.id.pref_full_date)
        fullDateSwitch.isChecked = Prefs.isShowFullDate(this)
        fullDateSwitch.setOnCheckedChangeListener { _, v ->
            Prefs.setSetting(this, Prefs.KEY_SHOW_FULL_DATE, v)
        }

        // --- Copy titles ---
        val copySwitch = findViewById<SwitchCompat>(R.id.pref_copy_titles)
        copySwitch.isChecked = Prefs.isCopyTitles(this)
        copySwitch.setOnCheckedChangeListener { _, v ->
            Prefs.setSetting(this, Prefs.KEY_COPY_TITLES, v)
        }

        // --- Account ---
        findViewById<TextView>(R.id.pref_device_name).text = Prefs.getDeviceName(this) ?: "—"
        val userKeyView = findViewById<TextView>(R.id.pref_user_key)
        val userId = Prefs.getUserId(this) ?: "—"
        userKeyView.text = userId
        userKeyView.setOnClickListener {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("User Key", userId))
            android.widget.Toast.makeText(this, "User key copied", android.widget.Toast.LENGTH_SHORT).show()
        }

        // --- Logout ---
        findViewById<Button>(R.id.settings_logout).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Log out?")
                .setMessage("This will remove your account from this device.")
                .setPositiveButton("Log out") { _, _ ->
                    PushoverService.stop(this)
                    Prefs.clear(this)
                    MessageDb(this).clear()
                    startActivity(Intent(this, LoginActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    })
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
