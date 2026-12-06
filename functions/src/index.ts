import * as functions from "firebase-functions";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as crypto from "crypto";

admin.initializeApp();
// FIRESTORE_DATABASE_ID is an optional Firestore database name, not a Firebase
// project ID. Use the existing project's default database unless explicitly
// configured for a named database.
const db = process.env.FIRESTORE_DATABASE_ID
  ? getFirestore(admin.app(), process.env.FIRESTORE_DATABASE_ID)
  : getFirestore(admin.app());

const ENFORCE_APP_CHECK = process.env.ENFORCE_APP_CHECK === "true" || process.env.NODE_ENV === "production";

function verifyAppCheck(context: functions.https.CallableContext) {
  if (ENFORCE_APP_CHECK && !context.app) {
    throw new functions.https.HttpsError("failed-precondition", "App Check verification failed. Request not from authentic app.");
  }
}

// setUserRole: caller must be owner, target shopId must equal caller's shopId
export const setUserRole = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth || context.auth.token.role !== "owner") {
    throw new functions.https.HttpsError("permission-denied", "Only shop owners can assign roles.");
  }

  const callerShopId = context.auth.token.shopId;
  const { uid, shopId, role } = data;
  if (typeof uid !== "string" || !uid.trim() || typeof shopId !== "string" || !shopId.trim() ||
      (role !== "owner" && role !== "agent")) {
    throw new functions.https.HttpsError("invalid-argument", "Missing or invalid parameters.");
  }

  if (callerShopId !== shopId) {
    throw new functions.https.HttpsError("permission-denied", "Owners can only assign roles within their own shop.");
  }

  await admin.auth().setCustomUserClaims(uid, { shopId, role });
  return { success: true, message: `User ${uid} assigned to shop ${shopId} as ${role}` };
});

// createCashDrop
export const createCashDrop = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const shopId = context.auth.token.shopId;
  const role = context.auth.token.role;
  if (typeof shopId !== "string" || !shopId || (role !== "owner" && role !== "agent")) {
    throw new functions.https.HttpsError("permission-denied", "Authorized shop owner or agent role required.");
  }

  const { amount, currency, note } = data;
  if (typeof amount !== "number" || !Number.isFinite(amount) || amount <= 0 || amount > 1000000) {
    throw new functions.https.HttpsError("invalid-argument", "Invalid amount specified.");
  }
  if (currency !== "USD" && currency !== "CDF") {
    throw new functions.https.HttpsError("invalid-argument", "Currency must be USD or CDF.");
  }

  const cleanNote = typeof note === "string" ? note.trim().substring(0, 200) : "";
  const agentName = context.auth.token.name || context.auth.token.email || "Agent Kolwezi";

  const plainOtp = crypto.randomInt(0, 1000000).toString().padStart(6, "0");
  const salt = crypto.randomBytes(16).toString("hex");
  const otpHash = crypto.createHmac("sha256", salt).update(plainOtp).digest("hex");
  const storedHash = `${salt}:${otpHash}`;

  const dropRef = db.collection("shops").doc(shopId).collection("cash_drops").doc();
  const secretRef = db.collection("shops").doc(shopId).collection("cash_drop_secrets").doc(dropRef.id);
  const now = admin.firestore.FieldValue.serverTimestamp();
  const expiresAt = new Date(Date.now() + 5 * 60 * 1000);

  const dropData = {
    userId: context.auth.uid,
    amount,
    currency,
    status: "pending",
    attempts: 0,
    agentName,
    note: cleanNote,
    createdAt: now,
    expiresAt: admin.firestore.Timestamp.fromDate(expiresAt),
    updatedAt: now,
  };

  const secretData = {
    otpHash: storedHash,
    createdAt: now,
  };

  const batch = db.batch();
  batch.set(dropRef, dropData);
  batch.set(secretRef, secretData);
  await batch.commit();

  return {
    dropId: dropRef.id,
    plainOtp,
    expiresAt: expiresAt.toISOString(),
  };
});

