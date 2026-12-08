# Reconvene: final report

Jimmy He and Shuxun Zhou. CS 501 Mobile Application Development, Fall 2026.

Repository: https://github.com/jimmyhe05/reconvene (final release: `v1.0`). The README covers setup, feature
status and known limitations.

## 1. Problem and solution

At BU, a good study session usually ends with everyone packing up, and the group never meets again.
Reconvene turns one study session into a group that lasts the semester. A student posts a study pod, a
short in-person session at a campus building, and others join it. If it goes well, the host keeps the pod
as a group, which gets a chat and can propose, vote on and schedule its next session. Only verified
@bu.edu accounts can sign in, since people meet in person.

We've both had this happen: a session at Mugar or the CDS commons goes well, then nobody swaps contacts
or picks a next time, and we never study with those people again.

## 2. Architecture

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

*Figure 1. How Reconvene is layered. Every screen reads from Room.*

### MVVM

Each screen has its own ViewModel (eight in all), and screens never call Room or Firebase directly. A
ViewModel talks to repositories, and the repositories talk to Room and Firestore, as Android's
architecture guide recommends [1]. Screens get state from the ViewModel and send user actions back as
function calls, so data only flows one way.

### Kotlin and Compose

The app is all Kotlin, and the UI is Jetpack Compose [2] with Material 3 [3], with no XML views or
Fragments. Navigation uses type-safe `@Serializable` routes and three bottom tabs (Discover, Groups,
Profile). Each screen is split into a stateful `Screen` that gets its ViewModel and a stateless
`Content(uiState, callbacks)`, so state is hoisted and the content can be tested on its own. Lists use
keyed `LazyColumn` items, and drafts and dialogs use `rememberSaveable` so they survive rotation.

### Coroutines and StateFlow

Each ViewModel exposes one `StateFlow` [4] of a sealed UI state (Loading, Content, Empty or Error). It's
built by `combine`-ing repository flows, then `stateIn(viewModelScope, WhileSubscribed(5_000),
Loading)`, and screens read it with `collectAsStateWithLifecycle`. Repositories expose `Flow`s for
reading and `suspend` functions for changes. Firestore calls use `await()`, and Firestore listeners are
wrapped in `callbackFlow` and removed in `awaitClose`, so a listener only lives while a screen needs it.
Actions run in `viewModelScope.launch`, catching errors to show a message.

### Data layer

- **Room** [5] is the source of truth. Screens only read Room, and repositories copy Firestore into it, so
  pods and groups still show offline. Discover refreshes when it opens or when you pull it down, and open
  pods, groups and chats have live listeners.
- **Firestore and Firebase Auth** are the shared backend (our external API). Sign-in uses Google through
  Credential Manager [6].
- **DataStore** keeps settings, and **WorkManager** [7] schedules a reminder before each pod you're going
  to.
- **Location** (our device sensor) is read only when you tap Nearest first, to show walking times.
- `AppContainer` wires everything by hand. Without Firebase settings it uses sample data, so a fresh
  clone runs with no setup.

### Code decisions

| Decision | Why | Trade-off |
|---|---|---|
| Room as the source of truth, not Firestore directly | Works offline; screens read one place | Mapping code and two copies to keep in sync |
| Joining, keeping, voting and scheduling are transactions; new pods and messages are queued | Someone might take the last spot, so those need the server | They fail offline with a message |
| Every app check is repeated in the Firestore rules | We can't trust the app alone | Two places to keep in sync and test |
| No server code (Cloud Functions need billing) | Simpler, and free | No push notifications |
| Walking times and Open in Maps instead of a map | No map SDK or extra API key | No map in the app |

If we did it again, Jimmy would drop "no server code". Without Cloud Functions there are no push
notifications, so a group only finds out about a new proposal or message when someone opens the app, and
that's what a group trying to meet again needs most. Shuxun would add a map. Walking times tell you how far
a pod is, but a map would show all the nearby pods at once, which is how students actually pick a place.

## 3. Quality

### Automated testing

| Tests | Count (Dec 7, `main` at `7520870`) | What they cover |
|---|---|---|
| Unit (JVM) | 322 pass | Pod and group rules, Firestore mapping, repositories, reminders, every ViewModel |
| Instrumented (emulator) | 88 pass | Room DAOs, every screen with Compose UI tests including rotation, an accessibility audit |
| Security rules (Firestore emulator) | 132 pass | Who can read and change pods, groups, chats, reports and blocks |

GitHub Actions builds the app and runs the unit tests and lint on every pull request. The instrumented
and rules tests need an emulator, so we run those ourselves.

### Manual testing

We ran two devices signed in as different people against the real Firebase project, to test what needs
two people: keeping a group, invites, chat, votes and pull to refresh. First we used two emulators, then
an emulator and a real phone (a Samsung Galaxy S23 Ultra). We also tried a small 320dp phone at 2x text
size.

