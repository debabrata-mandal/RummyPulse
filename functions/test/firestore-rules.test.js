"use strict";

// Integration tests for ../../firestore.rules. They need a running Firestore emulator and are
// skipped when FIRESTORE_EMULATOR_HOST is not set. Run them with `npm run test:rules`, or point
// FIRESTORE_EMULATOR_HOST at an emulator that is already running and use `npm test`.

const {describe, test, before, after, beforeEach} = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  deleteField,
  serverTimestamp,
  writeBatch,
  setLogLevel,
} = require("firebase/firestore");

// Denied writes are expected here; keep the SDK from logging each one as a warning.
setLogLevel("error");

const PROJECT_ID = "demo-rules-test";
const emulatorHost = process.env.FIRESTORE_EMULATOR_HOST;

const ALICE = "alice"; // creator of game g1
const BOB = "bob"; // active editor of game g1
const CAROL = "carol"; // approved viewer of g1
const ERIN = "erin"; // requested (not yet approved) viewer of g1
const DAVE = "dave"; // unrelated signed-in user
const ADMIN = "admin"; // appUser_v2 role admin_user

const GAME = "g1";
const PIN_GENERATION = 2;
const REVISION = 5;

function validGameData() {
  return {
    schemaVersion: 3,
    gamePointFactor: 1,
    boardAdjustmentPercent: 10,
    playersById: {p1: {displayName: "P1"}},
    playerOrder: ["p1"],
  };
}

function approval(gameId, userId, status) {
  return {gameId, userId, status, requestedAt: 1, lastUpdatedAt: 1};
}

function scoreEvent(overrides = {}) {
  return {
    operationId: "op1",
    gameId: GAME,
    schemaVersion: 1,
    editorUserId: BOB,
    editGeneration: PIN_GENERATION,
    scoresByPlayerId: {p1: 10},
    previousRevision: REVISION,
    committedRevision: REVISION + 1,
    ...overrides,
  };
}

function approvedGame(overrides = {}) {
  return {schemaVersion: 3, gamePointFactor: 1, boardAdjustmentPercent: 10, boardPoints: 80, ...overrides};
}

function gameDefaults(overrides = {}) {
  return {schemaVersion: 3, defaultGamePointFactor: 1, defaultBoardAdjustmentPercent: 10, ...overrides};
}

function report(overrides = {}) {
  return {schemaVersion: 3, gamePointFactorReports: [], ...overrides};
}

function playerStats(overrides = {}) {
  return {schemaVersion: 3, userId: ALICE, allTime: {games: 1}, months: {}, weeks: {}, updatedAt: 1, ...overrides};
}

