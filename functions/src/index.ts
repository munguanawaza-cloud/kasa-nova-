import * as functions from "firebase-functions";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";
import * as crypto from "crypto";

admin.initializeApp();
const FIRESTORE_DB_ID =
  process.env.FIRESTORE_DATABASE_ID ||
  "ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b";
const db = getFirestore(admin.app(), FIRESTORE_DB_ID);

const ENFORCE_APP_CHECK = process.env.ENFORCE_APP_CHECK === "true" || process.env.NODE_ENV === "production";

function verifyAppCheck(context: functions.https.CallableContext) {
  if (ENFORCE_APP_CHECK && !context.app) {
    throw new functions.https.HttpsError("failed-precondition", "App Check verification failed. Request not from authentic app.");
  }
}

// 5. setUserRole: caller must be owner, target shopId must equal caller's shopId
export const setUserRole = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth || context.auth.token.role !== "owner") {
    throw new functions.https.HttpsError("permission-denied", "Only shop owners can assign roles.");
  }

  const callerShopId = context.auth.token.shopId as string | undefined;
  const uid = typeof data?.uid === "string" ? data.uid.trim() : "";
  const shopId = typeof data?.shopId === "string" ? data.shopId.trim() : "";
  const role = typeof data?.role === "string" ? data.role.trim() : "";
  if (!uid || !shopId || (role !== "owner" && role !== "agent")) {
    throw new functions.https.HttpsError("invalid-argument", "Missing or invalid parameters.");
  }

  if (!callerShopId || callerShopId !== shopId) {
    throw new functions.https.HttpsError("permission-denied", "Owners can only assign roles within their own shop.");
  }

  if (uid === context.auth.uid && role !== "owner") {
    throw new functions.https.HttpsError("failed-precondition", "Owner cannot demote their own active session.");
  }

  try {
    await admin.auth().setCustomUserClaims(uid, { shopId, role });
  } catch (err: any) {
    if (err?.code === "auth/user-not-found") {
      throw new functions.https.HttpsError("not-found", "Target user UID not found in Firebase Auth.");
    }
    throw err;
  }

  const now = admin.firestore.FieldValue.serverTimestamp();
  await db.collection("shops").doc(shopId).collection("access_requests").doc(uid).set(
    {
      uid,
      shopId,
      status: "APPROVED",
      assignedRole: role,
      resolvedBy: context.auth.uid,
      resolvedAt: now,
      updatedAt: now,
      rejectionReason: admin.firestore.FieldValue.delete(),
    },
    { merge: true }
  );

  await db.collection("shops").doc(shopId).collection("audit_logs").doc().set({
    action: "CONFIRM_USER_ROLE",
    targetUid: uid,
    assignedRole: role,
    actorUid: context.auth.uid,
    timestamp: now,
  });

  return { success: true, message: `User ${uid} assigned to shop ${shopId} as ${role}` };
});

// 7. submitAccessRequest: authenticated pending user submits or updates join request in waiting list
export const submitAccessRequest = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const rawShopId = typeof data?.shopId === "string" ? data.shopId.trim() : "";
  if (!/^[A-Za-z0-9_-]{1,64}$/.test(rawShopId)) {
    throw new functions.https.HttpsError("invalid-argument", "Identifiant boutique (shopId) invalide.");
  }

  const fallbackName = typeof context.auth.token.name === "string" ? context.auth.token.name.trim() : "";
  const fullName = (typeof data?.fullName === "string" ? data.fullName.trim() : fallbackName).substring(0, 100);
  if (fullName.length < 2) {
    throw new functions.https.HttpsError("invalid-argument", "Nom complet requis (min. 2 caractères).");
  }

  const phone = (typeof data?.phone === "string" ? data.phone.trim() : "").substring(0, 40);
  const requestedRole = data?.requestedRole === "owner" ? "owner" : "agent";
  const note = (typeof data?.note === "string" ? data.note.trim() : "").substring(0, 200);
  const email = typeof context.auth.token.email === "string" ? context.auth.token.email : "";

  const reqRef = db.collection("shops").doc(rawShopId).collection("access_requests").doc(context.auth.uid);
  const existing = await reqRef.get();
  const now = admin.firestore.FieldValue.serverTimestamp();
  const existingCreatedAt = existing.exists ? existing.data()?.createdAt || now : now;

  await reqRef.set({
    uid: context.auth.uid,
    email,
    shopId: rawShopId,
    fullName,
    phone,
    requestedRole,
    note,
    status: "PENDING",
    createdAt: existingCreatedAt,
    updatedAt: now,
  });

  return {
    success: true,
    uid: context.auth.uid,
    shopId: rawShopId,
    status: "PENDING",
  };
});