We also turned on airplane mode to check that pods and groups still show and that joining explains why
it failed, and rotated the phone in the middle of typing a message. Opening the app on an older Android
phone is how we found the Open in Maps crash. Before the demo we filled Discover with test pods from a
seed script, to check the list, the filters and pull to refresh with realistic data.

### Debugging

- **Nearest first spun forever** on the emulator, because it waited for a fresh location fix the emulator
  never sends. It now uses a recent known location (PR #25).
- **Open in Maps crashed** on Android 8 to 12, because it used an Android 13 API. We fixed it and added
  lint to CI to catch calls like that (PR #24).
- **A device test was flaky.** It checked a label that changes before the save finishes. Slowing down the
  fake server made it fail every time, which confirmed the cause (PR #51).

### Security and privacy

- Only verified @bu.edu accounts get in, checked both in the app and in the Firestore rules [8].
- The rules check who is asking on every change (for example, only the host can cancel a pod, and people
  can only change their own membership). Chats are only readable by their members, and nobody can delete
  a pod, a group or a group message.
- Permissions are asked only when needed, never at startup: location on Nearest first, notifications
  when you turn reminders on. Location is never stored or uploaded.
- Firebase settings stay in an uncommitted `local.properties`.
- Known gaps: blocking in group chat only works one way, there's no rate limit on group chat, display
  names aren't tied to accounts, and any group member can replace the group's proposal. We checked each
  one against the final rules.

### Accessibility

An automated test checks the main screens in light and dark mode for missing labels, touch targets under
48dp and low contrast. We fixed layouts that broke at 2x text. Every action has a button, and pull to
refresh also has a Refresh pods action for TalkBack.

We also checked what TalkBack reads on Discover, Groups and Profile on the emulator, and every button
has a label. The one rough spot: Join and Leave on a Discover card are read as just "Join" or "Leave",
but TalkBack reaches them right after the card they belong to, so it's clear which pod they're for.

### Release readiness

The final commit is tagged `v1.0` and builds from a clean checkout by following the README. The release
build is shrunk with R8 [9] and signed with a key kept outside the repo [10] (PR #57). After we added
that key's fingerprints to Firebase, we installed the signed build on an emulator: Google sign-in,
Discover, groups, chat and creating a pod all worked, with no crashes from shrinking. It isn't ready for
Google Play yet: it has no account deletion or privacy policy, and Play's reviewers can't sign in without
a BU account.

## 4. AI use

**Tools.** We used Claude Code as a pair programmer to explain, write and review code, tests and docs.
Codex automatically reviewed 30 of our 58 merged pull requests.

**Prompts** (examples):

- "Nearest first spun forever on the emulator: find why the location never came back."
- "Open in Maps crashed on an older phone: find the cause."
- "Review our Firestore rules as an attacker would."

**Critical evaluation.**

| Suggestion | Decision | Why |
|---|---|---|
| Use a recent known location for Nearest first | Kept | Tests and an emulator run showed it worked (PR #25) |
| Add lint to CI after the Maps crash | Kept | It catches calls like that now (PR #24) |
| A reminder change from a Codex review | Removed | It could cancel its own reminder (PR #38) |
| Fix a brief flash of the Keep button after saving | Rejected for now | Only a flash; nothing wrong is saved |
| Leave Discover without pull to refresh until after the demo, since the feature freeze had passed | Rejected | Pods made on another phone only appeared after a restart, which would break a live two-phone demo. The change was small and fully tested (PR #58) |

**Verification and corrections.** Every AI-assisted change went through a pull request, CI and our own
reading, and we reproduced bugs with a failing test before fixing them. The AI was sometimes wrong: a
README draft gave Firebase Auth the wrong license, and a draft of this report said every change went
through a pull request from the start, which wasn't true. We caught both before merging.

**Code ownership.** We designed every feature, chose which suggestions to keep, and can explain every line
we submitted. We never gave an AI tool our credentials or other students' data.

## 5. Limitations

The README lists all known limitations. The main ones: semesters use fixed dates instead of BU's
calendar, a group's sessions are public on Discover, and private chats have no notifications. Next, we'd
add a group invite link and push notifications.

## References

1. Android Developers. Guide to app architecture. https://developer.android.com/topic/architecture
2. Android Developers. Jetpack Compose. https://developer.android.com/compose
3. Google. Material Design 3. https://m3.material.io/
4. Android Developers. StateFlow and SharedFlow. https://developer.android.com/kotlin/flow/stateflow-and-sharedflow
5. Android Developers. Save data in a local database using Room. https://developer.android.com/training/data-storage/room
6. Android Developers. Authenticate users with Sign in with Google.
   https://developer.android.com/identity/sign-in/credential-manager-siwg
7. Android Developers. Persistent work with WorkManager.
   https://developer.android.com/develop/background-work/background-tasks/persistent
8. Firebase. Get started with Cloud Firestore Security Rules. https://firebase.google.com/docs/firestore/security/get-started
9. Android Developers. Enable app optimization.
   https://developer.android.com/topic/performance/app-optimization/enable-app-optimization
10. Android Developers. Sign your app. https://developer.android.com/studio/publish/app-signing
