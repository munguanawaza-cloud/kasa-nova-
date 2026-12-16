const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const http = require("node:http");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const SHOP_ID = "kasa_kolwezi_main";
const OTHER_SHOP_ID = "other_shop_99";
const OWNER_UID = "owner_hamada_01";
const AGENT_UID = "agent_kolwezi_02";
const OTHER_SHOP_OWNER_UID = "outsider_99";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

async function waitForEmulatorReady(host, port, timeoutMs = 15000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const ok = await new Promise((resolve) => {
      const req = http.get({ host, port, path: "/", timeout: 1000 }, (res) => {
        res.resume();
        resolve(res.statusCode >= 200 && res.statusCode < 500);
      });
      req.on("error", () => resolve(false));
      req.on("timeout", () => {
        req.destroy();
        resolve(false);
      });
    });
    if (ok) return;
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error(`Firestore emulator at ${host}:${port} not ready within ${timeoutMs}ms`);
}

before(async () => {
  await waitForEmulatorReady(emulatorHost, emulatorPort);
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
  // Warm up rules evaluation path via securityRulesDisabled probe
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("_warmup").doc("ping").set({ ts: Date.now() });
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot access any shop collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("customers").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("products").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("sales").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("cash_drops").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("audit_logs").get({ source: "server" }));
});

