# KASA NOVA — Phase Audit, Repair & Production Verification Report

**Project:** KASA NOVA Android (`com.aistudio.kasanova.hmkgwz` / namespace `com.example`)  
**Target Market:** Kolwezi – Lualaba – DRC  
**Firebase Project:** `kasa-nova-app` (`525873442066`)  
**Firestore Named Database:** `ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b`  
**Registered OAuth Debug SHA-1 (`app/google-services.json`):** `99a8688882cb1179bf8388bb6a3b37ba17f35f8f`  
**Container `debug.keystore` SHA-1:** `8B:01:36:13:72:7E:AC:72:B8:2E:E9:16:27:99:08:F5:96:DA:22:F5`  
**Container `debug.keystore` SHA-256:** `A9:EB:86:7C:5C:F9:E2:67:3F:4D:18:01:40:30:E1:C2:A5:B4:C5:39:97:F6:82:3D:C4:9A:A9:F1:7B:43:54:AF`  

---

## 1. Phase 1 Codebase Audit Summary (Pre-Repair Verified Baseline)

### 1.1 Confirmed Working Foundations
- **Currency Separation (USD vs CDF):** `SaleEntity`, `PaymentEntity`, `ExpenseEntity`, `TransactionEntity`, and `CurrencyExchangeEntity` maintain separate USD and CDF amounts without hidden auto-conversion.
- **Room + SQLCipher Integration:** `KasaDatabase` uses `DbEncryption.getSupportFactory(appContext)` backed by `net.sqlcipher.database.SupportFactory` and an `EncryptedSharedPreferences` + Android Keystore `MasterKey` (`AES256_GCM`) passphrase on non-Robolectric devices.
- **Non-Destructive Migrations:** `KasaDatabase` had `ALL_MIGRATIONS` from v1→v7 using `CREATE TABLE IF NOT EXISTS` and `PRAGMA table_info` + `ALTER TABLE ... ADD COLUMN` without `fallbackToDestructiveMigration()`.
- **Operational Tracking:** `WorkShiftEntity` (`work_shifts`) and `CashReconciliationEntity` (`cash_reconciliations`) persist check-in/check-out timestamps, zone (`Kolwezi`), expected/actual USD & CDF cash, discrepancies, and lock flags in Room.
- **Scan Module Isolation:** `com.example.scan.ScanReport` remains untouched and isolated.

### 1.2 Verified Defects & Gaps Fixed in This Order
1. **Offline/Local RBAC Bypass (`UserClaims.kt`, `KasaViewModel.kt`, `MainAppScaffold.kt`, 4 Screens):**
   - `UserClaimsManager.refreshClaims()` called `getIdToken(true)` only; offline failures returned `null`, causing `isVerifiedAgentLocked()` to evaluate `false` and unlock Owner actions (`saveProduct`, `adjustStock`, `cancelSale`, `confirmCashDropOtp`).
   - Clicking `dismissPendingApproval()` ("Mode Local") cleared `isPendingApproval` with `role == null`, also evaluating `isVerifiedAgentLocked()` as `false`.
   - Sign-out in `MainAppScaffold.kt` did not invoke a state-clearing `onSignedOut()` handler or clear cached claims/streams.
2. **Refund Double-Penalty (`KasaViewModel.kt`, `OperationalAnalytics.kt`):**
   - `SaleDao.cancelSaleWithRestockAtomic()` set `sale.isCancelled = true` (removing `sale.profitAmount` from revenue/gross profit) AND recorded `ExpenseCategory.REFUND` + `TransactionEntity(EXPENSE)`.
   - Both `KasaViewModel.observeLocalLedgers()` and `OperationalAnalytics.computeContributionMetrics()` subtracted `ExpenseCategory.REFUND` from `netProfit` again, double-penalizing profit. Cash vault (`TransactionDao`) must keep deducting `EXPENSE`, while operating expense totals in profit calculations must exclude `ExpenseCategory.REFUND`.
3. **Sample Seed Cash Ledger Mismatch (`KasaOfflineRepository.kt`):**
   - `seedKolweziSampleData()` inserted paid sales, installment collection, and fuel expense without matching `TransactionEntity` rows, causing `expectedCashUsd` / `expectedCashCdf` to miss seeded liquidity.
4. **OperationalMetricsStore `todayKey()` & `runBlocking` (`OperationalMetricsStore.kt`, `KasaViewModel.kt`):**
   - `checkIn`, `checkOut`, and `saveReconciliation` passed `nowMillis` timestamps but queried `TimeUtils.todayKey()` (wall clock) instead of `TimeUtils.todayKey(nowMillis)`.
   - `getActiveShift` and `computeWorkedHoursForDay` used `runBlocking`. Refactored to `suspend` and pure Flow computation inside `KasaViewModel.observeOperationalMetrics()`.
