// Checks quick states, the host note and leaving a pod in ../firestore.rules. Run with `npm test`.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { deleteField, doc, setDoc, Timestamp, updateDoc } from 'firebase/firestore';

const MINUTE = 60 * 1000;

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-reconvene',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});

after(() => env.cleanup());

beforeEach(() => env.clearFirestore());

const as = (uid) =>
  env.authenticatedContext(uid, { email: `${uid}@bu.edu`, email_verified: true }).firestore();

// Maya hosts, Ana is going, and it started 10 minutes ago.
async function seedPod(overrides = {}) {
  const now = Date.now();
  await env.withSecurityRulesDisabled((context) =>
    setDoc(doc(context.firestore(), 'pods/p1'), {
      title: 'Algorithms review',
      course: 'CS 330',
      building: 'Mugar Library',
      meetingPoint: '2nd floor',
      startsAt: Timestamp.fromMillis(now - 10 * MINUTE),
      endsAt: Timestamp.fromMillis(now + 50 * MINUTE),
      capacity: 8,
      hostUid: 'maya',
      hostName: 'Maya',
      members: { maya: 'Maya', ana: 'Ana' },
      mode: 'TALK',
      canceled: false,
      ...overrides,
    }));
}

const pod = (uid) => doc(as(uid), 'pods/p1');

describe('quick states', () => {
  test('someone going sets, changes and clears their own', async () => {
    await seedPod();
    await assertSucceeds(updateDoc(pod('ana'), { 'states.ana': 'LATE' }));
    await assertSucceeds(updateDoc(pod('ana'), { 'states.ana': 'HERE' }));
    await assertSucceeds(updateDoc(pod('maya'), { 'states.maya': 'HERE' }));
    await assertSucceeds(updateDoc(pod('ana'), { 'states.ana': deleteField() }));
  });

  test('nobody sets someone else\'s', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('maya'), { 'states.ana': 'HERE' }));
  });

  test('only HERE and LATE', async () => {
    await seedPod();
    for (const value of ['ASLEEP', '', 1, null]) {
      await assertFails(updateDoc(pod('ana'), { 'states.ana': value }));
    }
  });

  test('someone not going cannot set one', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('leo'), { 'states.leo': 'HERE' }));
  });

  test('not once the pod has ended or been canceled', async () => {
    await seedPod({ endsAt: Timestamp.fromMillis(Date.now() - MINUTE) });
    await assertFails(updateDoc(pod('ana'), { 'states.ana': 'HERE' }));

    await seedPod({ canceled: true });
    await assertFails(updateDoc(pod('ana'), { 'states.ana': 'HERE' }));
  });

  test('a state changes nothing else in the same write', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('ana'), { 'states.ana': 'HERE', title: 'Mine now' }));
  });
});

describe('leaving', () => {
  test('without a state, as before', async () => {
    await seedPod();
    await assertSucceeds(updateDoc(pod('ana'), { 'members.ana': deleteField() }));
  });

  test('clears the leaver\'s state in the same write', async () => {
    await seedPod({ states: { ana: 'HERE', maya: 'HERE' } });
    await assertSucceeds(updateDoc(pod('ana'), { 'members.ana': deleteField(), 'states.ana': deleteField() }));
  });

  test('cannot touch anyone else\'s state', async () => {
    await seedPod({ states: { ana: 'HERE', maya: 'HERE' } });
    await assertFails(updateDoc(pod('ana'), { 'members.ana': deleteField(), 'states.maya': deleteField() }));
  });
});

describe('the host note', () => {
  test('the host writes, changes and removes it', async () => {
    await seedPod();
    await assertSucceeds(updateDoc(pod('maya'), { hostNote: 'Window table on the left' }));
    await assertSucceeds(updateDoc(pod('maya'), { hostNote: 'x'.repeat(140) }));
    await assertSucceeds(updateDoc(pod('maya'), { hostNote: deleteField() }));
  });

  test('nobody else can', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('ana'), { hostNote: 'Free pizza' }));
  });

  test('up to 140 characters, and only text', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('maya'), { hostNote: 'x'.repeat(141) }));
    await assertFails(updateDoc(pod('maya'), { hostNote: 42 }));
  });

  test('not once the pod has ended or been canceled', async () => {
    await seedPod({ endsAt: Timestamp.fromMillis(Date.now() - MINUTE) });
    await assertFails(updateDoc(pod('maya'), { hostNote: 'Still here' }));

    await seedPod({ canceled: true });
    await assertFails(updateDoc(pod('maya'), { hostNote: 'Still here' }));
  });

  test('a new pod cannot start with a note or states', async () => {
    const now = Date.now();
    const fields = {
      title: 'Algorithms review',
      course: 'CS 330',
      building: 'Mugar Library',
      meetingPoint: '2nd floor',
      startsAt: Timestamp.fromMillis(now + 10 * MINUTE),
      endsAt: Timestamp.fromMillis(now + 70 * MINUTE),
      capacity: 8,
      hostUid: 'maya',
      hostName: 'Maya',
      members: { maya: 'Maya' },
      mode: 'QUIET',
      canceled: false,
    };
    await assertSucceeds(setDoc(doc(as('maya'), 'pods/fresh'), fields));
    await assertFails(setDoc(doc(as('maya'), 'pods/noted'), { ...fields, hostNote: 'Hi' }));
    await assertFails(setDoc(doc(as('maya'), 'pods/stated'), { ...fields, states: { maya: 'HERE' } }));
  });
});
