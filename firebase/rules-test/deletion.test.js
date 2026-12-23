// Checks the account deletion rules in ../firestore.rules on the Firestore emulator. Run with `npm test`.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  collectionGroup, deleteDoc, deleteField, doc, getDocs, query, serverTimestamp, setDoc, Timestamp, updateDoc, where,
} from 'firebase/firestore';
import { semesterEnd } from './semester.js';

let env;
const NOW = Date.now();
const at = (hours) => Timestamp.fromMillis(NOW + hours * 3600_000);

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-reconvene',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
after(() => env.cleanup());

const as = (uid) => env.authenticatedContext(uid, { email: `${uid}@bu.edu`, email_verified: true }).firestore();
const seed = (path, data) => env.withSecurityRulesDisabled((c) => setDoc(doc(c.firestore(), path), data));
const startDeleting = (uid) => setDoc(doc(as(uid), `deletions/${uid}`), { startedAt: serverTimestamp() });

const pod = (over = {}) => ({
  title: 'Graphs', course: null, building: 'CDS', meetingPoint: 'Level 3', startsAt: at(1), endsAt: at(2), capacity: 4,
  hostUid: 'maya', hostName: 'Maya', members: { maya: 'Maya', ana: 'Ana' }, mode: 'QUIET', canceled: false, groupId: null, ...over,
});
const group = (over = {}) => ({
  name: 'Algorithms', course: null, fromPodId: 'g1', hostUid: 'maya', keptByUid: 'maya', members: { maya: 'Maya', ana: 'Ana' },
  invited: { cal: 'Cal' }, access: ['ana', 'cal', 'maya'], handover: null, proposal: null, archivesAt: semesterEnd(), disbanded: false, ...over,
});
const message = (uid, name) => ({ authorUid: uid, authorName: name, text: 'Hi', sentAt: at(-1) });
const forgetPod = { hostUid: 'deleted', hostName: 'Deleted user', 'members.maya': deleteField(), 'states.maya': deleteField(), hostNote: deleteField() };
const mayaLeaves = { 'members.maya': deleteField(), access: ['ana', 'cal'] };

beforeEach(async () => {
  await env.clearFirestore();
  await seed('groups/g1', group());
  await seed('groups/g1/messages/mine', message('maya', 'Maya'));
  await seed('groups/g1/messages/anas', message('ana', 'Ana'));
  // maya already left this one.
  await seed('groups/g2', group({ hostUid: 'ana', members: { ana: 'Ana' }, invited: {}, access: ['ana'] }));
  await seed('groups/g2/messages/old', message('maya', 'Maya'));
});

describe('the deletion marker', () => {
  test('only for yourself, and never undone', async () => {
    await assertFails(setDoc(doc(as('ana'), 'deletions/maya'), { startedAt: serverTimestamp() }));
    await assertSucceeds(startDeleting('maya'));
    await assertFails(deleteDoc(doc(as('maya'), 'deletions/maya')));
  });

  test('stops anything new', async () => {
    await seed('pods/p1', pod({ hostUid: 'ana', hostName: 'Ana', members: { ana: 'Ana' } }));
    await startDeleting('maya');
    await startDeleting('cal');
    await assertFails(setDoc(doc(as('maya'), 'pods/p2'), pod({ members: { maya: 'Maya' } })));
    await assertFails(updateDoc(doc(as('maya'), 'pods/p1'), { 'members.maya': 'Maya' }));
    await assertFails(setDoc(doc(as('maya'), 'groups/g1/messages/new'), { ...message('maya', 'Maya'), sentAt: serverTimestamp() }));
    await assertFails(updateDoc(doc(as('cal'), 'groups/g1'), { 'members.cal': 'Cal', 'invited.cal': deleteField() }));
  });
});

describe('messages', () => {
  const mine = (uid, author = uid) => query(collectionGroup(as(uid), 'messages'), where('authorUid', '==', author));

  test('a deleting user finds and deletes all of theirs, also in a group they left', async () => {
    await startDeleting('maya');
    const found = await assertSucceeds(getDocs(mine('maya')));
    if (found.size !== 2) throw new Error(`found ${found.size}`);
    for (const m of found.docs) await assertSucceeds(deleteDoc(m.ref));
  });

  test("not someone else's, and not without the marker", async () => {
    await assertFails(getDocs(mine('maya')));
    await assertFails(deleteDoc(doc(as('maya'), 'groups/g1/messages/mine')));
    await startDeleting('maya');
    await assertFails(getDocs(mine('maya', 'ana')));
    await assertFails(deleteDoc(doc(as('maya'), 'groups/g1/messages/anas')));
  });
});

