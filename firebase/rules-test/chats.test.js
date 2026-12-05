// Checks the private chat rules in ../firestore.rules on the Firestore emulator. Run with `npm test`.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import { semesterEnd } from './semester.js';

// When the semester today is in ends, which is when a group kept today becomes read-only.
const SEMESTER_END = semesterEnd();
const MINUTE = 60 * 1000;

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-reconvene',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});

after(() => env.cleanup());

// maya hosts g1, ana and ben are in, cal is invited. dan is in no group.
beforeEach(async () => {
  await env.clearFirestore();
  await seed('groups/g1', group());
});

function group(overrides = {}) {
  return {
    name: 'Algorithms review',
    course: 'CS 330',
    fromPodId: 'g1',
    hostUid: 'maya',
    keptByUid: 'maya',
    members: { maya: 'Maya', ana: 'Ana', ben: 'Ben' },
    invited: { cal: 'Cal' },
    access: ['ana', 'ben', 'cal', 'maya'],
    handover: null,
    archivesAt: SEMESTER_END,
    disbanded: false,
    ...overrides,
  };
}

// A signed-in, verified BU user.
const as = (uid) =>
  env.authenticatedContext(uid, { email: `${uid}@bu.edu`, email_verified: true }).firestore();

async function seed(path, data) {
  await env.withSecurityRulesDisabled((context) => setDoc(doc(context.firestore(), path), data));
}

const NAMES = { maya: 'Maya', ana: 'Ana', ben: 'Ben', cal: 'Cal', dan: 'Dan' };

// What the app writes to start a chat (PrivateChat.toNewFirestoreChat).
function chat(uid, other, overrides = {}) {
  const access = [uid, other].sort();
  return {
    groupId: 'g1',
    people: { [uid]: NAMES[uid], [other]: NAMES[other] },
    access,
    startedBy: uid,
    answered: false,
    ended: false,
    expiresAt: SEMESTER_END,
    lastMessageAt: serverTimestamp(),
    lastMessageBy: uid,
    ...overrides,
  };
}

// What the app writes for a message (toNewFirestoreChatMessage).
function message(uid, overrides = {}) {
  return {
    authorUid: uid,
    authorName: NAMES[uid],
    text: 'Want to compare notes?',
    sentAt: serverTimestamp(),
    expiresAt: SEMESTER_END,
    ...overrides,
  };
}

// The chat and its first message in one write, the way the app starts a chat.
function start(uid, other, { chatOverrides = {}, messageOverrides = {}, id } = {}) {
  const data = chat(uid, other, chatOverrides);
  const chatId = id ?? `${data.groupId}_${data.access[0]}_${data.access[1]}`;
  const db = as(uid);
  const batch = writeBatch(db);
  batch.set(doc(db, `chats/${chatId}`), data);
  batch.set(doc(db, `chats/${chatId}/messages/first`), message(uid, messageOverrides));
  return batch.commit();
}

// A message and the stamp it puts on the chat, the way the app sends one.
function send(uid, messageId, { stamp, messageOverrides = {}, chatId = 'g1_ana_ben' } = {}) {
  const db = as(uid);
  const batch = writeBatch(db);
  batch.set(doc(db, `chats/${chatId}/messages/${messageId}`), message(uid, messageOverrides));
  if (stamp !== null) {
    batch.update(doc(db, `chats/${chatId}`), stamp ?? { lastMessageAt: serverTimestamp(), lastMessageBy: uid });
  }
  return batch.commit();
}

// ana started a chat with ben and wrote "first".
async function seedChat(overrides = {}) {
  await seed('chats/g1_ana_ben', {
    ...chat('ana', 'ben'),
    lastMessageAt: Timestamp.now(),
    ...overrides,
  });
  await seed('chats/g1_ana_ben/messages/first', { ...message('ana'), sentAt: Timestamp.now() });
}