// 8. resolveAccessRequest: shop owner approves (sets custom claims) or rejects a waiting list request
export const resolveAccessRequest = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const callerShopId = context.auth.token.shopId as string | undefined;
  const callerRole = context.auth.token.role as string | undefined;
  if (!callerShopId || callerRole !== "owner") {
    throw new functions.https.HttpsError("permission-denied", "Seul le propriétaire peut valider la liste d'attente.");
  }

  const requestedShopId = typeof data?.shopId === "string" ? data.shopId.trim() : callerShopId;
  if (requestedShopId !== callerShopId) {
    throw new functions.https.HttpsError("permission-denied", "Action refusée hors de votre boutique.");
  }

  const targetUid = typeof data?.targetUid === "string" ? data.targetUid.trim() : "";
  const decision = typeof data?.decision === "string" ? data.decision.trim().toUpperCase() : "";
  const assignedRole = data?.assignedRole === "owner" ? "owner" : "agent";
  const reason = (typeof data?.reason === "string" ? data.reason.trim() : "").substring(0, 200);

  if (!targetUid || targetUid.length > 128 || (decision !== "APPROVED" && decision !== "REJECTED")) {
    throw new functions.https.HttpsError("invalid-argument", "Paramètres de validation invalides.");
  }

  if (targetUid === context.auth.uid && (decision === "REJECTED" || assignedRole !== "owner")) {
    throw new functions.https.HttpsError("failed-precondition", "Impossible de révoquer votre propre accès propriétaire.");
  }

  const reqRef = db.collection("shops").doc(callerShopId).collection("access_requests").doc(targetUid);
  const now = admin.firestore.FieldValue.serverTimestamp();

  if (decision === "APPROVED") {
    try {
      await admin.auth().setCustomUserClaims(targetUid, {
        shopId: callerShopId,
        role: assignedRole,
      });
    } catch (err: any) {
      if (err?.code === "auth/user-not-found") {
        throw new functions.https.HttpsError("not-found", "Utilisateur introuvable dans Firebase Auth.");
      }
      throw err;
    }

    await reqRef.set(
      {
        uid: targetUid,
        shopId: callerShopId,
        status: "APPROVED",
        assignedRole,
        resolvedBy: context.auth.uid,
        resolvedAt: now,
        updatedAt: now,
        rejectionReason: admin.firestore.FieldValue.delete(),
      },
      { merge: true }
    );
  } else {
    await reqRef.set(
      {
        uid: targetUid,
        shopId: callerShopId,
        status: "REJECTED",
        rejectionReason: reason,
        resolvedBy: context.auth.uid,
        resolvedAt: now,
        updatedAt: now,
        assignedRole: admin.firestore.FieldValue.delete(),
      },
      { merge: true }
    );
  }

  await db.collection("shops").doc(callerShopId).collection("audit_logs").doc().set({
    action: "RESOLVE_ACCESS_REQUEST",
    targetUid,
    decision,
    assignedRole: decision === "APPROVED" ? assignedRole : "",
    reason,
    actorUid: context.auth.uid,
    timestamp: now,
  });

  return {
    success: true,
    targetUid,
    decision,
    assignedRole: decision === "APPROVED" ? assignedRole : null,
  };
});

