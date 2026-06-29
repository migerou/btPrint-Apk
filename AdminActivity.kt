package com.kiosk.bluetoothpos

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.security.MessageDigest

class AdminActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var pinInput: EditText
    private lateinit var statusText: TextView
    private lateinit var adminPanel: LinearLayout
    private lateinit var loginPanel: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_admin)

        prefs = getSharedPreferences("kiosk_config", Context.MODE_PRIVATE)

        pinInput    = findViewById(R.id.pinInput)
        statusText  = findViewById(R.id.statusText)
        adminPanel  = findViewById(R.id.adminPanel)
        loginPanel  = findViewById(R.id.loginPanel)

        // If no PIN set yet, go straight to setup
        if (!prefs.contains("admin_pin_hash")) {
            showSetupMode()
        }

        findViewById<Button>(R.id.loginBtn).setOnClickListener { attemptLogin() }
        findViewById<Button>(R.id.exitAppBtn).setOnClickListener { exitApp() }
        findViewById<Button>(R.id.reloadBtn).setOnClickListener { reloadAndClose() }
        findViewById<Button>(R.id.cancelBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.changePinBtn).setOnClickListener { showChangePinDialog() }
    }

    // ── Login ────────────────────────────────────────────────────────────────
    private fun attemptLogin() {
        val pin = pinInput.text.toString()
        if (pin.isEmpty()) {
            statusText.text = "Enter your PIN."
            return
        }

        val stored = prefs.getString("admin_pin_hash", "") ?: ""
        if (stored.isEmpty()) {
            // First-time setup: save PIN
            savePin(pin)
            showAdminPanel()
        } else if (hashPin(pin) == stored) {
            showAdminPanel()
        } else {
            statusText.text = "Incorrect PIN."
            pinInput.text.clear()
        }
    }

    private fun showSetupMode() {
        statusText.text = "No PIN set. Enter a new PIN to continue."
    }

    private fun showAdminPanel() {
        loginPanel.visibility = View.GONE
        adminPanel.visibility = View.VISIBLE
    }

    // ── Actions ──────────────────────────────────────────────────────────────
    private fun exitApp() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        try { stopLockTask() } catch (_: Exception) {}
        finishAffinity()
    }

    private fun reloadAndClose() {
        finish()
    }

    private fun showChangePinDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 0)
        }
        val newPin = EditText(this).apply {
            hint = "New PIN (min 4 chars)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                        android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        layout.addView(newPin)

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Change Admin PIN")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                val p = newPin.text.toString()
                if (p.length < 4) {
                    Toast.makeText(this, "PIN must be at least 4 characters.", Toast.LENGTH_SHORT).show()
                } else {
                    savePin(p)
                    Toast.makeText(this, "PIN updated.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── Helpers ──────────────────────────────────────────────────────────────
    private fun savePin(pin: String) {
        prefs.edit().putString("admin_pin_hash", hashPin(pin)).apply()
    }

    private fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(pin.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
