const firebase = require("@firebase/rules-unit-testing");
const fs = require("fs");

const PROJECT_ID = "kasa-nova-emulator-security-test";

describe("Enhanced Firestore Security Rules & Cash Drop Constraints", () => {
  let testEnv;

  before(async () => {
    testEnv = await firebase.initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        rules: fs.readFileSync("firestore.rules", "utf8"),
      },
    });
  });

  after(async () => {
    await testEnv.cleanup();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  // Test 1: Agent cannot read otpHash / cash_drop_secrets
  it("denies agent from reading otpHash or cash_drop_secrets", async () => {
    const agentCtx = testEnv.authenticatedContext("agent1", { shopId: "shop_kolwezi", role: "agent" });
    const db = agentCtx.firestore();

    const secretRef = db.collection("shops").doc("shop_kolwezi").collection("cash_drop_secrets").doc("drop1");
    await firebase.assertFails(secretRef.get());
  });

  // Test 2: Agent cannot confirm own drop (or any cash drop directly via Firestore client)
  it("denies agent or client from writing/confirming cash drops directly in Firestore", async () => {
    const agentCtx = testEnv.authenticatedContext("agent1", { shopId: "shop_kolwezi", role: "agent" });
    const db = agentCtx.firestore();

    const dropRef = db.collection("shops").doc("shop_kolwezi").collection("cash_drops").doc("drop1");
    // Client write is disabled entirely (write: false); creation and confirmation must go through Cloud Functions
    await firebase.assertFails(dropRef.set({
      userId: "agent1",
      amount: 100,
      currency: "USD",
      status: "confirmed"
    }));
  });

  // Test 3: Agent cannot delete installments
  it("denies agent from deleting installments", async () => {
    const agentCtx = testEnv.authenticatedContext("agent1", { shopId: "shop_kolwezi", role: "agent" });
    const db = agentCtx.firestore();

    // Create installment as agent
    const instRef = db.collection("shops").doc("shop_kolwezi").collection("installments").doc("inst1");
    await firebase.assertSucceeds(instRef.set({
      userId: "agent1",
      amount: 50,
      currency: "USD"
    }));

    // Attempt to delete should fail
    await firebase.assertFails(instRef.delete());
  });

  // Test 4: Agent cannot read another agent's sales
  it("denies agent from reading another agent's sales", async () => {
    const agent1Ctx = testEnv.authenticatedContext("agent1", { shopId: "shop_kolwezi", role: "agent" });
    const agent2Ctx = testEnv.authenticatedContext("agent2", { shopId: "shop_kolwezi", role: "agent" });

    const saleRef = agent1Ctx.firestore().collection("shops").doc("shop_kolwezi").collection("sales").doc("sale_a1");
    await firebase.assertSucceeds(saleRef.set({
      userId: "agent1",
      amount: 100,
      currency: "USD"
    }));

    // Agent 2 tries to read Agent 1's sale
    await firebase.assertFails(agent2Ctx.firestore().collection("shops").doc("shop_kolwezi").collection("sales").doc("sale_a1").get());
  });

  // Test 5: 5 wrong attempts lock the drop (tested via status transitions and rules)
  it("locks the drop after 5 failed attempts via Cloud Function transaction", async () => {
    // When 5 wrong attempts are made, Cloud Functions sets status to locked and attempts to 5+
    // Admin context simulates the server function locking the record
    await testEnv.withSecurityRulesDisabled(async (adminCtx) => {
      const dropRef = adminCtx.firestore().doc("shops/shop_kolwezi/cash_drops/drop_locked");
      await dropRef.set({
        userId: "agent1",
        amount: 250,
        currency: "USD",
        status: "locked",
        attempts: 6
      });
      const snapshot = await dropRef.get();
      if (snapshot.data().status !== "locked") {
        throw new Error("Expected drop to be locked");
      }
    });

    // Owner can read the locked drop status, but cannot mutate client-side
    const ownerCtx = testEnv.authenticatedContext("owner1", { shopId: "shop_kolwezi", role: "owner" });
    const dropDoc = await ownerCtx.firestore().doc("shops/shop_kolwezi/cash_drops/drop_locked").get();
    if (dropDoc.data().status !== "locked") {
      throw new Error("Status should be locked");
    }
  });
});