// 4. createCashDrop
export const createCashDrop = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const shopId = context.auth.token.shopId;
  const role = context.auth.token.role;
  if (!shopId || (role !== "owner" && role !== "agent")) {
    throw new functions.https.HttpsError("permission-denied", "Authorized shop owner or agent role required.");
  }

  const { amount, currency, note } = data;
  if (!amount || typeof amount !== "number" || !isFinite(amount) || amount <= 0 || amount > 1000000) {
    throw new functions.https.HttpsError("invalid-argument", "Invalid amount specified.");
  }

  const validCurrency = ["USD", "CDF"].includes(currency) ? currency : "USD";
  const cleanNote = typeof note === "string" ? note.trim().substring(0, 200) : "";
  const agentName = context.auth.token.name || context.auth.token.email || "Agent Kolwezi";

  const plainOtp = crypto.randomInt(0, 1000000).toString().padStart(6, "0");
  const salt = crypto.randomBytes(16).toString("hex");
  const otpHash = crypto.createHmac("sha256", salt).update(plainOtp).digest("hex");
  const storedHash = `${salt}:${otpHash}`;

  const dropRef = db.collection("shops").doc(shopId).collection("cash_drops").doc();
  const secretRef = db.collection("shops").doc(shopId).collection("cash_drop_secrets").doc(dropRef.id);
  const now = admin.firestore.FieldValue.serverTimestamp();
  const expiresAt = new Date(Date.now() + 5 * 60 * 1000); // 5 minutes

  const dropData = {
    userId: context.auth.uid,
    amount,
    currency: validCurrency,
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

// 1 & 2. confirmCashDrop restructured: transaction returns result object without throwing inside; HttpsError thrown outside.
export const confirmCashDrop = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const shopId = context.auth.token.shopId;
  const role = context.auth.token.role;
  if (!shopId || role !== "owner") {
    throw new functions.https.HttpsError("permission-denied", "Only shop owners can confirm cash drops.");
  }

  const { dropId, enteredOtp } = data;
  if (!dropId || !enteredOtp || typeof enteredOtp !== "string") {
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

    const secret = secretDoc.data()!;
    const attempts = (drop.attempts || 0) + 1;

    // Lock after 5 failed attempts
    if (attempts > 5) {
      transaction.update(dropRef, { status: "locked", attempts, updatedAt: admin.firestore.FieldValue.serverTimestamp() });
      return { success: false, errorCode: "resource-exhausted", errorMessage: "Too many failed attempts. Drop locked." };
    }

    const expiresAtTimestamp = drop.expiresAt as admin.firestore.Timestamp;
    if (expiresAtTimestamp && expiresAtTimestamp.toMillis() < Date.now()) {
      transaction.update(dropRef, { status: "expired", attempts, updatedAt: admin.firestore.FieldValue.serverTimestamp() });
      return { success: false, errorCode: "deadline-exceeded", errorMessage: "OTP has expired." };
    }

    const storedHashStr = secret.otpHash as string;
    const [salt, originalHash] = storedHashStr.split(":");
    const candidateHash = crypto.createHmac("sha256", salt).update(enteredOtp.trim()).digest("hex");
    const originalBuf = Buffer.from(originalHash || "", "hex");
    const candidateBuf = Buffer.from(candidateHash, "hex");
    const isMatch = originalBuf.length > 0 && originalBuf.length === candidateBuf.length &&
      crypto.timingSafeEqual(originalBuf, candidateBuf);

    if (!isMatch) {
      transaction.update(dropRef, { attempts, updatedAt: admin.firestore.FieldValue.serverTimestamp() });
      return { success: false, errorCode: "invalid-argument", errorMessage: "INVALID_OTP" };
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

// 6. WhatsApp Business Platform (Meta Graph API) honest verification & dispatch
export const getWhatsAppBusinessStatus = functions.https.onCall(async (_data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const shopId = context.auth.token.shopId as string | undefined;
  const role = context.auth.token.role as string | undefined;
  if (!shopId || (role !== "owner" && role !== "agent")) {
    throw new functions.https.HttpsError("permission-denied", "Authorized shop owner or agent role required.");
  }

  const accessToken = (process.env.WHATSAPP_ACCESS_TOKEN || "").trim();
  const phoneNumberId = (process.env.WHATSAPP_PHONE_NUMBER_ID || "").trim();
  const wabaId = (process.env.WHATSAPP_WABA_ID || "").trim();

  if (!accessToken || !phoneNumberId || !wabaId) {
    return {
      accountConnected: false,
      authenticated: true,
      phoneNumberVerified: false,
      messagingPermissionActive: false,
      approvedTemplatesVerified: false,
      lastDeliveryVerified: false,
      businessDisplayPhone: "",
      statusDetail:
        "Non connecté : WHATSAPP_ACCESS_TOKEN, WHATSAPP_PHONE_NUMBER_ID ou WHATSAPP_WABA_ID non configurés côté Firebase Functions. Mode manuel WhatsApp actif.",
    };
  }

  try {
    const phoneResp = await fetch(
      `https://graph.facebook.com/v21.0/${encodeURIComponent(phoneNumberId)}?fields=display_phone_number,verified_name,code_verification_status`,
      {
        method: "GET",
        headers: {
          Authorization: `Bearer ${accessToken}`,
        },
      }
    );

    if (!phoneResp.ok) {
      const errBody = await phoneResp.text();
      return {
        accountConnected: false,
        authenticated: true,
        phoneNumberVerified: false,
        messagingPermissionActive: false,
        approvedTemplatesVerified: false,
        lastDeliveryVerified: false,
        businessDisplayPhone: "",
        statusDetail: `Échec vérification Meta Phone ID (${phoneResp.status}): ${errBody.substring(0, 140)}`,
      };
    }

    const phoneJson = (await phoneResp.json()) as {
      display_phone_number?: string;
      code_verification_status?: string;
    };
    const phoneVerified =
      Boolean(phoneJson.display_phone_number) &&
      (phoneJson.code_verification_status || "").toUpperCase() === "VERIFIED";

    const tplResp = await fetch(
      `https://graph.facebook.com/v21.0/${encodeURIComponent(wabaId)}/message_templates?name=kasa_installment_reminder_fr`,
      {
        method: "GET",
        headers: {
          Authorization: `Bearer ${accessToken}`,
        },
      }
    );

    let templatesVerified = false;
    let messagingPermissionActive = false;
    if (tplResp.ok) {
      messagingPermissionActive = true;
      const tplJson = (await tplResp.json()) as {
        data?: Array<{ name?: string; status?: string }>;
      };
      templatesVerified = (tplJson.data || []).some(
        (t) => (t.status || "").toUpperCase() === "APPROVED"
      );
    }

    const recentDeliveries = await db
      .collection("shops")
      .doc(shopId)
      .collection("installment_reminders")
      .where("status", "==", "SENT_API")
      .limit(1)
      .get();
    const lastDeliveryVerified =
      !recentDeliveries.empty &&
      Boolean(recentDeliveries.docs[0].data()?.providerMessageId);

    const ready = phoneVerified && messagingPermissionActive && templatesVerified;
    return {
      accountConnected: true,
      authenticated: true,
      phoneNumberVerified: phoneVerified,
      messagingPermissionActive,
      approvedTemplatesVerified: templatesVerified,
      lastDeliveryVerified,
      businessDisplayPhone: phoneJson.display_phone_number || "",
      statusDetail: ready
        ? `Connecté à WhatsApp Business API (${phoneJson.display_phone_number || phoneNumberId})`
        : "Compte connecté mais numéro vérifié ou modèle WhatsApp approuvé manquant. Mode manuel conservé.",
    };
  } catch (err: any) {
    return {
      accountConnected: false,
      authenticated: true,
      phoneNumberVerified: false,
      messagingPermissionActive: false,
      approvedTemplatesVerified: false,
      lastDeliveryVerified: false,
      businessDisplayPhone: "",
      statusDetail: `Erreur de vérification Graph API : ${(err?.message || "réseau").substring(0, 120)}`,
    };
  }
});

export const sendWhatsAppBusinessReminder = functions.https.onCall(async (data, context) => {
  verifyAppCheck(context);
  if (!context.auth) {
    throw new functions.https.HttpsError("unauthenticated", "Authentication required.");
  }

  const shopId = context.auth.token.shopId as string | undefined;
  const role = context.auth.token.role as string | undefined;
  if (!shopId || (role !== "owner" && role !== "agent")) {
    throw new functions.https.HttpsError("permission-denied", "Authorized shop owner or agent role required.");
  }

  const accessToken = (process.env.WHATSAPP_ACCESS_TOKEN || "").trim();
  const phoneNumberId = (process.env.WHATSAPP_PHONE_NUMBER_ID || "").trim();
  if (!accessToken || !phoneNumberId) {
    return {
      sent: false,
      incompleteIntegration: true,
      reason:
        "Intégration incomplète : identifiants WhatsApp Business Cloud API absents côté serveur. Utilisez l'envoi manuel.",
    };
  }

  const toPhone = typeof data?.toPhone === "string" ? data.toPhone.replace(/\D/g, "") : "";
  const messageFr = typeof data?.messageFr === "string" ? data.messageFr.trim() : "";
  const templateName = typeof data?.templateName === "string" ? data.templateName.trim() : "";
  const metadata = (data?.metadata && typeof data.metadata === "object") ? data.metadata : {};

  if (toPhone.length < 8 || !messageFr) {
    throw new functions.https.HttpsError("invalid-argument", "Numéro WhatsApp ou message français invalide.");
  }

  try {
    const graphResponse = await fetch(
      `https://graph.facebook.com/v21.0/${encodeURIComponent(phoneNumberId)}/messages`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          messaging_product: "whatsapp",
          recipient_type: "individual",
          to: toPhone,
          type: "text",
          text: {
            preview_url: false,
            body: messageFr.substring(0, 4096),
          },
        }),
      }
    );

    const responseJson = (await graphResponse.json()) as {
      messages?: Array<{ id?: string }>;
      error?: { message?: string };
    };
    const wamid = responseJson.messages?.[0]?.id || "";
    if (!graphResponse.ok || !wamid) {
      return {
        sent: false,
        incompleteIntegration: false,
        reason: responseJson.error?.message || `Échec Graph API HTTP ${graphResponse.status}`,
      };
    }

    await db.collection("shops").doc(shopId).collection("audit_logs").doc().set({
      action: "WHATSAPP_API_DISPATCH",
      actorUid: context.auth.uid,
      templateName,
      toPhoneSuffix: toPhone.slice(-4),
      providerMessageId: wamid,
      metadata,
      timestamp: admin.firestore.FieldValue.serverTimestamp(),
    });

    return {
      sent: true,
      providerMessageId: wamid,
    };
  } catch (err: any) {
    return {
      sent: false,
      incompleteIntegration: false,
      reason: err?.message || "Erreur réseau WhatsApp Business API",
    };
  }
});

