package org.redclock.shoveover

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class LoginActivity : AppCompatActivity() {

    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var twofaInput: EditText
    private lateinit var twofaRow: LinearLayout
    private lateinit var deviceNameInput: EditText
    private lateinit var loginButton: Button
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar

    private var pendingSecret: String? = null
    private var pendingUserId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If already logged in, go straight to status
        if (Prefs.isLoggedIn(this)) {
            PushoverService.start(this)
            startActivity(Intent(this, StatusActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_login)

        emailInput = findViewById(R.id.email)
        passwordInput = findViewById(R.id.password)
        twofaInput = findViewById(R.id.twofa)
        twofaRow = findViewById(R.id.twofa_row)
        deviceNameInput = findViewById(R.id.device_name)
        loginButton = findViewById(R.id.login_button)
        statusText = findViewById(R.id.status)
        progressBar = findViewById(R.id.progress)

        // Default device name
        deviceNameInput.setText(Build.MODEL)

        loginButton.setOnClickListener { doLogin() }

        requestNotificationPermission()
    }

    private fun doLogin() {
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString().trim()
        val twofa = twofaInput.text.toString().trim().ifBlank { null }
        val deviceName = deviceNameInput.text.toString().trim()
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(25)

        if (email.isBlank() || password.isBlank()) {
            statusText.text = "Email and password required"
            return
        }
        if (deviceName.isBlank()) {
            statusText.text = "Device name required"
            return
        }

        setLoading(true)
        statusText.text = "Logging in..."

        Thread {
            try {
                // Step 1: Login
                val secret: String
                val userId: String

                if (pendingSecret != null && twofa != null) {
                    // Re-login with 2FA
                    val result = PushoverApi.login(email, password, twofa)
                    secret = result.secret
                    userId = result.userId
                } else {
                    val result = PushoverApi.login(email, password, twofa)
                    secret = result.secret
                    userId = result.userId
                }

                runOnUiThread { statusText.text = "Registering device..." }

                // Step 2: Register device
                val device = PushoverApi.registerDevice(secret, deviceName, Prefs.getDeviceUuid(this))

                // Step 3: Save and start service
                Prefs.save(this, secret, userId, device.deviceId, deviceName)

                runOnUiThread {
                    statusText.text = "Success!"
                    PushoverService.start(this)
                    startActivity(Intent(this, StatusActivity::class.java))
                    finish()
                }

            } catch (e: PushoverApi.TwoFactorRequiredException) {
                pendingSecret = null
                runOnUiThread {
                    twofaRow.visibility = View.VISIBLE
                    statusText.text = "Enter your 2FA code"
                    setLoading(false)
                }
            } catch (e: PushoverApi.ApiException) {
                runOnUiThread {
                    statusText.text = "Error: ${e.message}"
                    setLoading(false)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Connection error: ${e.message}"
                    setLoading(false)
                }
            }
        }.start()
    }

    private fun setLoading(loading: Boolean) {
        loginButton.isEnabled = !loading
        progressBar.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1
                )
            }
        }
    }
}
