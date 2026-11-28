# KASA NOVA · Android Build Guide

## Overview
Kasa Nova is built with Kotlin, Jetpack Compose, Room (local offline database), and optional Firebase Firestore / Auth / Crashlytics cloud synchronization.

---

## 1. How to Build the Debug APK
Open a terminal in the project root and run:

```bash
gradle assembleDebug --no-daemon
```

The resulting installable debug APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## 2. Firebase Configuration (`google-services.json`)
- If you want cloud synchronization and Google Sign-In enabled, place your `google-services.json` file inside the `app/` directory (`app/google-services.json`).
- **Local-Only Fallback**: If `google-services.json` is missing or Firebase is unavailable, the build will still succeed without errors, and the app will operate fully in offline **Local-only** mode backed by Room. No API keys are hardcoded.

---

## 3. Firebase Fingerprint Setup (SHA-1 & SHA-256)
To enable Google Sign-In and Firebase Authentication:
1. Generate or view your signing keystore fingerprints. For the debug keystore, run:
   ```bash
   keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android
   ```
2. Copy the **SHA-1** and **SHA-256** certificate fingerprints.
3. Open your project in the [Firebase Console](https://console.firebase.google.com/), go to **Project Settings**, and add your Android app with package name `com.aistudio.kasanova.hmkgwz`.
4. Paste the SHA-1 and SHA-256 fingerprints into your Firebase Android app configuration settings.
