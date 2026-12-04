// Checks the study timer in ../firestore.rules. Run with `npm test`.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { deleteField, doc, serverTimestamp, setDoc, Timestamp, updateDoc } from 'firebase/firestore';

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

const timer = (overrides = {}) => ({
  timer: { kind: 'FOCUS', minutes: 25, startedAt: serverTimestamp(), ...overrides },
});

describe('study timer', () => {
  test('the host starts one, replaces it and stops it', async () => {
    await seedPod();
    await assertSucceeds(updateDoc(pod('maya'), timer()));
    await assertSucceeds(updateDoc(pod('maya'), timer({ kind: 'BREAK', minutes: 5 })));
    await assertSucceeds(updateDoc(pod('maya'), { timer: deleteField() }));
  });

  test('someone going or a stranger cannot', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('ana'), timer()));
    await assertFails(updateDoc(pod('leo'), timer()));

    await env.withSecurityRulesDisabled((context) =>
      updateDoc(doc(context.firestore(), 'pods/p1'), timer()));
    await assertFails(updateDoc(pod('ana'), { timer: deleteField() }));
  });

  test('the start must be the server\'s time', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('maya'), timer({ startedAt: Timestamp.fromMillis(Date.now() - 20 * MINUTE) })));
    await assertFails(updateDoc(pod('maya'), timer({ startedAt: null })));
  });

  test('only FOCUS or BREAK, from 1 to 120 whole minutes', async () => {
    await seedPod();
    for (const bad of [{ kind: 'NAP' }, { kind: 1 }, { minutes: 0 }, { minutes: 121 }, { minutes: 2.5 }, { minutes: '25' }]) {
      await assertFails(updateDoc(pod('maya'), timer(bad)));
    }
    await assertSucceeds(updateDoc(pod('maya'), timer({ minutes: 120 })));
  });

  test('no other fields, and nothing else changes with it', async () => {
    await seedPod();
    await assertFails(updateDoc(pod('maya'), timer({ by: 'maya' })));
    await assertFails(updateDoc(pod('maya'), { timer: { kind: 'FOCUS', minutes: 25 } }));
    await assertFails(updateDoc(pod('maya'), { ...timer(), hostNote: 'Back room' }));
    await assertFails(updateDoc(pod('maya'), { timer: 'FOCUS' }));
  });

  test('not before the pod starts, after it ends or once canceled', async () => {
    const now = Date.now();
    await seedPod({ startsAt: Timestamp.fromMillis(now + 10 * MINUTE), endsAt: Timestamp.fromMillis(now + 70 * MINUTE) });
    await assertFails(updateDoc(pod('maya'), timer()));

    await seedPod({ startsAt: Timestamp.fromMillis(now - 70 * MINUTE), endsAt: Timestamp.fromMillis(now - MINUTE) });
    await assertFails(updateDoc(pod('maya'), timer()));

    await seedPod({ canceled: true });
    await assertFails(updateDoc(pod('maya'), timer()));
  });
});
