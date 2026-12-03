# Handled

**Handled** (`com.macbernardsoft.handled`) is an Android-only, strictly offline, zero-entry personal commitment assistant. It listens to sanctioned message notifications, reads your device calendar on-device, extracts scheduled commitments, reminds you before they happen, resolves conflicts, drafts replies for your explicit approval, and organizes receipts, documents, contacts, and travel itineraries — all inside an encrypted SQLCipher database on your phone.

---

## The Offline & Privacy Promise

> *"All processing happens on this device. Nothing is uploaded. No account is required."*

- **Zero `android.permission.INTERNET`** in the merged manifest (explicitly stripped via `tools:node="remove"` so even bundled on-device ML/OCR libraries cannot open network sockets).
- **Encrypted local storage**: Room database encrypted via **SQLCipher** with a 256-bit passphrase wrapped in **Android Keystore** (`AES/GCM/NoPadding`). Attached vault documents are individually encrypted at rest (`AES-256-GCM`).
- **Update survival**: Real, non-destructive Room migrations (`v1 → v8+`) with zero `fallbackToDestructiveMigration`. If the local Keystore key cannot be unlocked while an existing database file is present, Handled stops with a plain warning rather than silently creating an empty database.
- **Human-in-the-loop**: Handled never sends messages autonomously (intents/share sheets only) and never initiates or completes financial payments (bill flags are review-only).

---

## Sanctioned Capture Policy (Zero `AccessibilityService`)

Handled **deliberately excludes `AccessibilityService`**, both by Google Play policy and by principle. Reading inside other apps' screen hierarchies is spyware-shaped and prohibited outside accessibility tools. Handled uses only sanctioned Android surfaces:

1. **`NotificationListenerService`** (`HandledSignalListener`) under an explicit user-editable app allowlist (WhatsApp, WhatsApp Business, Google Messages, Telegram, Messenger, Signal, and default SMS app), extracting full `MessagingStyle` / `ConversationStyle` message histories, `EXTRA_BIG_TEXT`, and self-authored messages when surfaced by the app.
2. **Optional sideload-only SMS capture** (`content://sms/inbox` and `content://sms/sent`) gated behind `BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION` (`false` in Play release builds) and an opt-in Settings toggle.

---

## Permissions & Why Each Exists

| Permission | Purpose | Play vs. Sideload |
| --- | --- | --- |
| `POST_NOTIFICATIONS` | Posts instant confirmation heads-up prompts, T-1h heads-ups, T-15m reminders, 7 AM morning briefings, lock-screen Today's plan, and Sunday pending digests. | Both |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Captures full message bodies from allowlisted messaging apps on-device. Monitored every 15 minutes by `ListenerKeepAliveWorker`. | Both |
| `READ_CALENDAR` | Strictly read-only 14-day sync from `CalendarContract.Instances` to merge your own events into Home, widgets, lock screen, and conflict checks. Never writes back. | Both |
| `READ_CALL_LOG` | Optional call-signal support (Phase 2 roadmap). Can be skipped during onboarding. | Both |
| `SCHEDULE_EXACT_ALARM` | Fires exact T-1h, T-15m, and travel-hold alarms on time (falls back safely to inexact alarms on Android 14+ when not granted). | Both |
| `USE_FULL_SCREEN_INTENT` | Allows instant provisional confirmation prompts (`Confirm: <activity>`) to surface on a locked screen without `SYSTEM_ALERT_WINDOW`. | Both |
| `READ_SMS` | Optional inbox + outgoing sent SMS body capture. | **Sideload/debug only** (`ENABLE_SIDELOAD_SMS_INGESTION = false` in release builds). |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Prevents aggressive OEM battery managers (e.g., XOS, MIUI, OneUI) from silently killing the notification listener. | **Sideload/debug only** (`app/src/debug/AndroidManifest.xml`); Play release builds deep-link to system battery settings instead. |

---

## `versionCode` Bump Rule (Never Uninstall to Update)

**Every build MUST ship with a strictly higher `versionCode` than the previous build.**

- `app/build.gradle.kts` automatically computes `versionCode = git rev-list --count HEAD + 10` (`versionName = "1.0.<versionCode>"`).
- Every commit increments `versionCode` automatically so `adb install -r` and sideloaded APK updates always install cleanly in place over previous versions.
- **Never instruct users to uninstall before updating** — uninstalling wipes local Room data and Keystore keys regardless of database migrations.

---

## Build & Test Instructions

### Prerequisites
- JDK 17 (`JAVA_HOME`)
- Android SDK (`ANDROID_HOME`) with `platforms/android-36`, `build-tools/36.0.0`, and `platform-tools`

### Commands

```bash
# Run all JVM unit tests
./gradlew testDebugUnitTest

# Build debug (sideload) APK
./gradlew assembleDebug

# Install in-place over an existing build without wiping data
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Build release (Play-compliant: SMS observer & direct battery prompt disabled)
./gradlew assembleRelease
```

### Policy Verification Checklist
After every build, verify the merged manifest (`app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml`) contains:
- **0** `android.permission.INTERNET`
- **0** `android.permission.SYSTEM_ALERT_WINDOW`
- **0** `AccessibilityService` / `BIND_ACCESSIBILITY_SERVICE`
