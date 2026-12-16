# KASA NOVA — Money & Currency Migration Proposal

## 1. Executive Summary
- **Current Architecture:** Money (USD and CDF amounts, prices, payments, totals) is stored as `Double` (floating-point representation) across Room entities (`SaleEntity`, `PaymentEntity`, `ExpenseEntity`, `SupplierDebtEntity`, `InstallmentScheduleEntity`, etc.) and Firestore documents.
- **Problem:** Floating-point arithmetic introduces rounding inaccuracies (e.g., currency precision errors when computing USD / CDF conversions or installment splits).
- **Proposal (Long Minor Units / Cent/Centi representation):** Migrate monetary fields from floating-point `Double` to integer minor units (e.g., cents for USD, centimes for CDF) or `Long` representation.
- **Rule:** **Money is Double; do NOT migrate.** This document serves strictly as a formal engineering proposal (`docs/MONEY_MIGRATION.md`) for future planning.

---

## 2. Proposed Data Structure (Long Minor Units)
Instead of storing prices and amounts as `Double` (e.g., `40.00` USD, `112000.00` CDF):
- **USD:** Stored as integer cents (`Long`), where `$40.00` = `4000` cents.
- **CDF:** Stored as integer centimes (`Long`), where `112000.00` CDF = `11200000` centimes.

---

## 3. Step-by-Step Migration Plan
1. **Schema Version Bump:** Increment Room database version (`KasaDatabase`) by 1.
2. **Migration Callback (`Migration(N, N+1)`):**
   - Create temporary columns or new tables with `INTEGER` (`Long`) types for all monetary fields (`amount`, `totalPrice`, `paidAmount`, `remainingAmount`, `costUsd`, `priceUsd`, etc.).
   - Populate new columns by multiplying existing `Double` values by `100L` (`Math.round(value * 100)`).
   - Drop old floating-point columns and rename new columns.
3. **Firestore Schema Migration:**
   - Update Firestore security rules and blueprint entities to expect integer minor units.
   - Run a batch migration Cloud Function during maintenance window to multiply existing numeric fields by 100.
4. **App Logic Updates:**
   - Update UI formatters (`MoneyUtils.formatUsd()`, `MoneyUtils.formatCdf()`) to divide minor units by `100.0` when formatting for display.

---

## 4. Rollback Strategy
- **Pre-Migration Snapshot:** Take a full SQLCipher database backup (`DbSafety.createBackupCopy()`) and export Firestore collections.
- **In Case of Failure:**
  - Restore SQLite database from pre-migration backup file.
  - Revert Firestore data using backup restoration tools.
  - Fallback to previous APK version using floating-point `Double` representation.