describe('pods they host', () => {
  test('an upcoming one is canceled as the name comes off', async () => {
    await seed('pods/p1', pod({ states: { maya: 'HERE', ana: 'LATE' }, hostNote: 'Table 4' }));
    await assertFails(updateDoc(doc(as('maya'), 'pods/p1'), { ...forgetPod, canceled: true }));
    await startDeleting('maya');
    await assertFails(updateDoc(doc(as('maya'), 'pods/p1'), forgetPod));
    await assertFails(updateDoc(doc(as('maya'), 'pods/p1'), { ...forgetPod, canceled: true, 'members.ana': deleteField() }));
    await assertSucceeds(updateDoc(doc(as('maya'), 'pods/p1'), { ...forgetPod, canceled: true }));
  });

  test('an ended one keeps its record', async () => {
    await seed('pods/p1', pod({ startsAt: at(-3), endsAt: at(-2) }));
    await startDeleting('maya');
    await assertFails(updateDoc(doc(as('maya'), 'pods/p1'), { ...forgetPod, canceled: true }));
    await assertSucceeds(updateDoc(doc(as('maya'), 'pods/p1'), forgetPod));
  });

  test("not a pod they don't host", async () => {
    await seed('pods/p1', pod({ hostUid: 'ana', hostName: 'Ana' }));
    await startDeleting('maya');
    await assertFails(updateDoc(doc(as('maya'), 'pods/p1'), { ...forgetPod, canceled: true }));
  });
});

describe('groups', () => {
  test('a host passes the role to a member', async () => {
    await assertFails(updateDoc(doc(as('maya'), 'groups/g1'), { ...mayaLeaves, hostUid: 'ana' }));
    await startDeleting('maya');
    await assertFails(updateDoc(doc(as('maya'), 'groups/g1'), { ...mayaLeaves, hostUid: 'cal' }));
    await assertFails(updateDoc(doc(as('maya'), 'groups/g1'), { ...mayaLeaves, hostUid: 'deleted', disbanded: true, disbandedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(doc(as('maya'), 'groups/g1'), { ...mayaLeaves, hostUid: 'ana' }));
  });

  test('a host alone disbands it', async () => {
    await seed('groups/g1', group({ members: { maya: 'Maya' }, access: ['cal', 'maya'] }));
    await startDeleting('maya');
    const alone = { 'members.maya': deleteField(), access: ['cal'], hostUid: 'deleted' };
    await assertFails(updateDoc(doc(as('maya'), 'groups/g1'), alone));
    await assertSucceeds(updateDoc(doc(as('maya'), 'groups/g1'), { ...alone, disbanded: true, disbandedAt: serverTimestamp() }));
  });

  test('members and invited people leave a closed group, votes and offers included', async () => {
    const proposal = { id: 'x', startsAt: at(1), endsAt: at(2), building: 'CDS', meetingPoint: 'Level 3', mode: 'QUIET', byUid: 'ana', yes: { ana: 'Ana' }, no: {} };
    await seed('groups/g1', group({ archivesAt: at(-1), proposal, handover: { uid: 'ana', name: 'Ana' } }));
    const anaLeaves = { 'members.ana': deleteField(), access: ['cal', 'maya'] };
    await startDeleting('ana');
    await startDeleting('cal');
    await assertFails(updateDoc(doc(as('ana'), 'groups/g1'), anaLeaves));
    await assertFails(updateDoc(doc(as('ana'), 'groups/g1'), { ...anaLeaves, handover: null, 'proposal.yes.ana': deleteField(), hostUid: 'ana' }));
    await assertSucceeds(updateDoc(doc(as('ana'), 'groups/g1'), { ...anaLeaves, handover: null, 'proposal.yes.ana': deleteField() }));
    await assertSucceeds(updateDoc(doc(as('cal'), 'groups/g1'), { 'invited.cal': deleteField(), access: ['maya'] }));
  });

  test("nobody can push someone else out", async () => {
    await startDeleting('maya');
    await assertFails(updateDoc(doc(as('maya'), 'groups/g1'), { 'members.ana': deleteField(), access: ['cal', 'maya'] }));
  });
});

describe('private chats', () => {
  const chat = (over = {}) => ({
    groupId: 'g1', people: { ana: 'Ana', maya: 'Maya' }, access: ['ana', 'maya'], startedBy: 'ana', answered: true, ended: false,
    expiresAt: semesterEnd(), lastMessageAt: at(-1), lastMessageBy: 'ana', ...over,
  });

  for (const ended of [false, true]) {
    test(`the name comes off ${ended ? 'an ended' : 'a live'} chat, then its messages go`, async () => {
      await seed('chats/c1', chat({ ended }));
      await seed('chats/c1/messages/hers', { ...message('ana', 'Ana'), expiresAt: semesterEnd() });
      const forget = { ended: true, 'people.maya': 'Deleted user' };
      await assertFails(updateDoc(doc(as('maya'), 'chats/c1'), forget));
      await startDeleting('maya');
      await assertFails(updateDoc(doc(as('maya'), 'chats/c1'), { ...forget, 'people.ana': 'Deleted user' }));
      await assertSucceeds(updateDoc(doc(as('maya'), 'chats/c1'), forget));
      await assertSucceeds(deleteDoc(doc(as('maya'), 'chats/c1/messages/hers')));
    });
  }
});

describe('reports of group messages', () => {
  const report = { groupId: 'g1', messageId: 'mine', reporterUid: 'ana', targetUid: 'maya', reason: 'SPAM' };
  const send = (extra) => setDoc(doc(as('ana'), 'reports/mine_ana'), { ...report, createdAt: serverTimestamp(), ...extra });

  test('keep the text, which has to be the real one', async () => {
    await assertFails(send({ text: 'Something worse' }));
    await assertSucceeds(send({ text: 'Hi' }));
  });

  test('still work from version 1.0, which leaves it out', async () => assertSucceeds(send({})));
});