describe("firestore.rules", {skip: !emulatorHost && "FIRESTORE_EMULATOR_HOST is not set"}, () => {
  let env;

  const db = (uid) => (uid ? env.authenticatedContext(uid).firestore() : env.unauthenticatedContext().firestore());
  const ref = (uid, docPath) => doc(db(uid), docPath);

  async function seed() {
    await env.withSecurityRulesDisabled(async (context) => {
      const fsdb = context.firestore();
      const batch = writeBatch(fsdb);
      const put = (docPath, data) => batch.set(doc(fsdb, docPath), data);
      put(`appUser_v2/${ADMIN}`, {role: "admin_user", hidden: false, profileVersion: 1});
      put(`appUser_v2/${ALICE}`, {role: "user", hidden: false, profileVersion: 1, displayName: "Alice", safePlayPolicyVersion: 1});
      put(`appUser_v2/${BOB}`, {role: "user", hidden: false, profileVersion: 1});
      put(`games_v2/${GAME}`, {creatorUserId: ALICE, activeEditorUserId: BOB, pinGeneration: PIN_GENERATION});
      put("games_v2/g-nopin", {creatorUserId: ALICE, activeEditorUserId: BOB});
      put("games_v2/g-empty", {creatorUserId: ALICE, activeEditorUserId: BOB, pinGeneration: PIN_GENERATION});
      put(`gameData_v2/${GAME}`, {data: validGameData(), editGeneration: PIN_GENERATION, revision: REVISION});
      put("gameData_v2/g-nopin", {data: validGameData(), editGeneration: 1});
      put(`gameViewApprovals_v2/${GAME}_${CAROL}`, approval(GAME, CAROL, "approved"));
      put(`gameViewApprovals_v2/${GAME}_${ERIN}`, approval(GAME, ERIN, "requested"));
      put(`gameScoreHistory_v2/${GAME}/rounds/r1/events/op0`, scoreEvent({operationId: "op0"}));
      put(`appUserIdentity_v1/${ALICE}`, {uid: ALICE});
      put("profileNameClaims_v1/alice", {userId: ALICE});
      put(`approvedGames_v2/${GAME}`, approvedGame());
      put("approvedGamesReport_v2/2026-12", report());
      put("gameDefaults_v2/defaults", gameDefaults());
      put(`playerStats_v2/${ALICE}`, playerStats());
      await batch.commit();
    });
  }

  before(async () => {
    env = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {rules: fs.readFileSync(path.join(__dirname, "..", "..", "firestore.rules"), "utf8")},
    });
  });

  after(async () => {
    if (env) {
      await env.clearFirestore();
      await env.cleanup();
    }
  });

  beforeEach(async () => {
    await env.clearFirestore();
    await seed();
  });

  describe("games_v2", () => {
    test("signed-in users can read games; signed-out users cannot", async () => {
      await assertSucceeds(getDoc(ref(DAVE, `games_v2/${GAME}`)));
      await assertFails(getDoc(ref(null, `games_v2/${GAME}`)));
    });

    test("a user can create a game they own", async () => {
      await assertSucceeds(setDoc(ref(DAVE, "games_v2/new"), {creatorUserId: DAVE, activeEditorUserId: DAVE}));
    });

    test("a game cannot be created for another creator or while signed out", async () => {
      await assertFails(setDoc(ref(DAVE, "games_v2/new"), {creatorUserId: ALICE}));
      await assertFails(setDoc(ref(null, "games_v2/new"), {creatorUserId: DAVE}));
    });

    test("a game cannot be created with stored identity names", async () => {
      for (const key of ["creatorName", "activeEditorName", "lastEditorName"]) {
        await assertFails(setDoc(ref(DAVE, "games_v2/new"), {creatorUserId: DAVE, [key]: "Dave"}));
      }
    });

    test("a game cannot be created with deprecated point keys", async () => {
      await assertFails(setDoc(ref(DAVE, "games_v2/new"), {creatorUserId: DAVE, pointValue: 1}));
      await assertFails(setDoc(ref(DAVE, "games_v2/new"), {creatorUserId: DAVE, gstPercent: 18}));
    });

    test("the creator can update a game", async () => {
      await assertSucceeds(updateDoc(ref(ALICE, `games_v2/${GAME}`), {gameName: "Friday"}));
    });

    test("updates cannot add identity names or deprecated point keys", async () => {
      await assertFails(updateDoc(ref(ALICE, `games_v2/${GAME}`), {lastEditorName: "Alice"}));
      await assertFails(updateDoc(ref(ALICE, `games_v2/${GAME}`), {netAmount: 10}));
    });

    test("signed-out users cannot update or delete games", async () => {
      await assertFails(updateDoc(ref(null, `games_v2/${GAME}`), {gameName: "x"}));
      await assertFails(deleteDoc(ref(null, `games_v2/${GAME}`)));
    });

    test("the creator can delete a game", async () => {
      await assertSucceeds(deleteDoc(ref(ALICE, `games_v2/${GAME}`)));
    });

    // Known gap (firestore.rules lines 148-151): any signed-in user may update or delete any game,
    // including activeEditorUserId and creatorUserId, which every other collection trusts.
    test("a stranger cannot claim the active editor seat", {todo: "rules allow any signed-in user to update games_v2"}, async () => {
      await assertFails(updateDoc(ref(DAVE, `games_v2/${GAME}`), {activeEditorUserId: DAVE}));
    });

    test("a stranger cannot take over game ownership", {todo: "rules allow any signed-in user to update games_v2"}, async () => {
      await assertFails(updateDoc(ref(DAVE, `games_v2/${GAME}`), {creatorUserId: DAVE}));
    });

    test("a stranger cannot delete someone else's game", {todo: "rules allow any signed-in user to delete games_v2"}, async () => {
      await assertFails(deleteDoc(ref(DAVE, `games_v2/${GAME}`)));
    });
  });

  describe("gameData_v2", () => {
    const gameDataPath = `gameData_v2/${GAME}`;

    test("admin, creator, active editor and approved viewer can read game data", async () => {
      for (const uid of [ADMIN, ALICE, BOB, CAROL]) {
        await assertSucceeds(getDoc(ref(uid, gameDataPath)));
      }
    });

    test("strangers, pending viewers and signed-out users cannot read game data", async () => {
      await assertFails(getDoc(ref(DAVE, gameDataPath)));
      await assertFails(getDoc(ref(ERIN, gameDataPath)));
      await assertFails(getDoc(ref(null, gameDataPath)));
    });

    test("creator, active editor and admin can create valid game data", async () => {
      for (const uid of [ALICE, BOB, ADMIN]) {
        await assertSucceeds(setDoc(ref(uid, "gameData_v2/g-empty"), {data: validGameData(), editGeneration: PIN_GENERATION}));
        await env.withSecurityRulesDisabled((context) => deleteDoc(doc(context.firestore(), "gameData_v2/g-empty")));
      }
    });

    test("game data may be created without an edit generation", async () => {
      await assertSucceeds(setDoc(ref(ALICE, "gameData_v2/g-empty"), {data: validGameData()}));
    });

    test("strangers and signed-out users cannot create game data", async () => {
      await assertFails(setDoc(ref(DAVE, "gameData_v2/g-empty"), {data: validGameData()}));
      await assertFails(setDoc(ref(null, "gameData_v2/g-empty"), {data: validGameData()}));
    });

    test("game data cannot be created with a stale edit generation", async () => {
      await assertFails(setDoc(ref(ALICE, "gameData_v2/g-empty"), {data: validGameData(), editGeneration: PIN_GENERATION - 1}));
    });

    test("game data must match schema version 3", async () => {
      const cases = [
        {...validGameData(), schemaVersion: 2},
        {...validGameData(), gamePointFactor: "1"},
        {...validGameData(), boardAdjustmentPercent: null},
        {...validGameData(), playersById: []},
        {...validGameData(), playerOrder: {}},
        {...validGameData(), gstPercent: 18},
        (({playerOrder, ...rest}) => rest)(validGameData()),
      ];
      for (const data of cases) {
        await assertFails(setDoc(ref(ALICE, "gameData_v2/g-empty"), {data}));
      }
    });

    test("the active editor can update with the current generation and next revision", async () => {
      await assertSucceeds(updateDoc(ref(BOB, gameDataPath), {"data.playerOrder": ["p1", "p2"], "data.playersById.p2": {displayName: "P2"}, "revision": REVISION + 1}));
    });

    test("the first revision of an unrevised document must be 1", async () => {
      await assertFails(updateDoc(ref(BOB, "gameData_v2/g-nopin"), {revision: 2}));
      await assertSucceeds(updateDoc(ref(BOB, "gameData_v2/g-nopin"), {revision: 1}));
    });

    test("editor updates must advance the revision by exactly one", async () => {
      await assertFails(updateDoc(ref(BOB, gameDataPath), {"data.gamePointFactor": 2}));
      await assertFails(updateDoc(ref(BOB, gameDataPath), {"data.gamePointFactor": 2, "revision": REVISION + 2}));
      await assertFails(updateDoc(ref(BOB, gameDataPath), {"data.gamePointFactor": 2, "revision": REVISION - 1}));
    });

    test("editor updates must carry the game's current pin generation", async () => {
      await assertFails(updateDoc(ref(BOB, gameDataPath), {editGeneration: PIN_GENERATION - 1, revision: REVISION + 1}));
      await assertFails(updateDoc(ref(BOB, gameDataPath), {editGeneration: deleteField(), revision: REVISION + 1}));
    });

    test("editor updates must keep a valid schema", async () => {
      await assertFails(updateDoc(ref(BOB, gameDataPath), {"data.schemaVersion": 2, "revision": REVISION + 1}));
      await assertFails(updateDoc(ref(BOB, gameDataPath), {"data.playersById": "none", "revision": REVISION + 1}));
      await assertFails(updateDoc(ref(BOB, gameDataPath), {"data.totalContribution": 5, "revision": REVISION + 1}));
    });

    test("creator, approved viewer, stranger and signed-out users cannot make editor updates", async () => {
      for (const uid of [ALICE, CAROL, DAVE, null]) {
        await assertFails(updateDoc(ref(uid, gameDataPath), {"data.gamePointFactor": 2, "revision": REVISION + 1}));
      }
    });

    test("an admin can update game metadata with the next revision", async () => {
      await assertSucceeds(updateDoc(ref(ADMIN, gameDataPath), {
        "data.gameStatus": "completed",
        "data.gamePointFactor": 2,
        "data.boardAdjustmentPercent": 5,
        "revision": REVISION + 1,
        "lastUpdated": serverTimestamp(),
      }));
    });

    test("an admin cannot change players or other fields through a metadata update", async () => {
      await assertFails(updateDoc(ref(ADMIN, gameDataPath), {"data.playerOrder": [], "revision": REVISION + 1}));
      await assertFails(updateDoc(ref(ADMIN, gameDataPath), {"data.gameStatus": "completed", "ownerNote": "x", "revision": REVISION + 1}));
      await assertFails(updateDoc(ref(ADMIN, gameDataPath), {"data.gameStatus": "completed", "revision": REVISION}));
      await assertFails(updateDoc(ref(ADMIN, gameDataPath), {"data.gameStatus": "completed", "revision": REVISION + 2}));
    });

    function transferBatch(uid, gameUpdate, dataUpdate) {
      const firestore = db(uid);
      const batch = writeBatch(firestore);
      batch.update(doc(firestore, `games_v2/${GAME}`), gameUpdate);
      batch.update(doc(firestore, gameDataPath), dataUpdate);
      return batch.commit();
    }

    test("the active editor can atomically hand over the edit generation", async () => {
      await assertSucceeds(transferBatch(BOB,
          {pinGeneration: PIN_GENERATION + 1, activeEditorUserId: deleteField()},
          {editGeneration: PIN_GENERATION + 1}));
    });

    test("an edit generation transfer must release the editor seat and bump the pin by one", async () => {
      await assertFails(transferBatch(BOB,
          {pinGeneration: PIN_GENERATION + 1},
          {editGeneration: PIN_GENERATION + 1}));
      await assertFails(transferBatch(BOB,
          {pinGeneration: PIN_GENERATION + 2, activeEditorUserId: deleteField()},
          {editGeneration: PIN_GENERATION + 2}));
    });

    test("an edit generation transfer cannot change anything else", async () => {
      await assertFails(transferBatch(BOB,
          {pinGeneration: PIN_GENERATION + 1, activeEditorUserId: deleteField()},
          {"editGeneration": PIN_GENERATION + 1, "data.gamePointFactor": 9}));
    });

    test("only the active editor can transfer the edit generation", async () => {
      for (const uid of [ALICE, DAVE]) {
        await assertFails(transferBatch(uid,
            {pinGeneration: PIN_GENERATION + 1, activeEditorUserId: deleteField()},
            {editGeneration: PIN_GENERATION + 1}));
      }
    });

    test("the creator and admin can delete game data", async () => {
      await assertSucceeds(deleteDoc(ref(ALICE, gameDataPath)));
      await seed();
      await assertSucceeds(deleteDoc(ref(ADMIN, gameDataPath)));
    });

    test("the active editor, strangers and signed-out users cannot delete game data", async () => {
      for (const uid of [BOB, DAVE, null]) {
        await assertFails(deleteDoc(ref(uid, gameDataPath)));
      }
    });
  });

  describe("gameScoreHistory_v2 events", () => {
    const existingEvent = `gameScoreHistory_v2/${GAME}/rounds/r1/events/op0`;

    function commitWithEvent(uid, event, eventId = event.operationId, revision = REVISION + 1) {
      const firestore = db(uid);
      const batch = writeBatch(firestore);
      batch.update(doc(firestore, `gameData_v2/${GAME}`), {revision});
      batch.set(doc(firestore, `gameScoreHistory_v2/${GAME}/rounds/r2/events/${eventId}`), event);
      return batch.commit();
    }

    test("admin, creator and active editor can read score history", async () => {
      for (const uid of [ADMIN, ALICE, BOB]) {
        await assertSucceeds(getDoc(ref(uid, existingEvent)));
      }
    });

    test("approved viewers, strangers and signed-out users cannot read score history", async () => {
      for (const uid of [CAROL, DAVE, null]) {
        await assertFails(getDoc(ref(uid, existingEvent)));
      }
    });

    test("the active editor can record an event with the revision it commits", async () => {
      await assertSucceeds(commitWithEvent(BOB, scoreEvent()));
    });

    test("events must be self-consistent with their path, editor and generation", async () => {
      await assertFails(commitWithEvent(BOB, scoreEvent(), "other-op"));
      await assertFails(commitWithEvent(BOB, scoreEvent({gameId: "g2"})));
      await assertFails(commitWithEvent(BOB, scoreEvent({schemaVersion: 2})));
      await assertFails(commitWithEvent(BOB, scoreEvent({editorUserId: ALICE})));
      await assertFails(commitWithEvent(BOB, scoreEvent({editGeneration: PIN_GENERATION - 1})));
      await assertFails(commitWithEvent(BOB, scoreEvent({scoresByPlayerId: [10]})));
    });

    test("events must describe the revision committed to game data", async () => {
      await assertFails(commitWithEvent(BOB, scoreEvent({previousRevision: REVISION - 1})));
      await assertFails(commitWithEvent(BOB, scoreEvent({previousRevision: REVISION + 1, committedRevision: REVISION + 2})));
      await assertFails(setDoc(ref(BOB, `gameScoreHistory_v2/${GAME}/rounds/r2/events/op1`), scoreEvent()));
    });

    test("only the active editor can record events", async () => {
      const event = scoreEvent({editorUserId: ALICE, previousRevision: REVISION - 1, committedRevision: REVISION});
      await assertFails(setDoc(ref(ALICE, `gameScoreHistory_v2/${GAME}/rounds/r2/events/op1`), event));
      await assertFails(setDoc(ref(null, `gameScoreHistory_v2/${GAME}/rounds/r2/events/op1`), event));
    });

    test("events are immutable", async () => {
      for (const uid of [ADMIN, ALICE, BOB]) {
        await assertFails(updateDoc(ref(uid, existingEvent), {scoresByPlayerId: {p1: 0}}));
      }
    });

    test("only an admin can delete events", async () => {
      for (const uid of [ALICE, BOB, DAVE, null]) {
        await assertFails(deleteDoc(ref(uid, existingEvent)));
      }
      await assertSucceeds(deleteDoc(ref(ADMIN, existingEvent)));
    });
  });

  describe("gameViewApprovals_v2", () => {
    const carolApproval = `gameViewApprovals_v2/${GAME}_${CAROL}`;
    const erinApproval = `gameViewApprovals_v2/${GAME}_${ERIN}`;

    test("the requester, admin and active editor can read an approval", async () => {
      for (const uid of [CAROL, ADMIN, BOB]) {
        await assertSucceeds(getDoc(ref(uid, carolApproval)));
      }
    });

    test("the creator who is not the active editor, strangers and signed-out users cannot read an approval", async () => {
      for (const uid of [ALICE, DAVE, null]) {
        await assertFails(getDoc(ref(uid, carolApproval)));
      }
    });

    test("a signed-in user can probe an approval that does not exist", async () => {
      await assertSucceeds(getDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_${DAVE}`)));
    });

    test("a user can request view access for themselves", async () => {
      await assertSucceeds(setDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_${DAVE}`), approval(GAME, DAVE, "requested")));
    });

    test("a user cannot approve themselves or request on behalf of someone else", async () => {
      await assertFails(setDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_${DAVE}`), approval(GAME, DAVE, "approved")));
      await assertFails(setDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_${ALICE}`), approval(GAME, ALICE, "requested")));
    });

    test("approval requests must use the gameId_userId document id and allowed keys", async () => {
      await assertFails(setDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_x`), approval(GAME, DAVE, "requested")));
      await assertFails(setDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_${DAVE}`), {...approval(GAME, DAVE, "requested"), note: "hi"}));
      await assertFails(setDoc(ref(null, `gameViewApprovals_v2/${GAME}_${DAVE}`), approval(GAME, DAVE, "requested")));
    });

    test("creator, active editor and admin can grant approval directly", async () => {
      for (const uid of [ALICE, BOB, ADMIN]) {
        await assertSucceeds(setDoc(ref(uid, `gameViewApprovals_v2/${GAME}_${DAVE}`), approval(GAME, DAVE, "approved")));
        await env.withSecurityRulesDisabled((context) => deleteDoc(doc(context.firestore(), `gameViewApprovals_v2/${GAME}_${DAVE}`)));
      }
    });

    test("managers can only create approved records for other users", async () => {
      await assertFails(setDoc(ref(ALICE, `gameViewApprovals_v2/${GAME}_${DAVE}`), approval(GAME, DAVE, "requested")));
      await assertFails(setDoc(ref(BOB, `gameViewApprovals_v2/${GAME}_${DAVE}`), approval(GAME, DAVE, "denied")));
    });

    test("the active editor and admin can approve a pending request", async () => {
      await assertSucceeds(updateDoc(ref(BOB, erinApproval), {status: "approved", lastUpdatedAt: 2}));
      await assertSucceeds(updateDoc(ref(ADMIN, erinApproval), {status: "requested", lastUpdatedAt: 3}));
    });

    test("the requester, creator, strangers and signed-out users cannot change an approval", async () => {
      for (const uid of [ERIN, ALICE, DAVE, null]) {
        await assertFails(updateDoc(ref(uid, erinApproval), {status: "approved"}));
      }
    });

    test("an approval update cannot retarget the game or user, or add keys", async () => {
      await assertFails(updateDoc(ref(BOB, erinApproval), {userId: DAVE}));
      await assertFails(updateDoc(ref(BOB, erinApproval), {gameId: "g2"}));
      await assertFails(updateDoc(ref(BOB, erinApproval), {status: "approved", note: "x"}));
    });

    test("the requester, active editor and admin can delete an approval", async () => {
      await assertSucceeds(deleteDoc(ref(CAROL, carolApproval)));
      await seed();
      await assertSucceeds(deleteDoc(ref(BOB, carolApproval)));
      await seed();
      await assertSucceeds(deleteDoc(ref(ADMIN, carolApproval)));
    });

    test("a signed-in user can revoke an approval that does not exist", async () => {
      await assertSucceeds(deleteDoc(ref(DAVE, `gameViewApprovals_v2/${GAME}_${DAVE}`)));
    });

    test("the creator who is not the active editor, strangers and signed-out users cannot delete an approval", async () => {
      for (const uid of [ALICE, DAVE, null]) {
        await assertFails(deleteDoc(ref(uid, carolApproval)));
      }
    });
  });

  describe("approvedGames_v2", () => {
    const approvedPath = `approvedGames_v2/${GAME}`;

    test("signed-in users can read; signed-out users cannot", async () => {
      await assertSucceeds(getDoc(ref(DAVE, approvedPath)));
      await assertFails(getDoc(ref(null, approvedPath)));
    });

    test("valid approved games can be created and updated", async () => {
      await assertSucceeds(setDoc(ref(BOB, "approvedGames_v2/g2"), approvedGame()));
      await assertSucceeds(setDoc(ref(BOB, approvedPath), approvedGame({boardPoints: 90})));
    });

    test("approved games must match schema version 3 without deprecated keys", async () => {
      const cases = [
        approvedGame({schemaVersion: 2}),
        approvedGame({gamePointFactor: "1"}),
        approvedGame({boardAdjustmentPercent: null}),
        approvedGame({boardPoints: "80"}),
        approvedGame({grossAmount: 100}),
        (({boardPoints, ...rest}) => rest)(approvedGame()),
      ];
      for (const data of cases) {
        await assertFails(setDoc(ref(BOB, approvedPath), data));
      }
    });

    test("signed-out users cannot write or delete approved games", async () => {
      await assertFails(setDoc(ref(null, approvedPath), approvedGame()));
      await assertFails(deleteDoc(ref(null, approvedPath)));
    });

    test("signed-in users can delete approved games", async () => {
      await assertSucceeds(deleteDoc(ref(BOB, approvedPath)));
    });
  });

  describe("appUser_v2", () => {
    const alicePath = `appUser_v2/${ALICE}`;

    test("signed-in users can read profiles; signed-out users cannot", async () => {
      await assertSucceeds(getDoc(ref(DAVE, alicePath)));
      await assertFails(getDoc(ref(null, alicePath)));
    });

    test("profiles cannot be created by clients, even for yourself or by an admin", async () => {
      await assertFails(setDoc(ref(DAVE, `appUser_v2/${DAVE}`), {role: "user"}));
      await assertFails(setDoc(ref(ADMIN, `appUser_v2/${DAVE}`), {role: "user"}));
    });

    test("a user can record their own safe-play acceptance", async () => {
      await assertSucceeds(updateDoc(ref(ALICE, alicePath), {safePlayPolicyVersion: 2, safePlayAcceptedAt: serverTimestamp()}));
    });

    test("a user cannot change their own role, visibility, version or name", async () => {
      await assertFails(updateDoc(ref(ALICE, alicePath), {role: "admin_user"}));
      await assertFails(updateDoc(ref(ALICE, alicePath), {hidden: true}));
      await assertFails(updateDoc(ref(ALICE, alicePath), {profileVersion: Date.now()}));
      await assertFails(updateDoc(ref(ALICE, alicePath), {displayName: "Mallory"}));
      await assertFails(updateDoc(ref(ALICE, alicePath), {safePlayPolicyVersion: 2, displayName: "Mallory"}));
    });

    test("users cannot update someone else's profile", async () => {
      await assertFails(updateDoc(ref(BOB, alicePath), {safePlayPolicyVersion: 2}));
      await assertFails(updateDoc(ref(BOB, alicePath), {role: "admin_user"}));
      await assertFails(updateDoc(ref(null, alicePath), {safePlayPolicyVersion: 2}));
    });

    test("an admin can change role and visibility with a current profile version", async () => {
      await assertSucceeds(updateDoc(ref(ADMIN, alicePath), {role: "admin_user", hidden: true}));
      await assertSucceeds(updateDoc(ref(ADMIN, alicePath), {hidden: false, profileVersion: Date.now()}));
    });

    test("an admin cannot set an implausible profile version", async () => {
      await assertFails(updateDoc(ref(ADMIN, alicePath), {hidden: true, profileVersion: Date.now() + 10 * 60 * 1000}));
      await assertFails(updateDoc(ref(ADMIN, alicePath), {hidden: true, profileVersion: Date.now() - 10 * 60 * 1000}));
      await assertFails(updateDoc(ref(ADMIN, alicePath), {hidden: true, profileVersion: String(Date.now())}));
    });

    test("an admin cannot change other profile fields", async () => {
      await assertFails(updateDoc(ref(ADMIN, alicePath), {displayName: "Renamed"}));
      await assertFails(updateDoc(ref(ADMIN, alicePath), {safePlayPolicyVersion: 2}));
    });

    test("profiles cannot be deleted by clients", async () => {
      for (const uid of [ALICE, ADMIN]) {
        await assertFails(deleteDoc(ref(uid, alicePath)));
      }
    });
  });

  describe("appUserIdentity_v1", () => {
    const identityPath = `appUserIdentity_v1/${ALICE}`;

    test("only admins can read identities", async () => {
      await assertSucceeds(getDoc(ref(ADMIN, identityPath)));
      for (const uid of [ALICE, DAVE, null]) {
        await assertFails(getDoc(ref(uid, identityPath)));
      }
    });

    test("no client can write identities", async () => {
      for (const uid of [ALICE, ADMIN]) {
        await assertFails(setDoc(ref(uid, identityPath), {uid: ALICE}));
        await assertFails(deleteDoc(ref(uid, identityPath)));
      }
    });
  });

  describe("profileNameClaims_v1", () => {
    test("no client can read or write name claims", async () => {
      for (const uid of [ALICE, ADMIN]) {
        await assertFails(getDoc(ref(uid, "profileNameClaims_v1/alice")));
        await assertFails(setDoc(ref(uid, "profileNameClaims_v1/mallory"), {userId: uid}));
        await assertFails(deleteDoc(ref(uid, "profileNameClaims_v1/alice")));
      }
    });
  });

  describe("gameDefaults_v2", () => {
    const defaultsPath = "gameDefaults_v2/defaults";

    test("signed-in users can read defaults; signed-out users cannot", async () => {
      await assertSucceeds(getDoc(ref(DAVE, defaultsPath)));
      await assertFails(getDoc(ref(null, defaultsPath)));
    });

    test("valid defaults can be written", async () => {
      await assertSucceeds(setDoc(ref(DAVE, "gameDefaults_v2/other"), gameDefaults()));
      await assertSucceeds(setDoc(ref(DAVE, defaultsPath), gameDefaults({defaultGamePointFactor: 2})));
    });

    test("defaults must match schema version 3 without deprecated keys", async () => {
      const cases = [
        gameDefaults({schemaVersion: 2}),
        gameDefaults({defaultGamePointFactor: "1"}),
        gameDefaults({defaultBoardAdjustmentPercent: null}),
        gameDefaults({defaultGstPercent: 18}),
      ];
      for (const data of cases) {
        await assertFails(setDoc(ref(DAVE, defaultsPath), data));
      }
      await assertFails(setDoc(ref(null, defaultsPath), gameDefaults()));
    });

    test("defaults cannot be deleted", async () => {
      await assertFails(deleteDoc(ref(ADMIN, defaultsPath)));
      await assertFails(deleteDoc(ref(DAVE, defaultsPath)));
    });
  });

  describe("approvedGamesReport_v2", () => {
    const reportPath = "approvedGamesReport_v2/2026-12";

    test("signed-in users can read reports; signed-out users cannot", async () => {
      await assertSucceeds(getDoc(ref(DAVE, reportPath)));
      await assertFails(getDoc(ref(null, reportPath)));
    });

    test("valid reports can be written", async () => {
      await assertSucceeds(setDoc(ref(DAVE, "approvedGamesReport_v2/2027-01"), report()));
      await assertSucceeds(setDoc(ref(DAVE, reportPath), report({gamePointFactorReports: [{factor: 1}]})));
    });

    test("reports must match schema version 3 without deprecated keys", async () => {
      const cases = [
        report({schemaVersion: 2}),
        report({gamePointFactorReports: {}}),
        report({pointValueReports: []}),
      ];
      for (const data of cases) {
        await assertFails(setDoc(ref(DAVE, reportPath), data));
      }
      await assertFails(setDoc(ref(null, reportPath), report()));
    });

    test("signed-in users can delete reports; signed-out users cannot", async () => {
      await assertFails(deleteDoc(ref(null, reportPath)));
      await assertSucceeds(deleteDoc(ref(DAVE, reportPath)));
    });
  });

  describe("playerStats_v2", () => {
    const statsPath = `playerStats_v2/${ALICE}`;

    test("signed-in users can read stats; signed-out users cannot", async () => {
      await assertSucceeds(getDoc(ref(DAVE, statsPath)));
      await assertFails(getDoc(ref(null, statsPath)));
    });

    test("valid stats can be written", async () => {
      await assertSucceeds(setDoc(ref(BOB, `playerStats_v2/${BOB}`), playerStats({userId: BOB})));
      await assertSucceeds(setDoc(ref(BOB, statsPath), playerStats({allTime: {games: 2}})));
    });

    test("stats must match schema version 3 with only known keys", async () => {
      const cases = [
        playerStats({schemaVersion: 2}),
        playerStats({role: "admin_user"}),
        playerStats({totalGstCollected: 1}),
        playerStats({allTime: {games: 1, netAmount: 10}}),
        (({allTime, ...rest}) => rest)(playerStats()),
      ];
      for (const data of cases) {
        await assertFails(setDoc(ref(BOB, statsPath), data));
      }
      await assertFails(setDoc(ref(null, statsPath), playerStats()));
    });

    test("signed-in users can delete stats; signed-out users cannot", async () => {
      await assertFails(deleteDoc(ref(null, statsPath)));
      await assertSucceeds(deleteDoc(ref(BOB, statsPath)));
    });
  });

  describe("unmatched paths", () => {
    test("collections without rules are closed", async () => {
      await assertFails(getDoc(ref(ADMIN, "functionQuotas_v2/alice")));
      await assertFails(setDoc(ref(ADMIN, "functionQuotas_v2/alice"), {count: 0}));
      await assertFails(setDoc(ref(ADMIN, `games_v2/${GAME}/notes/n1`), {text: "x"}));
    });
  });
});
