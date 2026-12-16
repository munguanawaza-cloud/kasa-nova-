# KASA NOVA — Kolwezi Operations & Accounting Suite

[![KASA NOVA Android CI](https://github.com/munguanawaza-cloud/kasa-nova-/actions/workflows/main.yml/badge.svg)](https://github.com/munguanawaza-cloud/kasa-nova-/actions/workflows/main.yml)

**Application ID:** `com.aistudio.kasanova.hmkgwz`  
**Namespace:** `com.example`  
**Repository:** [munguanawaza-cloud/kasa-nova-](https://github.com/munguanawaza-cloud/kasa-nova-)  
**Firebase Project:** `kasa-nova-app` (Named Firestore DB: `ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b`)

---

## Overview

KASA NOVA is an offline-first Android application (Kotlin + Jetpack Compose + Material 3) built for retail, installment collections, dual-currency cash vault management (USD / CDF), inventory control, consented field fleet GPS tracking, and cloud sync in Kolwezi.

### Core Capabilities
- **Dual-Currency Accounting (USD & CDF):** Strictly isolated cash ledgers (`TransactionEntity`), atomic sales, installment schedules, 5% early-bird discount handling, net-cash cancellation refunds, FX currency exchanges, supplier debts, expenses, and shift cash reconciliations.
- **Encrypted Offline Storage (Room v9 + SQLCipher 4.5.4):** Non-destructive Room schema migrations (`MIGRATION_1_2` .. `MIGRATION_8_9`), fail-closed `DbEncryption` & `DbSafety` protection, AndroidKeyStore-backed `EncryptedSharedPreferences`, and non-destructive backup/restore helpers.
- **Zero-Trust Firebase Integration:** Google Sign-In via Credential Manager, shop-scoped Custom Claims RBAC (`owner` / `agent`), App Check (Play Integrity / Debug), WorkManager connected background sync (`KasaSyncWorker`), and Firestore security rules tested against the local emulator.
- **Consented Field Fleet & Visit Tracking:** Real Android `FusedLocationProviderClient` foreground service (`FleetLocationService`), employee consent enforcement (`consentAcceptedAtMillis`), offline route point queuing with deduplication, customer visit check-in/out linked to sales/collections, and Google Maps fleet visualization (via `MAPS_API_KEY` manifest placeholder).

---

## Local Build & Verification

### Prerequisites
- JDK 21
- Android SDK Platform 36 & Build-Tools `36.0.0`
- Gradle 9.3.1
- Node.js + Firebase CLI (for Firestore rules emulator tests)

### Commands
```bash
# Run Android Lint & all Unit/Robolectric tests
gradle :app:lintDebug :app:testDebugUnitTest

# Build Debug APK
gradle :app:assembleDebug

# Run Firestore Security Rules unit tests against local emulator
firebase emulators:exec --only firestore "node --test firestore.test.js"
```

---

## GitHub Actions CI/CD & Secrets Setup

Workflow file: `.github/workflows/main.yml`

1. **`debug-ci`** (runs on `push`, `pull_request`, and `workflow_dispatch`):
   - Verifies project structure & Firebase config (`GOOGLE_SERVICES_JSON` if `app/google-services.json` is not committed).
   - Verifies Gradle dependency resolution.
   - Runs `gradle testDebugUnitTest lintDebug assembleDebug --no-daemon`.
   - Uploads Unit Test Reports, Android Lint Report, and Debug APK artifacts.

2. **`release-ci`** (runs on `push` to `main` or `workflow_dispatch` after `debug-ci`):
   - Checks for release signing secrets:
     - `KEYSTORE_BASE64` (or `RELEASE_KEYSTORE_BASE64`)
     - `RELEASE_KEYSTORE_PASSWORD`
     - `RELEASE_KEY_ALIAS`
     - `RELEASE_KEY_PASSWORD`
   - Optional environment secrets:
     - `GOOGLE_SERVICES_JSON`
     - `MAPS_API_KEY`
   - Builds signed `app-release.aab` & `app-release.apk`, verifies signatures with `apksigner` and `jarsigner`, and uploads `KASA-NOVA-Release-Artifacts`.

> **Security Note:** Never commit release `.jks`/`.keystore` files, keystore passwords, or raw API keys into Git.
