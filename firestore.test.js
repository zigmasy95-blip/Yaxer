const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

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

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("chats").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("community_posts").where("visibility", "==", "COMMUNITY").get());
  await assertFails(unauthDb.collection("directory").where("discoverable", "==", true).get());
});

test("User profile enforces strict owner isolation, validation, and no ghost fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      coinBalance: 100,
      unlockedPacks: ["pack_classic"],
      unlockedFeatures: [],
      claimedTasksDate: "2026-11-26",
      claimedTaskIds: [],
      messagesSentToday: 0,
      communityPostsToday: 0,
      activeAccent: "EMERALD",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read or write Alice's private profile (PII protection)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ coinBalance: 9999, updatedAt: pastDate(500) }));

  // Alice can partially update her wallet
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      coinBalance: 125,
      claimedTaskIds: ["daily_login"],
      updatedAt: pastDate(500),
    })
  );

  // Reject ghost field & future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(200),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      coinBalance: 200,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Chats, group invites, and encrypted messages enforce membership and query alignment", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);

  // Alice creates a group chat + invite
  await assertSucceeds(
    aliceDb.collection("chats").doc("chat_grp_1").set({
      title: "مجموعة ياكسر",
      chatType: "GROUP",
      ownerId: ALICE_UID,
      memberUids: [ALICE_UID],
      inviteCode: "YK-GRP101",
      autoDeleteSeconds: 300,
      encryptionFingerprint: "SHA256-ABCD-1234",
      customPassphrase: false,
      lastMessagePreview: "تم إنشاء المجموعة",
      lastMessageSenderName: "Alice",
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("chat_invites").doc("YK-GRP101").set({
      chatId: "chat_grp_1",
      title: "مجموعة ياكسر",
      ownerId: ALICE_UID,
      active: true,
      createdAt: now,
    })
  );

  // Invite list queries must fail (anti-scraping)
  await assertFails(bobDb.collection("chat_invites").get());
  // Bob can get a specific invite by code
  await assertSucceeds(bobDb.collection("chat_invites").doc("YK-GRP101").get());

  // Unfiltered chat query fails; filtered memberUids query succeeds
  await assertFails(aliceDb.collection("chats").get());
  await assertSucceeds(aliceDb.collection("chats").where("memberUids", "array-contains", ALICE_UID).get());

  // Charlie (non-member) cannot read the chat or inject a message
  await assertFails(charlieDb.collection("chats").doc("chat_grp_1").get());
  await assertFails(
    charlieDb.collection("chats").doc("chat_grp_1").collection("messages").doc("msg_bad").set({
      chatId: "chat_grp_1",
      senderId: CHARLIE_UID,
      senderName: "Charlie",
      senderVip: false,
      memberUids: [ALICE_UID, CHARLIE_UID],
      messageType: "TEXT",
      encryptedPayload: "cipher",
      ivBase64: "iv12345678",
      createdAt: pastDate(1000),
    })
  );

  // Bob joins the group via valid invite
  await assertSucceeds(
    bobDb.collection("chats").doc("chat_grp_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(1000),
    })
  );

  // Alice sends an encrypted disappearing message
  await assertSucceeds(
    aliceDb.collection("chats").doc("chat_grp_1").collection("messages").doc("msg_1").set({
      chatId: "chat_grp_1",
      senderId: ALICE_UID,
      senderName: "Alice",
      senderVip: false,
      memberUids: [ALICE_UID, BOB_UID],
      messageType: "TEXT",
      encryptedPayload: "base64ciphertext==",
      ivBase64: "MTIzNDU2Nzg5MDEy",
      expiresAtMillis: Date.now() + 300000,
      createdAt: pastDate(500),
    })
  );

  // Bob queries messages with memberUids filter
  await assertSucceeds(
    bobDb.collection("chats").doc("chat_grp_1").collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );

  // Bob can delete an expired disappearing message, Charlie cannot
  await assertFails(charlieDb.collection("chats").doc("chat_grp_1").collection("messages").doc("msg_1").delete());
  await assertSucceeds(bobDb.collection("chats").doc("chat_grp_1").collection("messages").doc("msg_1").delete());
});

test("Community posts and encrypted cloud backups enforce rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate(2000);

  await assertSucceeds(
    aliceDb.collection("community_posts").doc("post_1").set({
      authorId: ALICE_UID,
      authorName: "Alice",
      authorVip: false,
      visibility: "COMMUNITY",
      content: "مرحبا بمجتمع ياكسر!",
      likesCount: 0,
      likedByUids: [],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Unfiltered list fails, filtered COMMUNITY query succeeds
  await assertFails(bobDb.collection("community_posts").get());
  await assertSucceeds(bobDb.collection("community_posts").where("visibility", "==", "COMMUNITY").get());

  // Bob can like Alice's post (only likesCount, likedByUids, updatedAt), cannot edit content
  await assertSucceeds(
    bobDb.collection("community_posts").doc("post_1").update({
      likesCount: 1,
      likedByUids: [BOB_UID],
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    bobDb.collection("community_posts").doc("post_1").update({
      content: "Hacked post",
      updatedAt: pastDate(500),
    })
  );

  // Alice creates encrypted backup, Bob cannot read or delete it
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("latest").set({
      userId: ALICE_UID,
      encryptedBlob: "encrypted_backup_payload",
      saltBase64: "c2FsdDEyMzQ1Njc4",
      ivBase64: "aXYxMjM0NTY3ODkw",
      messageCount: 12,
      chatCount: 3,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("latest").get());
});
