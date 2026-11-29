const admin = require("firebase-admin");

// Bootstrap script to set the first shop owner custom claims.
// Run once locally via Node: node scripts/set-first-owner.js <UID> <SHOP_ID>
async function run() {
  const args = process.argv.slice(2);
  if (args.length < 2) {
    console.error("Usage: node scripts/set-first-owner.js <UID> <SHOP_ID>");
    process.exit(1);
  }

  const uid = args[0];
  const shopId = args[1];

  admin.initializeApp();

  try {
    await admin.auth().setCustomUserClaims(uid, { shopId, role: "owner" });
    console.log(`Successfully set user ${uid} as owner of shop ${shopId}.`);
    process.exit(0);
  } catch (err) {
    console.error("Failed to set owner claims:", err);
    process.exit(1);
  }
}

run();
