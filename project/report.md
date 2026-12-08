# Reconvene: study together, all semester

Jimmy He and Shuxun Zhou. CS 501 Mobile Application Development, Fall 2026. Final report.

Repository: https://github.com/jimmyhe05/reconvene (final release: TAG)

## 1. Problem and solution

At BU, a good study session usually ends with everyone packing up and leaving, and the group never meets
again. Reconvene is our Android app for turning one study session into a group that lasts the semester. A
student posts a study pod, which is a short in-person session at a campus building, and other students
find it and join. If the session goes well, the host can keep the pod as a group. The group gets a chat,
and its members can propose the next session, vote on it and schedule it as a new pod. Since people meet in
person, only verified @bu.edu accounts can sign in.

> **YOU WRITE (1 to 2 sentences):** where the problem comes from: who you talked to, or your own experience.

## 2. Architecture and technical implementation

```mermaid
flowchart TB
    subgraph UI["UI (Jetpack Compose)"]
        Screens["Discover, Create, Pod, Groups, Group, Private chat, Profile"]
    end
    subgraph VM["ViewModels"]
        VMs["One per screen, exposing a StateFlow"]
    end
    subgraph Data["Data layer"]
        PR[OfflineFirstPodRepository]
        GR[OfflineFirstGroupRepository]
        CR[OfflineFirstChatRepository]
        AR[FirebaseAuthRepository]
        LR[DeviceLocationRepository]
        SR[DataStoreSettingsRepository]
        Room[("Room<br/>pods, groups, chats, reads")]
    end
    subgraph Firebase
        FS[("Cloud Firestore<br/>+ security rules")]
        FA[Firebase Auth]
    end
    subgraph Phone
        CM["Credential Manager<br/>Google sign-in"]
        Loc[Location]
        DS[(DataStore)]
        WM["WorkManager<br/>pod reminders"]
    end

    VMs -- UI state --> Screens
    Screens -- events --> VMs
    VMs --> PR & GR & CR & AR & LR & SR
    PR <--> Room
    GR <--> Room
    CR <--> Room
    PR <--> FS
    GR <--> FS
    CR <--> FS
    AR --> FA
    LR --> Loc
    SR <--> DS
    Screens -- Profile --> CM
    AC[AppContainer] -- "user, pods, reminder setting" --> WM
```

*Figure 1. How Reconvene is layered. Arrows show calls and data. Every screen reads from Room.*

### Kotlin and Compose

We wrote the app in Kotlin, and the whole UI is Jetpack Compose with Material 3, with no XML views or
Fragments. Navigation Compose uses type-safe `@Serializable` routes. There are three bottom tabs (Discover,
Groups and Profile), and the pod, group and chat screens open on top of them, so Back always takes you
where you came from. We split each screen into two parts: a stateful `Screen` that gets its ViewModel, and
a stateless `Content(uiState, callbacks)`. That keeps state hoisted, and it let us preview and test each
screen's content without a ViewModel. Lists use keyed `LazyColumn` items, and drafts and open dialogs use
`rememberSaveable` so they survive rotation.

### MVVM and StateFlow

Each of our eight ViewModels exposes a single `StateFlow` of a sealed UI state: Loading, Content, Empty or
Error. The ViewModel builds it by `combine`-ing repository flows with the signed-in user and any actions in
progress, then calls `stateIn(viewModelScope, WhileSubscribed(5_000), Loading)`. This way the state
survives rotation, and the ViewModel stops listening a few seconds after its screen goes away. Screens
collect the state with `collectAsStateWithLifecycle` and send events back as plain function calls, so data
only flows one way. One-time results, like "Group created. Invites sent.", are part of the state too, and
they're cleared once the snackbar has shown.

### Coroutines and Flow

Repositories expose `Flow`s for reading and `suspend` functions for changes, which is also how Room's DAOs
work. For Firestore, we wait for one-off calls with `await()` and wrap listeners in `callbackFlow`,
removing them in `awaitClose`, so a listener only lives as long as something is collecting it. ViewModels
use `flatMapLatest` to switch to the new user's data after sign-in. Actions run in
`viewModelScope.launch`, where we catch errors to show a message but always rethrow
`CancellationException`. Room and Firestore do their work off the main thread. There's also one app-wide
scope in `AppContainer`, which clears private data on sign-out and reschedules reminders when pods or the
reminder setting change.

### Data layer

- **Room is the source of truth.** Screens only read Room, and the repositories copy Firestore data into
  it. Discover refreshes when it opens and when you pull the list down, and an open pod, groups and chats
  have live listeners. Pods and groups can still be read offline. The database is at version 7, with
  exported schemas.
- **Firestore and Firebase Auth** are our shared backend and our third-party API. Sign-in uses Credential
  Manager with Google, and only verified @bu.edu accounts get in.
