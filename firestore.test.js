const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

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

function buildStudioPresetPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Kiberpunk Kino MAX",
    subtitle: "Teal & Neon + Handheld",
    replaceMode: "AUTO",
    cameraFx: "HANDHELD",
    filmLut: "CYBERPUNK",
    voiceFx: "DEEP_BASS",
    arEffect: "NEON_AURA",
    templateMode: "REELS_9_16",
    motionBlurTrail: true,
    export1080p: false,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated user cannot read or write user profiles, presets, or trend templates", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("studio_presets").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("studio_presets")
      .doc("preset_1")
      .set(buildStudioPresetPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("trend_templates").where("visibility", "==", "PUBLIC").get()
  );
});

test("User profile create, partial update, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Azizbek Creator",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Partial update of displayName + updatedAt succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Azizbek MAX",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot read or write Alice's profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Shadow update with ghost field or future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Authenticated owner: valid studio_preset create, list, partial update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const presetRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("studio_presets")
    .doc("preset_alpha");

  await assertSucceeds(presetRef.set(buildStudioPresetPayload(ALICE_UID)));

  // User-scoped list query succeeds even without secondary where() filter
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("studio_presets")
      .get()
  );

  // Partial update preserves userId and createdAt
  await assertSucceeds(
    presetRef.update({
      title: "Yangi Crash Zoom Retsept",
      cameraFx: "CRASH_ZOOM",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Immutable createdAt tampering rejected
  await assertFails(
    presetRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Writing @DocumentId 'id' inside payload rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("studio_presets")
      .doc("preset_with_id")
      .set(buildStudioPresetPayload(ALICE_UID, { id: "preset_with_id" }))
  );

  // Invalid enum rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("studio_presets")
      .doc("preset_bad_enum")
      .set(buildStudioPresetPayload(ALICE_UID, { filmLut: "HACKED_LUT" }))
  );

  await assertSucceeds(presetRef.delete());
});

test("Cross-user isolation on studio_presets", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("studio_presets")
      .doc("bob_preset")
      .set(buildStudioPresetPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("studio_presets")
      .doc("bob_preset")
      .get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("studio_presets").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("studio_presets")
      .doc("alice_inject")
      .set(buildStudioPresetPayload(ALICE_UID))
  );
});

test("Trend templates: filtered PUBLIC read succeeds for signed-in user; unfiltered query and client writes fail", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("trend_templates").doc("trend_cyber_cinema").set({
      visibility: "PUBLIC",
      title: "Kiberpunk Kino",
      badge: "TREND #1",
      description: "Neon LUT + Handheld + Deep Bass",
      replaceMode: "AUTO",
      cameraFx: "HANDHELD",
      filmLut: "CYBERPUNK",
      voiceFx: "DEEP_BASS",
      arEffect: "NEON_AURA",
      templateMode: "REELS_9_16",
      motionBlurTrail: true,
      sortOrder: 1,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Filtered query aligned with rules succeeds
  await assertSucceeds(
    aliceDb.collection("trend_templates").where("visibility", "==", "PUBLIC").get()
  );

  // Unfiltered collection scan rejected
  await assertFails(aliceDb.collection("trend_templates").get());

  // Client writes to read-only catalog rejected
  await assertFails(
    aliceDb.collection("trend_templates").doc("fake_trend").set({
      visibility: "PUBLIC",
      title: "Fake",
      badge: "BAD",
      description: "Nope",
      replaceMode: "AUTO",
      cameraFx: "NONE",
      filmLut: "NONE",
      voiceFx: "NONE",
      arEffect: "NONE",
      templateMode: "REELS_9_16",
      motionBlurTrail: false,
      sortOrder: 99,
    })
  );
});