test("Owner and Agent isolation inside shops/{shopId} follows zero-trust RBAC rules", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, { shopId: SHOP_ID, role: "owner" }).firestore();
  const agentDb = testEnv.authenticatedContext(AGENT_UID, { shopId: SHOP_ID, role: "agent" }).firestore();
  const outsiderDb = testEnv.authenticatedContext(OTHER_SHOP_OWNER_UID, { shopId: OTHER_SHOP_ID, role: "owner" }).firestore();
  const now = new Date(Date.now() - 2000);

  // Owner can manage products; Agent cannot write products
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("products").doc("prod_1").set({
      userId: OWNER_UID,
      localId: 1,
      name: "Mixeur 2L",
      category: "Cuisine",
      costUsd: 25,
      costCdf: 70000,
      priceUsd: 40,
      priceCdf: 112000,
      stockQuantity: 10,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("products").doc("prod_2").set({
      userId: AGENT_UID,
      name: "Hacked Product",
    })
  );

  // Agent can create own sale and update paidAmount/remainingAmount only; cannot delete or forge userId
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("sales").doc("sale_agent_1").set({
      userId: AGENT_UID,
      localId: 1,
      amount: 80.0,
      currency: "USD",
      customerId: 1,
      productId: 1,
      customerName: "Depot Mwamba",
      productName: "Mixeur 2L",
      type: "INSTALLMENT",
      quantity: 2,
      totalPrice: 80.0,
      profitAmount: 30.0,
      paidAmount: 20.0,
      remainingAmount: 60.0,
      dayKey: "2026-12-04",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("sales").doc("sale_agent_1").update({
      paidAmount: 50.0,
      remainingAmount: 30.0,
      updatedAt: new Date(),
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("sales").doc("sale_agent_1").update({
      totalPrice: 10.0,
      updatedAt: new Date(),
    })
  );
  await assertFails(agentDb.collection("shops").doc(SHOP_ID).collection("sales").doc("sale_agent_1").delete());

  // Chat role spoofing, UID spoofing, missing claim, and extra fields strictly blocked
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_spoof").set({
      senderId: AGENT_UID,
      senderRole: "OWNER",
      senderName: "Fake Owner",
      text: "Bypass",
      createdAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_impersonate").set({
      senderId: OWNER_UID,
      senderRole: "AGENT",
      senderName: "Impersonated",
      text: "Wrong senderId",
      createdAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_extra_field").set({
      senderId: AGENT_UID,
      senderRole: "AGENT",
      senderName: "Agent Kolwezi",
      text: "Client ok",
      createdAt: now,
      isAdmin: true,
    })
  );
  const noClaimDb = testEnv.authenticatedContext("pending_user_1", {}).firestore();
  await assertFails(
    noClaimDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_no_claim").set({
      senderId: "pending_user_1",
      senderRole: "AGENT",
      senderName: "Pending User",
      text: "Should fail",
      createdAt: now,
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_valid").set({
      senderId: AGENT_UID,
      senderRole: "AGENT",
      senderName: "Agent Kolwezi",
      text: "Client ok",
      createdAt: now,
    })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_owner_valid").set({
      senderId: OWNER_UID,
      senderRole: "OWNER",
      senderName: "Patron Kolwezi",
      text: "Bien reçu",
      createdAt: now,
    })
  );

  // Client writes to cash_drops and cash_drop_secrets are always denied
  await assertFails(
    ownerDb.collection("shops").doc(SHOP_ID).collection("cash_drops").doc("drop_1").set({
      amount: 100,
      currency: "USD",
      status: "confirmed",
    })
  );
  await assertFails(
    ownerDb.collection("shops").doc(SHOP_ID).collection("cash_drop_secrets").doc("drop_1").get()
  );

  // Supplier debts: owner-only write, agent denied
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("supplier_debts").doc("sup_1").set({
      userId: OWNER_UID,
      localId: 1,
      supplierName: "Grossiste Lubumbashi",
      currency: "USD",
      totalAmount: 500.0,
      paidAmount: 0.0,
      remainingAmount: 500.0,
      status: "ACTIVE",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("supplier_debts").doc("sup_agent").set({
      userId: AGENT_UID,
      supplierName: "Unauthorized Supplier",
      currency: "USD",
      totalAmount: 100.0,
      status: "ACTIVE",
    })
  );

  // Work shifts, cash reconciliations, expenses & FX: owner reads all, agent scoped to own userId and cannot mutate reconciliation
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("work_shifts").doc("shift_agent_1").set({
      userId: AGENT_UID,
      localId: 1,
      dateKey: "2026-12-09",
      userName: "Agent Kolwezi",
      role: "agent",
      checkInMillis: 1733740000000,
      checkOutMillis: 0,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("cash_reconciliations").doc("recon_agent_1").set({
      userId: AGENT_UID,
      localId: 1,
      dateKey: "2026-12-09",
      expectedUsd: 100,
      actualUsd: 100,
      status: "MATCHED",
      updatedAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("cash_reconciliations").doc("recon_agent_1").update({
      actualUsd: 50,
    })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("expenses").doc("exp_owner_1").set({
      userId: OWNER_UID,
      amount: 25,
      currency: "USD",
      title: "Loyer",
      updatedAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("expenses").doc("exp_owner_1").get({ source: "server" })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("expenses").get({ source: "server" })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("currency_exchanges").doc("fx_agent_bad").set({
      userId: AGENT_UID,
      fromAmount: -10,
      fromCurrency: "USD",
      toCurrency: "CDF",
    })
  );
  await assertFails(
    ownerDb.collection("shops").doc(SHOP_ID).collection("audit_logs").doc("audit_1").set({
      action: "tamper",
    })
  );

  // Cross-shop access strictly denied
  await assertFails(outsiderDb.collection("shops").doc(SHOP_ID).collection("sales").get({ source: "server" }));
  await assertFails(outsiderDb.collection("shops").doc(SHOP_ID).collection("customers").get({ source: "server" }));
  await assertFails(outsiderDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").get({ source: "server" }));
  await assertFails(outsiderDb.collection("shops").doc(SHOP_ID).collection("vehicles").get({ source: "server" }));
});

test("GPS fleet tracking rules enforce employee consent, valid coordinates, and role isolation", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, { shopId: SHOP_ID, role: "owner" }).firestore();
  const agentDb = testEnv.authenticatedContext(AGENT_UID, { shopId: SHOP_ID, role: "agent" }).firestore();
  const otherAgentDb = testEnv.authenticatedContext("agent_other_03", { shopId: SHOP_ID, role: "agent" }).firestore();
  const now = new Date(Date.now() - 2000);

  // Public location exposure is strictly blocked
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("vehicles").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("gps_route_points").get({ source: "server" }));
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("customer_visits").get({ source: "server" }));

  // Fleet trip requires explicit consentAcceptedAtMillis > 0 and own userId
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").doc("trip_no_consent").set({
      userId: AGENT_UID,
      userName: "Agent Kolwezi",
      dayKey: "2026-12-10",
      startMillis: 1733800000000,
      status: "ACTIVE",
      consentAcceptedAtMillis: 0,
      updatedAt: now,
    })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").doc("trip_spoof").set({
      userId: "agent_other_03",
      userName: "Fake",
      dayKey: "2026-12-10",
      startMillis: 1733800000000,
      status: "ACTIVE",
      consentAcceptedAtMillis: 1733800000000,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").doc("trip_valid_1").set({
      userId: AGENT_UID,
      userName: "Agent Kolwezi",
      vehicleName: "Moto #1",
      dayKey: "2026-12-10",
      startMillis: 1733800000000,
      status: "ACTIVE",
      totalDistanceKm: 1.5,
      consentAcceptedAtMillis: 1733800000000,
      updatedAt: now,
    })
  );

  // Another agent cannot read agent 1's trip; owner CAN read all trips
  await assertFails(
    otherAgentDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").doc("trip_valid_1").get({ source: "server" })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("fleet_trips").get({ source: "server" })
  );

  // Route points enforce valid lat/lng bounds and uid ownership
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("gps_route_points").doc("pt_bad").set({
      userId: AGENT_UID,
      lat: 199.0,
      lng: 25.46,
      recordedAtMillis: 1733800010000,
      dayKey: "2026-12-10",
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("gps_route_points").doc("pt_good").set({
      userId: AGENT_UID,
      tripRemoteId: "trip_valid_1",
      lat: -10.7167,
      lng: 25.4667,
      recordedAtMillis: 1733800010000,
      dayKey: "2026-12-10",
    })
  );
  await assertFails(
    otherAgentDb.collection("shops").doc(SHOP_ID).collection("gps_route_points").doc("pt_good").get({ source: "server" })
  );

  // Customer visit check-in/check-out scoped to agent uid and visible to owner
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("customer_visits").doc("visit_1").set({
      userId: AGENT_UID,
      customerName: "Dépôt Mwamba",
      checkInLat: -10.7235,
      checkInLng: 25.4920,
      arrivalMillis: 1733800050000,
      outcome: "IN_PROGRESS",
      dayKey: "2026-12-10",
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("customer_visits").doc("visit_1").update({
      checkOutLat: -10.7236,
      checkOutLng: 25.4921,
      departureMillis: 1733800650000,
      outcome: "COLLECTION",
    })
  );
  await assertFails(
    otherAgentDb.collection("shops").doc(SHOP_ID).collection("customer_visits").doc("visit_1").get({ source: "server" })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("customer_visits").get({ source: "server" })
  );

  // Vehicles: owner manages all, agent can update own vehicle telemetry only (cannot hijack another driver's vehicle)
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("vehicles").doc("veh_1").set({
      name: "Moto Livraison #1",
      plateNumber: "LUALABA-01",
      driverUid: AGENT_UID,
      driverName: "Agent Kolwezi",
      status: "IDLE",
      lastLat: -10.7167,
      lastLng: 25.4667,
      speedKmh: 0.0,
    })
  );
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("vehicles").doc("veh_1").update({
      driverUid: AGENT_UID,
      status: "ON_TRIP",
      lastLat: -10.7200,
      lastLng: 25.4700,
      speedKmh: 28.0,
    })
  );
  await assertFails(
    otherAgentDb.collection("shops").doc(SHOP_ID).collection("vehicles").doc("veh_1").update({
      driverUid: "agent_other_03",
      status: "ON_TRIP",
      lastLat: -10.7200,
      lastLng: 25.4700,
    })
  );
});

