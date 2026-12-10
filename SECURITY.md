# SECURITY.md - KASA NOVA Enterprise Security Architecture

## Threat Model & Security Scope
KASA NOVA handles core dual-currency (USD / CDF) accounting, inventory, installments, and agent cash drops for Hamada Group in Kolwezi. 
To protect sensitive financial records and cash drop OTP verification against unauthorized tampering, privilege escalation, or data exfiltration, the application implements defense-in-depth across client, local storage, network, and cloud layers.

---

## 1. Cash Drop OTP Flow (Server-Side Hardening)
- **Zero Plaintext Storage**: Client-side random generation and plaintext OTP storage in Firestore have been completely eliminated.
- **Cloud Functions (Node.js/TypeScript)**:
  - `createCashDrop`: Validates agent permissions via Firebase Auth custom claims (`role == "agent"` or `"owner"`), generates a cryptographically secure 6-digit OTP using Node's `crypto.randomInt`, stores only a salted SHA-256 hash, sets an expiration window (`expiresAt` = +5 minutes), and initializes `attempts = 0` and `status = "pending"`.
  - `confirmCashDrop`: Enforces expiration checks, limits attempts to max 5 (locking upon breach), compares password hashes in constant time to prevent timing attacks, sets `status = "confirmed"`, and appends an immutable audit entry.
- **Client Separation**: The mobile app communicates strictly via Callable Cloud Functions and receives zero OTP plaintext or hash data in client-readable documents.

---

## 2. Firestore Security Rules & Zero-Trust Architecture
- **Default Deny**: All paths default to `allow read, write: if false;`.
- **Named Database & Tenant Isolation**: Uses dedicated Firestore database `ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b`, with operational data scoped under `/shops/{shopId}/...`.
- **Custom Claims Authorization**: User roles (`owner` vs `agent`) are governed exclusively by Firebase Auth Custom Claims (`request.auth.token.role`), preventing client-side privilege tampering and gating owner-only ledgers (including `expenses`, `supplier_debts`, `cash_reconciliations`, and `currency_exchanges`).
- **Field-Level Protection**: Clients are strictly prohibited from writing or mutating `status`, `otpHash`, `confirmedAt`, or audit metadata on cash drops.

---

## 3. App Check & API Key Protection
- **App Check**: Enforces Play Integrity attestation for Firestore, Cloud Functions, and Firebase AI (`Firebase.ai`), utilizing the Debug provider only in debug builds (`BuildConfig.DEBUG`).
- **API Key Restriction**: The Firebase API key must be restricted in the Google Cloud Console to the application package name (`com.aistudio.kasanova.hmkgwz`) and release signing certificate SHA-1 fingerprint.
- **Gemini Integration**: All AI interactions (Lead Finder, Swahili Pitch, AI Advisor) flow securely through Firebase AI with App Check attestation and verified model IDs (`gemini-3.8-flash`).

---

## 4. Local Data Protection, SQLCipher & Biometric Authentication
- **SQLCipher Database Encryption**: Production `KasaDatabase` encrypts SQLite data at rest via SQLCipher (`net.sqlcipher.database.SupportFactory`). Passphrases are 256-bit random secrets protected by Android Keystore (`MasterKey.KeyScheme.AES256_GCM`) inside `EncryptedSharedPreferences` (`db_secure_prefs`), with non-destructive guards preventing key resets while an encrypted database file exists.
- **Secure Storage**: Sensitive preferences and cached offline claims are stored via `EncryptedSharedPreferences` (`KasaPreferences`).
- **Biometric Prompt**: `BiometricPrompt` (with device-credential fallback) is required before confirming or creating cash drops and upon accessing the owner dashboard.

---

## 5. Release Build Hardening & Compliance
- **R8 Obfuscation & Minification**: Enabled with precise ProGuard keep rules preserving Room database entities/DAOs, SQLCipher native JNI hooks, Credential Manager/Auth classes, and Firebase metadata.
- **App Bundle (AAB)**: Configured for App Bundle delivery with ABI splits to maintain an optimized APK footprint well below 25 MB.
- **Manifest Security**: `android:debuggable="false"` and `android:allowBackup="false"`, backed by strict backup and data extraction rules excluding sensitive local database files.