describe('starting a private chat', () => {
  test('a member starts one with another member, with their first message', async () => {
    await assertSucceeds(start('ana', 'ben'));
    await assertSucceeds(start('maya', 'ana'));
  });

  test('not with someone invited, a stranger or themselves', async () => {
    await assertFails(start('ana', 'cal'));
    await assertFails(start('cal', 'ana'));
    await assertFails(start('dan', 'ana'));
    await assertFails(start('ana', 'ana', { chatOverrides: { access: ['ana', 'ana'], people: { ana: 'Ana' } } }));
  });

  test('not once the group is disbanded or read-only', async () => {
    await seed('groups/g1', group({ disbanded: true }));
    await assertFails(start('ana', 'ben'));
    await seed('groups/g1', group({ archivesAt: Timestamp.fromMillis(Date.now() - MINUTE) }));
    await assertFails(start('ana', 'ben', { chatOverrides: { expiresAt: Timestamp.fromMillis(Date.now() - MINUTE) } }));
  });

  test('its id, names, expiry and stamp must be the ones the rules expect', async () => {
    await assertFails(start('ana', 'ben', { id: 'g1_ben_ana' }));
    await assertFails(start('ana', 'ben', { chatOverrides: { people: { ana: 'Ana', ben: 'Benjamin' } } }));
    await assertFails(start('ana', 'ben', { chatOverrides: { expiresAt: Timestamp.fromMillis(SEMESTER_END.toMillis() + MINUTE) } }));
    await assertFails(start('ana', 'ben', { chatOverrides: { lastMessageAt: Timestamp.now() } }));
    await assertFails(start('ana', 'ben', { chatOverrides: { answered: true } }));
    await assertFails(start('ana', 'ben', { chatOverrides: { startedBy: 'ben' } }));
    await assertFails(start('ana', 'ben', { chatOverrides: { ended: true } }));
    await assertFails(start('ana', 'ben', { chatOverrides: { pinned: true } }));
  });

  test('not if either has blocked the other', async () => {
    await seed('users/ben/blocked/ana', { name: 'Ana', blockedAt: Timestamp.now() });
    await assertFails(start('ana', 'ben'));
    await env.clearFirestore();
    await seed('groups/g1', group());
    await seed('users/ana/blocked/ben', { name: 'Ben', blockedAt: Timestamp.now() });
    await assertFails(start('ana', 'ben'));
  });

  test('only once for the same two people in a group', async () => {
    await assertSucceeds(start('ana', 'ben'));
    await assertFails(start('ben', 'ana'));
    await assertFails(start('ana', 'ben'));
  });
});

describe('sending in a private chat', () => {
  test('whoever started it waits for an answer, then both write freely', async () => {
    await seedChat();
    await assertFails(send('ana', 'm2'));
    await assertSucceeds(send('ben', 'm3', { stamp: { lastMessageAt: serverTimestamp(), lastMessageBy: 'ben', answered: true } }));
    await assertSucceeds(send('ana', 'm4'));
    await assertSucceeds(send('ben', 'm5'));
  });

  test('the first answer marks the chat answered, and every message stamps it', async () => {
    await seedChat();
    await assertFails(send('ben', 'm3', { stamp: null }));
    await assertFails(send('ben', 'm3', { stamp: { lastMessageAt: serverTimestamp(), lastMessageBy: 'ben' } }));
    await assertFails(send('ben', 'm3', { stamp: { lastMessageAt: Timestamp.now(), lastMessageBy: 'ben', answered: true } }));
    await assertFails(send('ben', 'm3', { stamp: { lastMessageAt: serverTimestamp(), lastMessageBy: 'ana', answered: true } }));
  });

  test('as themselves, with text of 1 to 500 characters, the server\'s time and the chat\'s expiry', async () => {
    await seedChat({ answered: true });
    await assertSucceeds(send('ana', 'ok', { messageOverrides: { text: 'x'.repeat(500) } }));
    await assertFails(send('ana', 'm1', { messageOverrides: { authorName: 'Anna' } }));
    await assertFails(send('ana', 'm2', { messageOverrides: { authorUid: 'ben' } }));
    await assertFails(send('ana', 'm3', { messageOverrides: { text: '   ' } }));
    await assertFails(send('ana', 'm4', { messageOverrides: { text: 'x'.repeat(501) } }));
    await assertFails(send('ana', 'm5', { messageOverrides: { sentAt: Timestamp.now() } }));
    await assertFails(send('ana', 'm6', { messageOverrides: { expiresAt: Timestamp.fromMillis(SEMESTER_END.toMillis() + MINUTE) } }));
    await assertFails(send('ana', 'm7', { messageOverrides: { image: 'x' } }));
  });

  test('nobody else writes in it', async () => {
    await seedChat({ answered: true });
    await assertFails(send('maya', 'm1'));
    await assertFails(send('dan', 'm2'));
  });

  test('not once someone left, the group closed, the chat ended or either blocked the other', async () => {
    await seedChat({ answered: true });
    await seed('groups/g1', group({ members: { maya: 'Maya', ana: 'Ana' }, access: ['ana', 'cal', 'maya'] }));
    await assertFails(send('ana', 'm1'));

    await seed('groups/g1', group({ disbanded: true }));
    await assertFails(send('ana', 'm2'));

    await seed('groups/g1', group());
    await seedChat({ answered: true, ended: true });
    await assertFails(send('ana', 'm3'));

    await seedChat({ answered: true });
    await seed('users/ben/blocked/ana', { name: 'Ana', blockedAt: Timestamp.now() });
    await assertFails(send('ana', 'm4'));
  });

  test('messages are never changed', async () => {
    await seedChat({ answered: true });
    await assertFails(updateDoc(doc(as('ana'), 'chats/g1_ana_ben/messages/first'), { text: 'Never mind' }));
  });
});