- **DataStore** stores settings: the app's appearance and how early reminders come.
- **WorkManager** schedules one reminder for each pod the user is going to, based on the pods in Room.
- **Location** is only read when someone taps Nearest first. We use it for walking times and never store it.
- We wire dependencies by hand in `AppContainer`. When there are no Firebase settings, it switches to
  sample data and turns sign-in off, so a fresh clone (and CI) can build and run the app with no setup.

### Code decisions and trade-offs

| Decision | Why | Cost |
|---|---|---|
| Room as the source of truth, instead of reading Firestore directly | The app works offline, and screens read from one place | Extra mapping code, and two copies of the data to keep in sync |
| New pods and messages are queued writes; joining, keeping, voting and scheduling are transactions | Someone else might take the last spot, so those need the server's answer | They fail with a message when offline instead of waiting |
| Every check in the app is repeated in the Firestore rules | We can't trust the app on its own | Two places to keep in sync, and both need tests |
| No server code (Cloud Functions need billing and aren't Kotlin) | Simpler, and free | No push notifications, and the members' apps have to clean up private chats |
| The focus timer stores a start time set by the server | Every phone counts down from the same moment | What each phone shows still depends on its own clock |
| Semesters are worked out from the Boston date, in the app and in the rules | A group closes on time whatever a phone's clock says | We use fixed dates, not BU's real calendar |
| Walking times and Open in Maps instead of a Maps Compose map | Students get what they need without a map SDK or another API key | There's no map inside the app |

We changed one of these during the project. At first, quick states like "I'm here" updated the phone
before the server agreed. A review pointed out that if the server rejected the write, the phone would keep
showing the wrong value, so we made them transactions too (PR #43).

> **YOU WRITE (1 to 2 sentences each):** which decision each of you would change now, and why.

## 3. Testing, quality, security and accessibility

### Automated testing

| Layer | Count (Dec 7, on `main` at `7520870`) | What it covers |
|---|---|---|
| Unit tests (JVM) | 322 pass | Pod and group rules, the @bu.edu check, Firestore mapping, how the repositories sync and handle errors, reminders, semesters and every ViewModel, using fake data sources and a fixed clock |
| Instrumented tests (emulator) | 88 pass | Room DAOs on an in-memory database, every screen with Compose UI tests (rotation included), and an accessibility audit |
| Security rules (Firestore emulator) | 132 pass | Who can read and change pods, groups, chats, reports, blocks and the focus timer |
| CI (GitHub Actions) | Every PR and push to `main` | Builds the app, runs the unit tests and lint, and uploads the APK |

For the first two weeks we sometimes committed straight to `main`, but after that every change went
through a pull request with CI. The instrumented and rules tests need an emulator, so we run those
ourselves.

> **Rerun the counts on the final commit** and update this table.

### Manual testing

- We ran two emulators signed in as different people against the real Firebase project, to test the parts
  that need two people: keeping a group, invites, chat, votes and unread markers.
- On Dec 6 we walked through reminders, groups, private chat and the focus timer on a test pod, and
  canceled it afterwards.
- We tried the app on a 320dp phone with 2x text, which is how we found words splitting in the middle and
  broken layouts (PR #40, #32).

> **YOU WRITE:** anything else you checked by hand, and the TalkBack walkthrough once it's done.

### Debugging

- **Nearest first spun forever** on the emulator. It waited for a fresh location fix, which the emulator
  never sends. Now it uses a recent known location instead, and four tests cover it (PR #25).
- **Open in Maps crashed** on Android 8 to 12, because it used an API that was only added in Android 13.
  Our emulator ran a newer Android, so we didn't see it at first. We fixed it and added lint to CI so calls
  like that get caught (PR #24).
- **A reminder could cancel itself.** A review caught this before it was merged, and we took the change
  out (PR #38).
- **Groups would have broken next semester.** Three tests we had marked as ignored showed the problem, and
  they passed once semesters were worked out automatically (PR #44, #48).
- **One device test was flaky** and only failed in the full run. It waited for a label that changes before
  the save actually finishes. When we slowed down the fake server, it failed every time, which confirmed
  the cause (PR #51).

### Security and privacy

- Only verified @bu.edu accounts can sign in. The app checks this after sign-in, and the rules check it on
  every request.
- The rules allow one kind of change at a time and only let people change their own membership. Only
  members can read a chat, and messages and timers have to use the server's time. Nobody can delete a pod,
  a group or a group message.
- We only ask for permissions in context: location when you tap Nearest first, and notifications when you
  turn reminders on. Nothing is asked at startup.
- Location and read markers never leave the phone. Cached groups and chats are deleted when you sign out,
  and app data is left out of backups.
- Firebase settings live in `local.properties`, which isn't committed, and `google-services.json` is
  gitignored.

On Nov 24 we went through our own rules as if we were attackers, and found five gaps:

| Gap | Status |
|---|---|
| Blocking only works one way | Partly fixed: private chats check both ways, but in group chat, blocking only hides messages for the person who blocked |
| No rate limit | Partly fixed: a new private chat allows one message until the other person replies, but group chat has no limit |
| A display name isn't tied to the account | Still open |
| Any member can replace a group's proposal | Still open |
| Nobody is named to review reports | Still open: we check them in the Firebase console |

> **Shuxun: confirm each status.**

### Accessibility

- An automated audit runs Google's Accessibility Test Framework on the main screens in light and dark
  mode. It fails if a label is missing, a touch target is under 48dp or the contrast is too low.
- On a 320dp phone with 2x text, we fixed six words that split in the middle and two broken layouts
  (PR #40, #32).
- Rotating the phone keeps the open tab, a half-written message and any open dialog.
- Nothing needs a gesture. Every action has a button, and pull to refresh on Discover also has a Refresh
  pods action for TalkBack. Icons and status dots have spoken labels.

> **YOU WRITE:** what the TalkBack walkthrough found. Say that the Blocked people screen isn't in the
> audit, or add it.

### Release readiness

- **Ready to submit:** the final commit is tagged (TAG), it builds from a clean checkout by following the
  README, CI builds the APK on every push, all tests pass, and the README lists the known limitations.
- **Release build:** R8 shrinks the APK from 16.3 MB to 4.6 MB. It's signed with an upload key that stays
  outside the repo, and `local.properties` says where to find it (PR #57).
- **Not ready for Google Play yet:** you can't delete your account in the app, there's no privacy policy,
  Play's reviewers can't sign in without a BU account, our demo data is in the same Firestore project as
  real data, and there are no push notifications.

## 4. Responsible use of AI

**Tools.** We used Claude Code (Anthropic) as a pair programmer, in the terminal and the desktop app, to
explain code and to write and review code, tests and docs. Codex also reviewed 30 of our 57 merged pull
requests automatically.

**Example prompts** (from Jimmy; **Shuxun: add yours**):

- "Nearest first spun forever on the emulator: find why the location never came back."
- "Open in Maps crashed on an older phone: find the cause."
- "Review our Firestore rules as an attacker would."
- "Fix the flaky device test."

**Critical evaluation.** We decided for each suggestion whether to keep it, change it or reject it:

| Suggestion | Decision | Why |
|---|---|---|
| Use a recent known location for Nearest first | Kept | Four tests and a run on the emulator showed it worked (PR #25) |
| Fix the Maps crash and add lint to CI | Kept | Lint now catches calls like that (PR #24) |
| Five security gaps from the rules review | Kept as findings | We checked each one against the rules; two are partly fixed and three are documented |
| A reminder change that could cancel itself (from a Codex review) | Change removed | We confirmed the bug first (PR #38) |
| Fix a brief flash of the Keep button after saving | Rejected for now | It's only a flash, and nothing wrong gets saved, so we left it until after the demo |
| **YOU WRITE: at least one more you rejected** | | |

**Verification and corrections.** Every change the AI helped with went through a pull request, CI and our
own reading, and we reproduced bugs with a failing test before fixing them (PR #44, #51). The AI also got
things wrong. A README draft put Firebase Auth under the wrong license and claimed Codex had reviewed every
pull request, and a draft of this report said every change went through a pull request, which wasn't true
for the first two weeks. We caught each of these and fixed it before merging.

**Code ownership.** We designed every feature ourselves, decided which suggestions to keep, and can
explain every line we submitted. AI isn't listed as an author on any commit. We never gave an AI tool our
credentials, `local.properties` or any other student's data. **(Both of you: confirm.)**

## 5. Limitations and future work

The full list is under Known limitations in the README. The main ones are that semesters use fixed dates
rather than BU's calendar, a group can't add new people after it starts from its pod, a group's sessions
show up as public pods on Discover, blocking in group chat only works one way, and private chats have no
notifications.

Some plans also changed from our design doc. Pods now hold 2 to 50 people instead of 2 to 8, walking times
replaced a map, and we dropped pod goals. We added private chats, a focus timer and unread markers, and
left the Board and people matching for later. Next, we'd like to add a group invite link, breakout pods
within a session, BU's academic calendar, and the Play Store items above.

## References

> **Keep only the pages you actually used.**

1. Android Developers. Guide to app architecture. https://developer.android.com/topic/architecture
2. Android Developers. Build an offline-first app. https://developer.android.com/topic/architecture/data-layer/offline-first
3. Android Developers. WorkManager. https://developer.android.com/topic/libraries/architecture/workmanager
4. Firebase. Get started with Cloud Firestore Security Rules. https://firebase.google.com/docs/firestore/security/get-started
5. Android Developers. Test your app's accessibility. https://developer.android.com/guide/topics/ui/accessibility/testing
6. Fonts and icons: IBM Plex (SIL Open Font License 1.1), Lucide and Feather (ISC, MIT); see `licenses/`.