test("installment_schedules & installment_reminders enforce linked invoice, non-deletion, and agent dueDate immutability", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, { shopId: SHOP_ID, role: "owner" }).firestore();
  const agentDb = testEnv.authenticatedContext(AGENT_UID, { shopId: SHOP_ID, role: "agent" }).firestore();
  const now = new Date(Date.now() - 1000);

  // Orphan schedule without saleId > 0 or customerId > 0 is strictly rejected
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("installment_schedules").doc("sch_orphan").set({
      userId: AGENT_UID,
      saleId: 0,
      customerId: 10,
      amountDue: 100,
      currency: "USD",
      dueDate: 1735689600000,
      originalDueDate: 1735689600000,
    })
  );

  // Valid invoice-linked schedule succeeds
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("installment_schedules").doc("sch_valid_1").set({
      userId: AGENT_UID,
      saleId: 42,
      customerId: 10,
      invoiceNumber: "#KN-42",
      installmentNumber: 1,
      dueDate: 1735689600000,
      originalDueDate: 1735689600000,
      amountDue: 100,
      amountPaid: 0,
      currency: "USD",
      status: "UPCOMING",
      paidAt: 0,
      updatedAtMillis: 1735600000000,
      updatedAt: now,
    })
  );

  // Agent can update payment progress (amountPaid/status/paidAt)
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("installment_schedules").doc("sch_valid_1").update({
      amountPaid: 50,
      status: "PARTIALLY_PAID",
      paidAt: 1735610000000,
      updatedAtMillis: 1735610000000,
      updatedAt: now,
    })
  );

  // Agent CANNOT tamper with dueDate or originalDueDate
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("installment_schedules").doc("sch_valid_1").update({
      dueDate: 1738368000000,
      updatedAt: now,
    })
  );

  // Owner CAN reschedule dueDate while preserving auditability
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("installment_schedules").doc("sch_valid_1").update({
      dueDate: 1738368000000,
      rescheduleReason: "Accord client",
      updatedAt: now,
    })
  );

  // Nobody (not even owner) can delete installment schedules from client
  await assertFails(
    ownerDb.collection("shops").doc(SHOP_ID).collection("installment_schedules").doc("sch_valid_1").delete()
  );

  // Reminder create succeeds with dedupKey and saleId > 0, cannot be deleted
  await assertSucceeds(
    agentDb.collection("shops").doc(SHOP_ID).collection("installment_reminders").doc("rem_1").set({
      userId: AGENT_UID,
      dedupKey: "42:1:D_MINUS_3:2026-12-16",
      saleId: 42,
      invoiceNumber: "#KN-42",
      scheduleId: 1,
      currency: "USD",
      status: "PENDING_MANUAL",
      updatedAt: now,
    })
  );
  await assertFails(
    ownerDb.collection("shops").doc(SHOP_ID).collection("installment_reminders").doc("rem_1").delete()
  );
});