describe('reading, ending and deleting a private chat', () => {
  test('only the two people read it', async () => {
    await seedChat();
    await assertSucceeds(getDoc(doc(as('ben'), 'chats/g1_ana_ben')));
    await assertSucceeds(getDocs(collection(as('ben'), 'chats/g1_ana_ben/messages')));
    await assertSucceeds(getDocs(query(collection(as('ana'), 'chats'), where('access', 'array-contains', 'ana'))));
    await assertFails(getDoc(doc(as('maya'), 'chats/g1_ana_ben')));
    await assertFails(getDocs(collection(as('maya'), 'chats/g1_ana_ben/messages')));
    await assertFails(getDocs(collection(as('maya'), 'chats')));
  });

  test('either ends it, once, and it can\'t be started again', async () => {
    await seedChat();
    await assertFails(updateDoc(doc(as('maya'), 'chats/g1_ana_ben'), { ended: true }));
    await assertSucceeds(updateDoc(doc(as('ben'), 'chats/g1_ana_ben'), { ended: true }));
    await assertFails(updateDoc(doc(as('ana'), 'chats/g1_ana_ben'), { ended: true }));
    await assertFails(start('ana', 'ben'));
    await assertFails(start('ben', 'ana'));
  });

  test('ending changes nothing else, and the chat is never deleted', async () => {
    await seedChat();
    await assertFails(updateDoc(doc(as('ben'), 'chats/g1_ana_ben'), { ended: true, answered: true }));
    await assertFails(deleteDoc(doc(as('ben'), 'chats/g1_ana_ben')));
  });

  test('its messages are deleted only once it is gone, and only by the two people', async () => {
    await seedChat();
    await assertFails(deleteDoc(doc(as('ana'), 'chats/g1_ana_ben/messages/first')));

    await seedChat({ ended: true });
    await assertFails(deleteDoc(doc(as('maya'), 'chats/g1_ana_ben/messages/first')));
    await assertSucceeds(deleteDoc(doc(as('ben'), 'chats/g1_ana_ben/messages/first')));

    await seedChat();
    await seed('groups/g1', group({ members: { maya: 'Maya', ana: 'Ana' }, access: ['ana', 'cal', 'maya'] }));
    await assertSucceeds(deleteDoc(doc(as('ana'), 'chats/g1_ana_ben/messages/first')));
  });
});

describe('reporting a private message', () => {
  const report = (uid, overrides = {}) => ({
    chatId: 'g1_ana_ben',
    messageId: 'first',
    reporterUid: uid,
    targetUid: 'ana',
    text: 'Want to compare notes?',
    reason: 'HARASSMENT',
    createdAt: serverTimestamp(),
    ...overrides,
  });
  const file = (uid, data, id = `${data.messageId}_${uid}`) => setDoc(doc(as(uid), `reports/${id}`), data);

  test('the other person reports it, keeping its text', async () => {
    await seedChat();
    await assertSucceeds(file('ben', report('ben')));
  });

  test('not with different text, their own message, or from outside the chat', async () => {
    await seedChat();
    await assertFails(file('ben', report('ben', { text: 'Something worse' })));
    await assertFails(file('ana', report('ana')));
    await assertFails(file('maya', report('maya')));
  });

  test('only with a known reason, the server\'s time and no extra fields', async () => {
    await seedChat();
    await assertFails(file('ben', report('ben', { reason: 'BORING' })));
    await assertFails(file('ben', report('ben', { createdAt: Timestamp.now() })));
    await assertFails(file('ben', report('ben', { groupId: 'g1' })));
  });
});