// confirmCashDrop uses a transaction so concurrent attempts cannot bypass the lock.
export const confirmCashDrop = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const shopId = context.auth.token.shopId;
  const role = context.auth.token.role;
  if (typeof shopId !== "string" || !shopId || role !== "owner") {
    throw new functions.https.HttpsError("permission-denied", "Only shop owners can confirm cash drops.");
  }

  const { dropId, enteredOtp } = data;
  if (typeof dropId !== "string" || !dropId.trim() || typeof enteredOtp !== "string") {
    throw new functions.https.HttpsError("invalid-argument", "Missing dropId or enteredOtp.");
  }

  const dropRef = db.collection("shops").doc(shopId).collection("cash_drops").doc(dropId);
  const secretRef = db.collection("shops").doc(shopId).collection("cash_drop_secrets").doc(dropId);

  interface TxResult {
    success: boolean;
    errorCode?: string;
    errorMessage?: string;
  }

  const txResult: TxResult = await db.runTransaction(async (transaction) => {
    const dropDoc = await transaction.get(dropRef);
    if (!dropDoc.exists) {
      return { success: false, errorCode: "not-found", errorMessage: "Cash drop not found." };
    }

    const drop = dropDoc.data()!;
    if (drop.userId === context.auth!.uid) {
      return { success: false, errorCode: "permission-denied", errorMessage: "Owner cannot confirm their own cash drop." };
    }

    if (drop.status !== "pending") {
      return { success: false, errorCode: "failed-precondition", errorMessage: `Cash drop is not pending (status: ${drop.status}).` };
    }

    const secretDoc = await transaction.get(secretRef);
    if (!secretDoc.exists) {
      return { success: false, errorCode: "not-found", errorMessage: "Cash drop secret record not found." };
    }

    const attemptsSoFar = Number.isInteger(drop.attempts) && drop.attempts >= 0 ? drop.attempts : 0;
    if (attemptsSoFar >= 5) {
      transaction.update(dropRef, { status: "locked", updatedAt: admin.firestore.FieldValue.serverTimestamp() });
      return { success: false, errorCode: "resource-exhausted", errorMessage: "Too many failed attempts. Drop locked." };
    }

    const expiresAtTimestamp = drop.expiresAt as admin.firestore.Timestamp | undefined;
    if (!expiresAtTimestamp || expiresAtTimestamp.toMillis() <= Date.now()) {
      transaction.update(dropRef, { status: "expired", updatedAt: admin.firestore.FieldValue.serverTimestamp() });
      return { success: false, errorCode: "deadline-exceeded", errorMessage: "OTP has expired." };
    }

    const storedHashStr = secretDoc.get("otpHash");
    if (typeof storedHashStr !== "string") {
      return { success: false, errorCode: "failed-precondition", errorMessage: "Cash drop secret record is invalid." };
    }
    const [salt, originalHash] = storedHashStr.split(":");
    if (!salt || !/^[0-9a-f]{64}$/i.test(originalHash || "")) {
      return { success: false, errorCode: "failed-precondition", errorMessage: "Cash drop secret record is invalid." };
    }

    const entered = enteredOtp.trim();
    const candidateHash = crypto.createHmac("sha256", salt).update(entered).digest("hex");
    const originalBuf = Buffer.from(originalHash, "hex");
    const candidateBuf = Buffer.from(candidateHash, "hex");
    const isMatch = crypto.timingSafeEqual(originalBuf, candidateBuf);
    const attempts = attemptsSoFar + 1;

    if (!isMatch) {
      const locked = attempts >= 5;
      transaction.update(dropRef, {
        attempts,
        ...(locked ? { status: "locked" } : {}),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return locked
        ? { success: false, errorCode: "resource-exhausted", errorMessage: "Too many failed attempts. Drop locked." }
        : { success: false, errorCode: "invalid-argument", errorMessage: "INVALID_OTP" };
    }

    const now = admin.firestore.FieldValue.serverTimestamp();
    transaction.update(dropRef, {
      status: "confirmed",
      confirmedAt: now,
      attempts,
      updatedAt: now,
    });

    const auditRef = db.collection("shops").doc(shopId).collection("audit_logs").doc();
    transaction.set(auditRef, {
      action: "CONFIRM_CASH_DROP",
      dropId,
      confirmedBy: context.auth!.uid,
      agentUserId: drop.userId,
      amount: drop.amount,
      currency: drop.currency,
      timestamp: now,
    });

    return { success: true };
  });

  if (!txResult.success) {
    throw new functions.https.HttpsError(
      (txResult.errorCode as any) || "internal",
      txResult.errorMessage || "Operation failed."
    );
  }

  return { success: true, message: "Cash drop confirmed successfully." };
});