test("access_requests waiting list allows self-submission as PENDING, blocks self-approval, and isolates queue to Owner", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const pendingUid = "pending_wait_01";
  const pendingDb = testEnv.authenticatedContext(pendingUid, { email: "nouveau@kasanova.cd" }).firestore();
  const otherPendingDb = testEnv.authenticatedContext("pending_wait_02", {}).firestore();
  const agentDb = testEnv.authenticatedContext(AGENT_UID, { shopId: SHOP_ID, role: "agent" }).firestore();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, { shopId: SHOP_ID, role: "owner" }).firestore();
  const outsiderOwnerDb = testEnv.authenticatedContext(OTHER_SHOP_OWNER_UID, { shopId: OTHER_SHOP_ID, role: "owner" }).firestore();
  const now = new Date(Date.now() - 1000);

  // Unauthenticated cannot read or write waiting list
  await assertFails(
    unauthDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).get({ source: "server" })
  );

  // Pending user CANNOT self-approve (status APPROVED or assignedRole forbidden)
  await assertFails(
    pendingDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).set({
      uid: pendingUid,
      shopId: SHOP_ID,
      fullName: "Jean Kabongo",
      requestedRole: "owner",
      status: "APPROVED",
      assignedRole: "owner",
      updatedAt: now,
    })
  );

  // Pending user CAN submit own PENDING request
  await assertSucceeds(
    pendingDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).set({
      uid: pendingUid,
      email: "nouveau@kasanova.cd",
      shopId: SHOP_ID,
      fullName: "Jean Kabongo",
      phone: "+243990112233",
      requestedRole: "agent",
      note: "Secteur Dilala",
      status: "PENDING",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Pending user can read own request, CANNOT read another pending user's request or list queue
  await assertSucceeds(
    pendingDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).get({ source: "server" })
  );
  await assertFails(
    otherPendingDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).get({ source: "server" })
  );
  await assertFails(
    pendingDb.collection("shops").doc(SHOP_ID).collection("access_requests").get({ source: "server" })
  );

  // Agent CANNOT list or approve waiting list requests
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("access_requests").get({ source: "server" })
  );
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).update({
      status: "APPROVED",
      assignedRole: "agent",
    })
  );

  // Outsider shop owner CANNOT read or modify another shop's waiting list
  await assertFails(
    outsiderOwnerDb.collection("shops").doc(SHOP_ID).collection("access_requests").get({ source: "server" })
  );

  // Shop Owner CAN list and update waiting list requests in own shop
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("access_requests").get({ source: "server" })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc(SHOP_ID).collection("access_requests").doc(pendingUid).update({
      status: "REJECTED",
      rejectionReason: "Numéro non vérifié",
      resolvedBy: OWNER_UID,
      updatedAt: now,
    })
  );
});



