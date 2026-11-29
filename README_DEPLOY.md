# README_DEPLOY.md - KASA NOVA Deployment & Setup Guide

## 1. Firebase Project Setup & Blaze Plan
1. Open the [Firebase Console](https://console.firebase.google.com/).
2. Select or create your Firebase project (`kasa-nova`).
3. Upgrade your Firebase project billing plan to the **Blaze (Pay as you go) plan** (required for deploying Cloud Functions that make outbound network requests or external API calls).

## 2. Deploying Firestore Rules & Cloud Functions
Install Firebase CLI and log in:
```bash
firebase login
```

Deploy Firestore security rules and Cloud Functions:
```bash
firebase deploy --only functions,firestore:rules
```

## 3. App Check Configuration
- In the Firebase Console, go to **App Check**.
- Register your Android app with **Play Integrity** (for production release).
- For local debugging, `DebugAppCheckProviderFactory` is automatically installed in debug builds.

## 4. Google Maps & API Key Restriction (BuildConfig / local.properties)
- Never hardcode API keys in source code.
- Provide your API keys in `.env` (or via AI Studio Secrets panel).
- In Google Cloud Console, restrict your Firebase API Key and Google Maps API Key by:
  - **Package name**: `com.aistudio.kasanova.hmkgwz`
  - **SHA-1 certificate fingerprint** of your release/debug keystore.

## 5. CI / CD Release Build Bundle (AAB)
To generate an optimized Release Android App Bundle (AAB) with R8 minification and ABI splits:
```bash
./gradlew bundleRelease
```
