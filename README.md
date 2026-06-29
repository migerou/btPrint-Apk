# Kiosk BT Receipt Printer — Android APK

A kiosk-mode Android app wrapping your Bluetooth ESC/POS receipt printer UI.

## Project structure

```
kiosk-bt-apk/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/
│       │   └── printer.html          ← Your UI (edit this for receipt content)
│       ├── java/com/kiosk/bluetoothpos/
│       │   ├── MainActivity.kt       ← WebView kiosk shell
│       │   ├── AdminActivity.kt      ← PIN-protected admin panel
│       │   └── BootReceiver.kt       ← Auto-launch on boot
│       └── res/
│           ├── layout/
│           │   ├── activity_main.xml
│           │   └── activity_admin.xml
│           └── values/
│               └── themes.xml
├── build.gradle
└── settings.gradle
```

## How to build

1. Open in **Android Studio Hedgehog** or newer
2. Let Gradle sync
3. Build → Generate Signed APK (or just Run for debug)
4. Minimum Android: **8.0 (API 26)**

## Kiosk lockdown

### Without Device Owner (basic)
- Immersive fullscreen hides status/nav bars
- Back, Home, Recents, Volume keys blocked
- App relaunches itself if pushed to background
- Auto-starts on boot

### With Device Owner (full lockdown — recommended)
Run once via ADB after install:
```bash
adb shell dpm set-device-owner com.kiosk.bluetoothpos/.AdminReceiver
```
This enables **Lock Task Mode** — the Home button, Recents, and all system
gestures are fully blocked at the OS level. This is the same mechanism used
by commercial Android kiosks.

## Admin access

Tap the **top-right corner 5 times** to open the admin PIN screen.

On first launch it will ask you to set a PIN. After that:
- **Return to Printer** — close admin and go back
- **Change PIN** — update the admin PIN
- **Exit App** — fully close (stops lock task)

## Web Bluetooth note

Android's system WebView supports Web Bluetooth on Android 6+ via Chrome's
Blink engine. The `navigator.bluetooth.requestDevice()` call will show the
system Bluetooth picker exactly as it does in Chrome on Android.

If Web Bluetooth doesn't work in WebView on your specific device/ROM, the
fallback is to implement BLE natively in Kotlin and bridge it via
`JavascriptInterface` — the `KioskBridge` class is already wired up for this.

## Customising the receipt

Edit `assets/printer.html`. The receipt content is in the `printBtn` click
handler. Change store name, items, prices, etc. there.
