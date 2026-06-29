package com.kiosk.bluetoothpos

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.*
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var adminTapCount = 0
    private var lastTapTime = 0L

    // ── Bluetooth permission launcher ────────────────────────────────────────
    private val btPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            webView.evaluateJavascript("window.onBluetoothReady && window.onBluetoothReady();", null)
        } else {
            Toast.makeText(this, "Bluetooth permission is required.", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ── Kiosk window flags ───────────────────────────────────────────────
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        )

        setContentView(R.layout.activity_main)
        webView = findViewById(R.id.webView)

        setupWebView()
        setupImmersiveMode()
        tryEnterLockTask()
        requestBluetoothPermissions()

        webView.loadUrl("file:///android_asset/printer.html")
    }

    // ── WebView setup ────────────────────────────────────────────────────────
    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            // Required for Web Bluetooth in WebView
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(false)
            builtInZoomControls = false
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Lock navigation to local assets only
                val url = request.url.toString()
                if (url.startsWith("file:///android_asset/")) {
                    return false // allow
                }
                return true // block everything else
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    android.util.Log.e("KioskWebView", "Error: ${error.description} on ${request.url}")
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            // Grant geolocation automatically (if needed later)
            override fun onGeolocationPermissionsShowPrompt(
                origin: String, callback: GeolocationPermissions.Callback
            ) {
                callback.invoke(origin, true, false)
            }

            // Web Bluetooth permission prompt — auto-allow for local assets
            override fun onPermissionRequest(request: PermissionRequest) {
                val allowedResources = arrayOf(
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                )
                request.grant(request.resources)
            }
        }

        // JavaScript bridge so native code can call back into the page
        webView.addJavascriptInterface(KioskBridge(), "KioskBridge")
    }

    // ── Immersive / fullscreen ───────────────────────────────────────────────
    private fun setupImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                ctrl.hide(WindowInsets.Type.systemBars())
                ctrl.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setupImmersiveMode()
    }

    // ── Lock Task Mode (requires Device Owner) ───────────────────────────────
    private fun tryEnterLockTask() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (!am.isInLockTaskMode) {
            try {
                startLockTask()
            } catch (e: Exception) {
                android.util.Log.w("Kiosk", "LockTask not available (needs Device Owner): ${e.message}")
                // Fallback: keep screen on and use immersive mode only
            }
        }
    }

    // ── Block hardware keys ──────────────────────────────────────────────────
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_UP -> true // consume / block
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onBackPressed() {
        // Block back button entirely in kiosk mode
    }

    // ── Prevent minimize / task switch ──────────────────────────────────────
    override fun onPause() {
        super.onPause()
        // Bring ourselves back to front if something pushed us back
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        startActivity(intent)
    }

    override fun onStop() {
        super.onStop()
        // Re-enter foreground if stopped unexpectedly
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        startActivity(intent)
    }

    // ── Secret admin tap (5 taps on status area) ─────────────────────────────
    // Call this from a hidden tap target in the layout if desired
    fun handleAdminTap() {
        val now = System.currentTimeMillis()
        if (now - lastTapTime > 3000) adminTapCount = 0
        lastTapTime = now
        adminTapCount++
        if (adminTapCount >= 5) {
            adminTapCount = 0
            openAdminLogin()
        }
    }

    private fun openAdminLogin() {
        startActivity(Intent(this, AdminActivity::class.java))
    }

    // ── Bluetooth permissions ────────────────────────────────────────────────
    private fun requestBluetoothPermissions() {
        val perms = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED) {
                perms.add(android.Manifest.permission.BLUETOOTH_SCAN)
            }
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
                perms.add(android.Manifest.permission.BLUETOOTH_CONNECT)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
                perms.add(android.Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }

        if (perms.isNotEmpty()) {
            btPermLauncher.launch(perms.toTypedArray())
        }
    }

    // ── JavaScript bridge ────────────────────────────────────────────────────
    inner class KioskBridge {
        @JavascriptInterface
        fun openAdminPanel() {
            runOnUiThread { openAdminLogin() }
        }

        @JavascriptInterface
        fun getDeviceInfo(): String {
            return """{"model":"${Build.MODEL}","sdk":${Build.VERSION.SDK_INT}}"""
        }

        @JavascriptInterface
        fun isBluetoothEnabled(): Boolean {
            val bm = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            return bm.adapter?.isEnabled == true
        }
    }
}
