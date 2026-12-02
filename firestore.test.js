const { test, before, after, beforeEach } = require('node:test');
const fs = require('node:fs');
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require('/usr/local/lib/node_modules/@firebase/rules-unit-testing');
const firebase = require('/usr/local/lib/node_modules/@firebase/rules-unit-testing/node_modules/firebase/compat/app');
require('/usr/local/lib/node_modules/@firebase/rules-unit-testing/node_modules/firebase/compat/firestore');

const PROJECT_ID = 'aria-rules-test';
let testEnv;
const serverTimestamp = () => firebase.firestore.FieldValue.serverTimestamp();

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync('firestore.rules', 'utf8'),
      host: '127.0.0.1',
      port: 8085
    }
  });
});

after(async () => {
  await testEnv?.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

function dbFor(uid) {
  const ctx = uid ? testEnv.authenticatedContext(uid) : testEnv.unauthenticatedContext();
  return ctx.firestore();
}

test('unauthenticated read/write is denied on user tree and unknown collections', async () => {
  const anonDb = dbFor(null);
  await assertFails(anonDb.doc('users/alice').get());
  await assertFails(anonDb.doc('users/alice').set({ userId: 'alice' }));
  await assertFails(anonDb.doc('unknown/doc1').set({ foo: 'bar' }));
});

test('owner can create and update their profile while cross-user access is denied', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');
  const profileRef = aliceDb.doc('users/alice');

  await assertSucceeds(profileRef.set({
    userId: 'alice',
    displayName: 'Alice',
    preferredLanguage: 'AUTO',
    timezoneId: 'Asia/Dhaka',
    ttsEnabled: true,
    autoSpeakVoice: false,
    speechRate: 0.95,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  await assertSucceeds(profileRef.get());
  await assertFails(bobDb.doc('users/alice').get());
  await assertFails(bobDb.doc('users/alice').update({
    displayName: 'Hacked',
    updatedAt: serverTimestamp()
  }));

  // Immutable userId / createdAt enforcement
  await assertFails(profileRef.update({
    userId: 'bob',
    updatedAt: serverTimestamp()
  }));
  await assertFails(profileRef.update({
    createdAt: new Date(0),
    updatedAt: serverTimestamp()
  }));

  await assertSucceeds(profileRef.update({
    displayName: 'Alice Rahman',
    updatedAt: serverTimestamp()
  }));
});

test('messages, memories, and decisions enforce owner-only access, valid enums, and immutable timestamps', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');

  const msgRef = aliceDb.doc('users/alice/messages/m1');
  await assertSucceeds(msgRef.set({
    userId: 'alice',
    role: 'USER',
    content: 'Hello Aria',
    languageTag: 'EN',
    greetingPeriod: 'NONE',
    status: 'SENT',
    sourcesJson: '[]',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  // Invalid role fails
  await assertFails(aliceDb.doc('users/alice/messages/m2').set({
    userId: 'alice',
    role: 'SYSTEM',
    content: 'Invalid',
    languageTag: 'EN',
    greetingPeriod: 'NONE',
    status: 'SENT',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  // Cross-user read/delete fails
  await assertFails(bobDb.doc('users/alice/messages/m1').get());
  await assertFails(bobDb.doc('users/alice/messages/m1').delete());

  // Memories CRUD
  const memRef = aliceDb.doc('users/alice/memories/mem1');
  await assertSucceeds(memRef.set({
    userId: 'alice',
    category: 'PREFERENCES',
    title: 'Language',
    content: 'Prefers Bengali replies in the morning',
    pinned: true,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(memRef.update({
    pinned: false,
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(memRef.delete());

  // Decision CRUD & score bounds
  const decRef = aliceDb.doc('users/alice/decisions/d1');
  await assertSucceeds(decRef.set({
    userId: 'alice',
    topic: 'Choose framework',
    verdict: 'YES',
    category: 'Engineering',
    score: 88,
    summary: 'Strong fit with native Kotlin stack',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
  await assertFails(aliceDb.doc('users/alice/decisions/d2').set({
    userId: 'alice',
    topic: 'Bad score',
    verdict: 'YES',
    category: 'Engineering',
    score: 150,
    summary: 'Out of bounds',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});