5. **Missing Supplier Debts Module & Sync Identity (`KasaEntities.kt`, `KasaDao.kt`, `KasaDatabase.kt` v8, `FirebaseSyncManager.kt`, `KasaReportsGenerator.kt`):**
   - Added `SupplierDebtEntity` (`supplier_debts`) & `SupplierDebtDao` (`recordSupplierPaymentAtomic` creating an `EXPENSE` `TransactionEntity` in the exact currency).
   - Added `remoteId` column across operational Room tables via non-destructive `MIGRATION_7_8` (Room `version = 8`) to stabilize Firestore document IDs and prevent duplicate pushes across devices.
   - Separated Customer Receivables vs Supplier Debts in `KasaReportType.OUTSTANDING_DEBTS` (preserving all 9 report types) and added Supplier Debts management in Inventory (`InventoryScreen.kt`).
6. **Hardening, Firebase Rules, Config, ProGuard & CI:**
   - Added SQLCipher/Auth/Scan ProGuard keep rules (`app/proguard-rules.pro`), Keystore corruption-safe guard (`DbEncryption.kt`), debug-gated App Check logs (`AppCheckHelper.kt`), named DB alignment (`firebase.json`, `firestore.rules`, `firestore.test.js`, `firebase-blueprint.json`), and enabled unit test execution in `.github/workflows/main.yml`.

---

## 2. Database Schema Evolution (v7 → v8 Non-Destructive)
- **Migration:** `MIGRATION_7_8` appends `remote_id TEXT NOT NULL DEFAULT ''` to existing tables (`customers`, `products`, `sales`, `payments`, `expenses`, `work_shifts`, `cash_reconciliations`, `stock_movements`, `installment_schedules`, `currency_exchanges`) via `ALTER TABLE ... ADD COLUMN` and creates `supplier_debts` via `CREATE TABLE IF NOT EXISTS`.
- **Guarantee:** Zero `DROP TABLE`, zero `fallbackToDestructiveMigration`, all pre-existing customer/product/sale/payment/reconciliation records remain intact.

---

## 3. Executed Tests & Build Verification (Actual Run Outputs)

### 3.1 Android Unit & Robolectric Tests (`gradle :app:testDebugUnitTest --no-daemon`)
- **Result:** **PASS** (exit code `0`, 30 tests executed across 8 suites, 0 failed, 0 skipped):
  - `AppErrorLoggerTest`: 3/3 passed
  - `ExampleUnitTest`: 1/1 passed
  - `KasaBillingPdfTest`: 5/5 passed
  - `KasaBusinessLogicTest`: 4/4 passed
  - `KasaDatabaseRobolectricTest`: 3/3 passed
  - `KasaMasterVerificationTest`: 5/5 passed (RBAC fail-closed rules, offline cached claims, USD/CDF supplier debt atomicity, refund double-penalty fix, seeded ledger liquidity)
  - `KasaOperationalMetricsTest`: 4/4 passed (hourly contribution margins, reconciliations, Kolwezi zones, work shifts)
  - `KasaRepairVerificationTest`: 5/5 passed (Room v5→v8 non-destructive migration, atomic installments/cancel+restock, lead deduplication/FX isolation, AI scanner extraction, all 9 PDF/CSV reports)

### 3.2 Build Artifacts (`compile_applet` & Gradle)
- `compile_applet`: **PASS**
- `gradle :app:assembleDebug --no-daemon`: **PASS** → `app/build/outputs/apk/debug/app-debug.apk` (`46M`)
- `gradle :app:assembleRelease --no-daemon`: **PASS** (R8 minify + `lintVitalRelease` passed) → `app/build/outputs/apk/release/app-release-unsigned.apk` (`21M`)
- `gradle :app:bundleRelease --no-daemon`: **PASS** → `app/build/outputs/bundle/release/app-release.aab` (`21M`)

### 3.3 Firestore Security Rules Emulator Test (`firebase emulators:exec --only firestore "node --test firestore.test.js"`)
- **Result:** **PASS** (exit code `0`, 2/2 subtests passed including `supplier_debts` owner/agent RBAC and unauthenticated denial).

---

## 4. Environment Blockers & Items Not Executable in Container
- **Physical Device / ADB / Instrumented Tests (`BLOCKED`):** No Android Emulator or ADB runtime exists in the server build container; biometric prompt hardware, CameraX live scan, SQLCipher runtime open on hardware, and APK install/launch require manual testing on a physical device.
- **Google Sign-In Certificate Fingerprint Alignment (`BLOCKED / ACTION REQUIRED`):** `debug.keystore` on disk (`8B:01:36:...`) differs from `99a8688882cb1179bf8388bb6a3b37ba17f35f8f` in `app/google-services.json`. Add the active signing SHA-1/SHA-256 (debug and final Play/upload release keystore) in Firebase Console → Project Settings → Android App before shipping Google Sign-In/App Check.
- **Release APK Signing (`BLOCKED`):** Release output is `app-release-unsigned.apk` and `app-release.aab`; final Google Play upload keystore credentials are intentionally external to the workspace.
- **Cloud Functions Local Build (`BLOCKED`):** `functions/node_modules` is absent in the workspace, so `tsc` could not run inside `functions/`.
- **Live Firebase Deployment & Git (`BLOCKED`):** No `.git` repository or Firebase CLI production deploy auth is initialized in the workspace.

