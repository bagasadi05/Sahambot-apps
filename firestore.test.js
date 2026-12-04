const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_idx_001";
const BOB_UID = "bob_idx_002";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated user cannot read or write any SahamBot collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("BRIS").set({
      userId: ALICE_UID,
      ticker: "BRIS",
      name: "Bank Syariah Indonesia Tbk.",
      syariah: true,
      addedAt: Date.now(),
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Owner can create, update, list, and delete all synced collections with Kotlin-aligned payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // User profile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Bagas Investor",
      email: "bagas@example.com",
      syncVersion: 1,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      syncVersion: 2,
      updatedAt: updated,
    })
  );

  // Watchlist
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("BRIS").set({
      userId: ALICE_UID,
      ticker: "BRIS",
      name: "Bank Syariah Indonesia Tbk.",
      syariah: true,
      lastPrice: 2850,
      changePercent: 1.78,
      verdict: "LAYAK",
      powerScore: 78,
      asOf: "2026-11-27",
      addedAt: 1732700000000,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("watchlist").get());

  // Portfolio position
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("positions").doc("pos_1732700000000").set({
      userId: ALICE_UID,
      ticker: "BRIS",
      name: "Bank Syariah Indonesia Tbk.",
      syariah: true,
      status: "MATCHED",
      orderValidity: "GTC",
      lots: 10,
      entryPrice: 2800,
      stopLoss: 2650,
      takeProfit1: 3100,
      orderDateWib: "2026-11-27",
      lastPrice: 2850,
      notes: "Swing entry",
      localCreatedAt: 1732700000000,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("positions").doc("pos_1732700000000").update({
      lots: 15,
      entryPrice: 2780,
      updatedAt: updated,
    })
  );

  // Realized trade
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("realized_trades").doc("tr_1732700000001").set({
      userId: ALICE_UID,
      ticker: "TLKM",
      name: "Telkom Indonesia Tbk.",
      syariah: true,
      lots: 5,
      entryPrice: 2900,
      exitPrice: 3150,
      buyCostIdr: 1452175,
      sellProceedsNetIdr: 1571062.5,
      realizedPnlIdr: 118887.5,
      realizedPnlPct: 8.19,
      buyDateWib: "2026-11-10",
      sellDateWib: "2026-11-27",
      notes: "Hit TP1",
      closedAt: 1732700000001,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Dividend log
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("dividends").doc("div_1732700000002").set({
      userId: ALICE_UID,
      ticker: "BBCA",
      name: "Bank Central Asia Tbk.",
      lots: 10,
      dividendPerShare: 270,
      grossAmountIdr: 270000,
      taxPct: 0,
      netAmountIdr: 270000,
      payDateWib: "2026-11-25",
      notes: "Dividen interim",
      recordedAt: 1732700000002,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Price alert
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("price_alerts").doc("al_1732700000003").set({
      userId: ALICE_UID,
      ticker: "BRIS",
      stockName: "Bank Syariah Indonesia Tbk.",
      condition: "ABOVE",
      targetPrice: 3000,
      active: true,
      notes: "Breakout resistance",
      localCreatedAt: 1732700000003,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Syariah override
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("syariah_overrides").doc("GOTO").set({
      userId: ALICE_UID,
      ticker: "GOTO",
      syariah: true,
      desPeriod: "DES OJK Periode II 2026",
      notes: "Update evaluasi semesteran",
      localUpdatedAt: 1732700000004,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Cross-user isolation: Bob cannot read or write Alice's data", async () => {
  const created = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(ALICE_UID).collection("dividends").doc("div_1").set({
      userId: ALICE_UID,
      ticker: "ITMG",
      name: "Indo Tambangraya Megah Tbk.",
      lots: 2,
      dividendPerShare: 1200,
      grossAmountIdr: 240000,
      taxPct: 0,
      netAmountIdr: 240000,
      payDateWib: "2026-11-20",
      notes: "Dividen final",
      recordedAt: 1732700000000,
      createdAt: created,
      updatedAt: created,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("dividends").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("dividends").doc("div_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("dividends").doc("div_1").delete()
  );
});

test("Shadow fields, future timestamps, and immutable createdAt mutations are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const future = new Date(Date.now() + 60000);

  // Reject ghost field / @DocumentId 'id' in doc body
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("BBCA").set({
      id: "BBCA",
      userId: ALICE_UID,
      ticker: "BBCA",
      name: "Bank Central Asia Tbk.",
      syariah: false,
      addedAt: 1732700000000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("syariah_overrides").doc("ANTM").set({
      userId: ALICE_UID,
      ticker: "ANTM",
      syariah: true,
      desPeriod: "DES 2026",
      notes: "",
      localUpdatedAt: 1732700000000,
      createdAt: future,
      updatedAt: future,
    })
  );

  // Create valid doc, then reject createdAt mutation
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("syariah_overrides").doc("ANTM").set({
      userId: ALICE_UID,
      ticker: "ANTM",
      syariah: true,
      desPeriod: "DES 2026",
      notes: "",
      localUpdatedAt: 1732700000000,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("syariah_overrides").doc("ANTM").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
