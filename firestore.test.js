const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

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

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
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
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("customers").get());
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("products").get());
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("sales").get());
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("cash_drops").get());
  await assertFails(unauthDb.collection("shops").doc(SHOP_ID).collection("audit_logs").get());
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

  // Chat role spoofing blocked: agent cannot send senderRole = OWNER
  await assertFails(
    agentDb.collection("shops").doc(SHOP_ID).collection("chat_messages").doc("msg_spoof").set({
      senderId: AGENT_UID,
      senderRole: "OWNER",
      senderName: "Fake Owner",
      text: "Bypass",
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

  // Cross-shop access strictly denied
  await assertFails(outsiderDb.collection("shops").doc(SHOP_ID).collection("sales").get());
  await assertFails(outsiderDb.collection("shops").doc(SHOP_ID).collection("customers").get());
});
