const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_01";
const BOB_UID = "bob_uid_02";
const CHARLIE_UID = "charlie_uid_03";
const CIRCLE_ID = "circle_family_1";
const INVITE_CODE = "PLS84K";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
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

test("Unauthenticated access is denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("circles").get());
  await assertFails(unauthDb.collection("circle_invites").doc(INVITE_CODE).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      sharingEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("User profile: owner isolation, valid partial update, and shadow field rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      sharingEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Partial update allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      activeCircleId: CIRCLE_ID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read/write blocked
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Circle create, invite lookup, join flow, and non-member isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("circles").doc(CIRCLE_ID).set({
      ownerId: ALICE_UID,
      name: "Family Orbit",
      inviteCode: INVITE_CODE,
      memberUids: [ALICE_UID],
      keyFingerprint: "A1B2-C3D4",
      wrappedCircleKey: "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("circle_invites").doc(INVITE_CODE).set({
      circleId: CIRCLE_ID,
      circleName: "Family Orbit",
      ownerId: ALICE_UID,
      inviteCode: INVITE_CODE,
      wrappedCircleKey: "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
      keyFingerprint: "A1B2-C3D4",
      createdAt: past,
    })
  );

  // Invite listing must be blocked
  await assertFails(bobDb.collection("circle_invites").get());

  // Bob can read exact invite doc
  await assertSucceeds(bobDb.collection("circle_invites").doc(INVITE_CODE).get());

  // Unfiltered circles list query blocked
  await assertFails(aliceDb.collection("circles").get());

  // Non-member Charlie cannot read circle
  await assertFails(charlieDb.collection("circles").doc(CIRCLE_ID).get());

  // Bob joins circle via invite
  await assertSucceeds(
    bobDb.collection("circles").doc(CIRCLE_ID).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Filtered member list query succeeds for Alice and Bob
  await assertSucceeds(
    aliceDb.collection("circles").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    bobDb.collection("circles").where("memberUids", "array-contains", BOB_UID).get()
  );
});

test("Circle subcollections: members, zones, activity_logs, and E2EE messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("circles").doc(CIRCLE_ID).set({
      ownerId: ALICE_UID,
      name: "Family Orbit",
      inviteCode: INVITE_CODE,
      memberUids: [ALICE_UID, BOB_UID],
      keyFingerprint: "A1B2-C3D4",
      wrappedCircleKey: "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
      createdAt: past,
      updatedAt: past,
    });
  });

  // 1. Live member telemetry
  await assertSucceeds(
    aliceDb.collection("circles").doc(CIRCLE_ID).collection("members").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      latitude: 37.7749,
      longitude: -122.4194,
      speedMps: 1.4,
      accuracyMeters: 5.0,
      activityStatus: "WALKING",
      batteryLevel: 88,
      charging: false,
      sharingPaused: false,
      placeLabel: "Home",
      encryptedTelemetry: "ZW5jcnlwdGVkX3RlbGVtZXRyeQ==",
      telemetryIv: "aXZfMTIzNDU2Nzg=",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: past,
      updatedAt: past,
    })
  );

  // Bob cannot spoof Alice's location
  await assertFails(
    bobDb.collection("circles").doc(CIRCLE_ID).collection("members").doc(ALICE_UID).update({
      latitude: 0.0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Filtered member query succeeds for Bob; unfiltered fails
  await assertSucceeds(
    bobDb
      .collection("circles")
      .doc(CIRCLE_ID)
      .collection("members")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    bobDb.collection("circles").doc(CIRCLE_ID).collection("members").get()
  );

  // 2. Geofence zone
  await assertSucceeds(
    aliceDb.collection("circles").doc(CIRCLE_ID).collection("zones").doc("zone_home").set({
      circleId: CIRCLE_ID,
      creatorId: ALICE_UID,
      name: "Home Base",
      latitude: 37.7749,
      longitude: -122.4194,
      radiusMeters: 250.0,
      alertOnEnter: true,
      alertOnExit: true,
      colorHex: "#2DD4BF",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: past,
      updatedAt: past,
    })
  );

  // Out-of-bounds radius rejected
  await assertFails(
    aliceDb.collection("circles").doc(CIRCLE_ID).collection("zones").doc("zone_bad").set({
      circleId: CIRCLE_ID,
      creatorId: ALICE_UID,
      name: "Invalid",
      latitude: 37.7749,
      longitude: -122.4194,
      radiusMeters: 5.0,
      alertOnEnter: true,
      alertOnExit: true,
      colorHex: "#2DD4BF",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: past,
      updatedAt: past,
    })
  );

  // 3. E2EE activity log
  await assertSucceeds(
    aliceDb.collection("circles").doc(CIRCLE_ID).collection("activity_logs").doc("log_1").set({
      circleId: CIRCLE_ID,
      userId: ALICE_UID,
      memberName: "Alice",
      eventType: "ZONE_ENTER",
      activityStatus: "WALKING",
      encryptedPayload: "ZW5jcnlwdGVkX2xvZ19wYXlsb2Fk",
      iv: "aXZfMTIzNDU2Nzg=",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: past,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("circles").doc(CIRCLE_ID).collection("activity_logs").doc("log_future").set({
      circleId: CIRCLE_ID,
      userId: ALICE_UID,
      memberName: "Alice",
      eventType: "ZONE_ENTER",
      activityStatus: "WALKING",
      encryptedPayload: "ZW5jcnlwdGVkX2xvZ19wYXlsb2Fk",
      iv: "aXZfMTIzNDU2Nzg=",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // 4. E2EE message
  await assertSucceeds(
    bobDb.collection("circles").doc(CIRCLE_ID).collection("messages").doc("msg_1").set({
      circleId: CIRCLE_ID,
      senderId: BOB_UID,
      senderName: "Bob",
      encryptedBody: "ZW5jcnlwdGVkX2NoYXRfbWVzc2FnZQ==",
      iv: "aXZfMTIzNDU2Nzg=",
      keyFingerprint: "A1B2-C3D4",
      messageType: "CHECK_IN",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: past,
    })
  );

  // Charlie (non-member) cannot read direct doc, unfiltered list, cross-user query, or create messages
  await assertFails(
    charlieDb.collection("circles").doc(CIRCLE_ID).collection("messages").doc("msg_1").get()
  );
  await assertFails(
    charlieDb.collection("circles").doc(CIRCLE_ID).collection("messages").get()
  );
  await assertFails(
    charlieDb
      .collection("circles")
      .doc(CIRCLE_ID)
      .collection("messages")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(
    charlieDb.collection("circles").doc(CIRCLE_ID).collection("messages").doc("msg_2").set({
      circleId: CIRCLE_ID,
      senderId: CHARLIE_UID,
      senderName: "Charlie",
      encryptedBody: "ZW5jcnlwdGVkX2NoYXRfbWVzc2FnZQ==",
      iv: "aXZfMTIzNDU2Nzg=",
      keyFingerprint: "A1B2-C3D4",
      messageType: "TEXT",
      memberUids: [CHARLIE_UID],
      createdAt: past,
    })
  );
});
