// Checks the pod rules in ../firestore.rules on the Firestore emulator. Run with `npm test`.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, Timestamp, updateDoc } from 'firebase/firestore';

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

// A signed-in, verified BU user.
const as = (uid) =>
  env.authenticatedContext(uid, { email: `${uid}@bu.edu`, email_verified: true }).firestore();

// What the app writes when maya creates a pod (Pod.toFirestore).
function newPod(overrides = {}) {
  const now = Date.now();
  return {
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
    ...overrides,
  };
}

describe('a new pod\'s vibe', () => {
  test('Quiet and Open to talk are allowed', async () => {
    await assertSucceeds(setDoc(doc(as('maya'), 'pods/quiet'), newPod({ mode: 'QUIET' })));
    await assertSucceeds(setDoc(doc(as('maya'), 'pods/talk'), newPod({ mode: 'TALK' })));
  });

  test('the old Okay to coordinate and anything else are not', async () => {
    for (const mode of ['COORDINATE', 'LOUD', '', null]) {
      await assertFails(setDoc(doc(as('maya'), `pods/${mode || 'none'}`), newPod({ mode })));
    }
  });

  test('a pod saved as COORDINATE before still reads', async () => {
    await env.withSecurityRulesDisabled((context) =>
      setDoc(doc(context.firestore(), 'pods/old'), newPod({ mode: 'COORDINATE' })));
    await assertSucceeds(getDoc(doc(as('ana'), 'pods/old')));
  });
});

describe('a new pod\'s length', () => {
  function lasting(minutes) {
    const start = Date.now() + 10 * MINUTE;
    return newPod({ startsAt: Timestamp.fromMillis(start), endsAt: Timestamp.fromMillis(start + minutes * MINUTE) });
  }

  test('5 minutes to 4 hours is allowed', async () => {
    await assertSucceeds(setDoc(doc(as('maya'), 'pods/five'), lasting(5)));
    await assertSucceeds(setDoc(doc(as('maya'), 'pods/four-hours'), lasting(240)));
  });

  test('shorter or longer is not', async () => {
    await assertFails(setDoc(doc(as('maya'), 'pods/four'), lasting(4)));
    await assertFails(setDoc(doc(as('maya'), 'pods/long'), lasting(241)));
  });
});

describe('joining', () => {
  // Maya's pod, starting startsIn minutes from now and lasting minutes.
  async function seedPod(id, startsIn, minutes) {
    const start = Date.now() + startsIn * MINUTE;
    await env.withSecurityRulesDisabled((context) =>
      setDoc(doc(context.firestore(), `pods/${id}`), newPod({
        startsAt: Timestamp.fromMillis(start),
        endsAt: Timestamp.fromMillis(start + minutes * MINUTE),
      })));
  }

  const join = (id) => updateDoc(doc(as('ana'), `pods/${id}`), { 'members.ana': 'Ana' });

  test('is open until 10 minutes before the end', async () => {
    await seedPod('open', -45, 60);
    await assertSucceeds(join('open'));
    await seedPod('closed', -55, 60);
    await assertFails(join('closed'));
  });

  test('a pod shorter than that is open until it starts', async () => {
    await seedPod('soon', 1, 5);
    await assertSucceeds(join('soon'));
    await seedPod('started', -1, 5);
    await assertFails(join('started'));
  });
});
