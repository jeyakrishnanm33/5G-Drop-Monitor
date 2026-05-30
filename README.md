# 5G Guard

Monitors your 5G connection and alerts you the moment it drops to 4G LTE.

## Features
- Persistent foreground service — survives screen-off and battery optimisation
- 5-second debounce — no false alarms in tunnels or elevators
- Notification alert with full detail
- Alarm sound (uses system alarm tone)
- Floating overlay popup over any app
- Dual-SIM support — monitor a specific SIM
- Auto-restarts after device reboot

---

## Prerequisites (Windows)

1. **JDK 17**
   - Download from https://adoptium.net
   - Install and note the path (e.g. `C:\Program Files\Eclipse Adoptium\jdk-17...`)

2. **Android SDK (command-line tools only — no Android Studio needed)**
   - Download from https://developer.android.com/studio#command-line-tools-only
   - Extract to `C:\android-sdk\cmdline-tools\latest\`
   - Add to your `PATH`:
     ```
     C:\android-sdk\cmdline-tools\latest\bin
     C:\android-sdk\platform-tools
     ```
   - Set `ANDROID_HOME=C:\android-sdk`

3. **Install SDK packages**
   ```cmd
   sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
   sdkmanager --licenses
   ```

4. **Gradle wrapper jar** — download once:
   ```cmd
   curl -L https://github.com/gradle/gradle/raw/v8.2.0/gradle/wrapper/gradle-wrapper.jar -o gradle\wrapper\gradle-wrapper.jar
   ```

---

## Build

```cmd
gradlew.bat assembleDebug
```

Output APK: `app\build\outputs\apk\debug\app-debug.apk`

---

## Install on phone

1. Enable **Developer options** on your phone:
   - Settings → About phone → tap **Build number** 7 times

2. Enable **USB debugging** in Developer options

3. Connect phone via USB, then:
   ```cmd
   adb devices          # confirm phone is listed
   adb install app\build\outputs\apk\debug\app-debug.apk
   ```

---

## View logs (while testing)

```cmd
adb logcat -s FiveGGuard:D
```

---

## Permissions required

| Permission | Why |
|---|---|
| `READ_PHONE_STATE` | Detect network type changes |
| `FOREGROUND_SERVICE` | Run persistent background service |
| `POST_NOTIFICATIONS` | Send alerts |
| `RECEIVE_BOOT_COMPLETED` | Auto-start after reboot |
| `SYSTEM_ALERT_WINDOW` | Show floating overlay popup |
| `WAKE_LOCK` | Keep service alive during Doze mode |

---

## Testing tips

- Use a real 5G phone — emulators cannot simulate network type changes
- Walk into a building or basement to trigger a genuine 5G → 4G drop
- Or temporarily toggle airplane mode off → on to force a reconnect at LTE
- Watch logs with `adb logcat` to see exactly what network type is being reported

---

## Known device quirks

| Brand | Issue |
|---|---|
| Xiaomi / Redmi / POCO | May report `LTE` even while showing 5G icon — check `overrideNetworkType` |
| Samsung | Usually accurate; MIUI devices need extra testing |
| OnePlus | Generally reliable |

The app uses `TelephonyDisplayInfo.overrideNetworkType` (API 31+) which is more accurate than `getDataNetworkType()` for NSA 5G detection.

---

## Project structure

```
app/src/main/kotlin/com/fivegguard/
├── service/
│   └── NetworkMonitorService.kt   ← core: telephony listener + alerts
├── receiver/
│   └── BootReceiver.kt            ← auto-start after reboot
├── ui/
│   └── MainActivity.kt            ← settings UI + permission flow
└── util/
    └── Prefs.kt                   ← SharedPreferences wrapper
```
