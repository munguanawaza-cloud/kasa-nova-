# KASA NOVA · Android Build & Publishing Guide

## Overview
Kasa Nova is built with Kotlin, Jetpack Compose, dual-currency Room databases (`kasa_nova_offline.db` and `kasa_nova_db`), and Firebase (`Firestore`, `Auth`, `Crashlytics`, `Firebase AI Logic` with `gemini-3.8-flash`, and `App Check`).

---

## 1. How to Build the Debug APK
Open a terminal in the project root and run:

```bash
gradle assembleDebug --no-daemon
```

The installable debug APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## 2. APIs & Firebase Configuration (No Manual Gemini API Key Required)
- **Gemini AI (`KASA NOVA AI` & `AI Lead Finder`)**: Uses **Firebase AI Logic (`Firebase.ai`)** with App Check attestation (`gemini-3.8-flash`). You do **not** need to put a `GEMINI_API_KEY` in `.env` or source code.
- **`app/google-services.json`**: Currently linked to Firebase project `kasa-nova-app` (`com.aistudio.kasanova.hmkgwz`). If `google-services.json` is absent or offline, the app falls back safely to **Local-only (Room)** mode with no crash.
- **Release App Check (`recaptcha_site_key`)**: For Play Store / release builds (`BuildConfig.DEBUG == false`), create an Android reCAPTCHA Enterprise key in Google Cloud Security and add `<string name="recaptcha_site_key">YOUR_SITE_KEY</string>` to `app/src/main/res/values/strings.xml`.

---

## 3. Signing Fingerprints & Publishing Links
- **Application ID / Package Name**: `com.aistudio.kasanova.hmkgwz`
- **Debug Keystore SHA-1**: `8B:01:36:13:72:7E:AC:72:B8:2E:E9:16:27:99:08:F5:96:DA:22:F5`
- **Debug Keystore SHA-256**: `A9:EB:86:7C:5C:F9:E2:67:3F:4D:18:01:40:30:E1:C2:A5:B4:C5:39:97:F6:82:3D:C4:9A:A9:F1:7B:43:54:AF`
- **Firebase Console**: https://console.firebase.google.com/project/kasa-nova-app/overview
- **Firebase AI Logic Docs**: https://firebase.google.com/docs/ai-logic/get-started
- **Google Cloud reCAPTCHA Enterprise**: https://console.cloud.google.com/security/recaptcha?project=kasa-nova-app
- **Google Play Console**: https://play.google.com/console
