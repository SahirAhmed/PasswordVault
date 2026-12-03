const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_vault_uid";
const BOB_UID = "bob_vault_uid";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validMetaPayload(uid, created, updated) {
  return {
    userId: uid,
    kdfSalt: "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
    kdfIterations: 310000,
    verifierCiphertext: "YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY=",
    verifierIv: "MTIzNDU2Nzg5MDEyMzQ1Ng==",
    schemaVersion: 1,
    createdAt: created,
    updatedAt: updated,
  };
}

function validItemPayload(uid, created, updated) {
  return {
    userId: uid,
    ciphertext: "ZW5jcnlwdGVkX2Flc18yNTZfZ2NtX2Jsb2JfZGF0YV8xMjM0NTY=",
    iv: "MTIzNDU2Nzg5MDEyMzQ1Ng==",
    matchTokens: ["token_hash_domain_1", "token_hash_brand_2"],
    schemaVersion: 1,
    deleted: false,
    clientUpdatedAtMs: Date.now(),
    createdAt: created,
    updatedAt: updated,
  };
}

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

test("Unauthenticated users cannot read or write vault_meta or vault_items", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("vault_meta").doc("profile").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_meta")
      .doc("profile")
      .set(validMetaPayload(ALICE_UID, past, past))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("vault_items").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_items")
      .doc("item-1")
      .set(validItemPayload(ALICE_UID, past, past))
  );
});

test("Owner can create, read, and update vault_meta profile with valid Kotlin payload", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const metaRef = aliceDb.collection("users").doc(ALICE_UID).collection("vault_meta").doc("profile");

  await assertSucceeds(metaRef.set(validMetaPayload(ALICE_UID, created, created)));
  await assertSucceeds(metaRef.get());

  // Valid partial update preserving userId and createdAt
  await assertSucceeds(
    metaRef.update({
      verifierCiphertext: "dXBkYXRlZF92ZXJpZmllcl9jaXBoZXJ0ZXh0XzEyMzQ1Ng==",
      verifierIv: "bmV3X2l2XzEyMzQ1Njc4OQ==",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject modifying immutable createdAt
  await assertFails(
    metaRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can create, list, update, soft-delete, and delete vault_items", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const itemsCol = aliceDb.collection("users").doc(ALICE_UID).collection("vault_items");

  // Empty subcollection list query succeeds (mirrors VaultRepository.observeCloudSync)
  await assertSucceeds(itemsCol.get());

  const itemRef = itemsCol.doc("cred-uuid-101");
  await assertSucceeds(itemRef.set(validItemPayload(ALICE_UID, created, created)));
  await assertSucceeds(itemsCol.get());

  // Partial encrypted blob update (mirrors VaultRepository.pushEntityToCloud)
  await assertSucceeds(
    itemRef.update({
      ciphertext: "bmV3X2VuY3J5cHRlZF9wYXlsb2FkX2Flc19nY21fMTIzNDU=",
      iv: "bmV3X25vbmNlXzEyMzQ1Njc4",
      matchTokens: ["updated_token_1"],
      schemaVersion: 1,
      deleted: false,
      clientUpdatedAtMs: Date.now(),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Soft-delete tombstone update (mirrors VaultRepository.deleteCredential)
  await assertSucceeds(
    itemRef.update({
      deleted: true,
      clientUpdatedAtMs: Date.now(),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(itemRef.delete());
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's encrypted vault", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_meta")
      .doc("profile")
      .set(validMetaPayload(ALICE_UID, created, created));
    await adminDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_items")
      .doc("alice-item-1")
      .set(validItemPayload(ALICE_UID, created, created));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("vault_meta").doc("profile").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("vault_items").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("vault_items").doc("alice-item-1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("vault_items").doc("alice-item-1").update({
      deleted: true,
      clientUpdatedAtMs: Date.now(),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Shadow fields, @DocumentId 'id' injection, future timestamps, and invalid KDF bounds are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const future = new Date(Date.now() + 60000);
  const itemsCol = aliceDb.collection("users").doc(ALICE_UID).collection("vault_items");

  // Reject ghost field / @DocumentId 'id' inside payload
  await assertFails(
    itemsCol.doc("shadow-1").set({
      ...validItemPayload(ALICE_UID, past, past),
      id: "shadow-1",
    })
  );
  await assertFails(
    itemsCol.doc("shadow-2").set({
      ...validItemPayload(ALICE_UID, past, past),
      isAdmin: true,
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    itemsCol.doc("future-1").set(validItemPayload(ALICE_UID, future, future))
  );

  // Reject weak KDF iterations below 100,000
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_meta")
      .doc("profile")
      .set({
        ...validMetaPayload(ALICE_UID, past, past),
        kdfIterations: 1000,
      })
  );
});

test("Support requests enforce owner-only isolation, strict schema, and immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 2000);
  const supportCol = aliceDb.collection("users").doc(ALICE_UID).collection("support_requests");

  await assertSucceeds(supportCol.get());

  const validSupport = {
    userId: ALICE_UID,
    appName: "Password Vault",
    category: "Bug Report",
    subject: "Autofill suggestion delay",
    message: "Autofill took a couple of seconds on Chrome.",
    contactName: "Alex",
    contactEmail: "alex@example.com",
    contactOther: "",
    status: "SENT",
    createdAt: past,
  };

  await assertSucceeds(supportCol.doc("req-1").set(validSupport));
  await assertSucceeds(supportCol.doc("req-1").get());

  // Cross-user denial
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("support_requests").doc("req-1").get()
  );

  // Immutable once submitted
  await assertFails(
    supportCol.doc("req-1").update({ subject: "Tampered" })
  );

  // Reject ghost field
  await assertFails(
    supportCol.doc("req-2").set({ ...validSupport, recipientEmail: "leak@example.com" })
  );
});

