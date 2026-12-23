// Checks the Play reviewer rules in ../firestore.rules on the Firestore emulator. Run with `npm test`.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDoc, getDocs, query, setDoc, Timestamp, where } from 'firebase/firestore';

let env;
const at = (hours) => Timestamp.fromMillis(Date.now() + hours * 3600_000);
const pod = (uid) => ({
  title: 'Graphs', course: null, building: 'CDS', meetingPoint: 'Level 3', startsAt: at(1), endsAt: at(2), capacity: 4,
  hostUid: uid, hostName: 'Name', members: { [uid]: 'Name' }, mode: 'QUIET', canceled: false, groupId: null,
});

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-reconvene',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
after(() => env.cleanup());

const student = () => env.authenticatedContext('ana', { email: 'ana@bu.edu', email_verified: true }).firestore();
const outsider = (uid) => env.authenticatedContext(uid, { email: `${uid}@example.com`, email_verified: false }).firestore();
const seed = (path, data) => env.withSecurityRulesDisabled((c) => setDoc(doc(c.firestore(), path), data));

beforeEach(async () => {
  await env.clearFirestore();
  await seed('reviewers/rev', { note: 'Play review' });
  await seed('pods/real', pod('ana'));
  await seed('groups/real', { name: 'Real', members: { ana: 'Ana' }, invited: {}, access: ['ana'], keptByUid: 'ana' });
  await seed('review/sandbox/pods/sample', pod('maya'));
});

describe('the reviewer', () => {
  test('does anything in the sandbox', async () => {
    const db = outsider('rev');
    await assertSucceeds(getDocs(collection(db, 'review/sandbox/pods')));
    await assertSucceeds(setDoc(doc(db, 'review/sandbox/groups/g/messages/m'), { authorUid: 'maya', text: 'Hi' }));
    await assertSucceeds(deleteDoc(doc(db, 'review/sandbox/pods/sample')));
  });

  test("reaches nothing of the students'", async () => {
    const db = outsider('rev');
    await assertFails(getDoc(doc(db, 'pods/real')));
    await assertFails(getDocs(collection(db, 'pods')));
    await assertFails(getDocs(query(collection(db, 'groups'), where('access', 'array-contains', 'rev'))));
    await assertFails(setDoc(doc(db, 'pods/mine'), pod('rev')));
  });
});

test('students, unlisted accounts and signed-out people stay out of the sandbox', async () => {
  for (const db of [student(), outsider('mallory'), env.unauthenticatedContext().firestore()]) {
    await assertFails(getDoc(doc(db, 'review/sandbox/pods/sample')));
    await assertFails(setDoc(doc(db, 'review/sandbox/pods/new'), pod('ana')));
  }
});

test('nobody can list themselves or anyone else as a reviewer', async () => {
  await assertFails(setDoc(doc(outsider('mallory'), 'reviewers/mallory'), {}));
  await assertFails(setDoc(doc(student(), 'reviewers/ana'), {}));
  await assertFails(setDoc(doc(outsider('rev'), 'reviewers/mallory'), {}));
  await assertFails(getDoc(doc(outsider('mallory'), 'reviewers/rev')));
});
