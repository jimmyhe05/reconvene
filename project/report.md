# Reconvene: study together, all semester

Jimmy He and Shuxun Zhou. CS 501 Mobile Application Development, Fall 2026. Final report.

Repository: https://github.com/jimmyhe05/reconvene (final release: TAG)

## 1. Problem and solution

At BU, a good study session usually ends with everyone packing up, and the group never meets again.
Reconvene turns one study session into a group that lasts the semester. A student posts a study pod, a
short in-person session at a campus building, and others join it. If it goes well, the host keeps the pod
as a group, which gets a chat and can propose, vote on and schedule its next session. Since people meet in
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

The app is all Kotlin, and the UI is Jetpack Compose with Material 3, with no XML views or Fragments.
Navigation Compose uses type-safe `@Serializable` routes, with three bottom tabs (Discover, Groups and
Profile). Each screen has a stateful `Screen` that gets its ViewModel and a stateless `Content(uiState,
callbacks)`, so state is hoisted and we could test the content on its own. Lists use keyed `LazyColumn`
items, and drafts and open dialogs use `rememberSaveable` so they survive rotation.

### MVVM and StateFlow

Each of our eight ViewModels exposes one `StateFlow` of a sealed UI state (Loading, Content, Empty or
Error). It's built by `combine`-ing repository flows with the signed-in user, then
`stateIn(viewModelScope, WhileSubscribed(5_000), Loading)`, so it survives rotation and stops listening
soon after the screen goes away. Screens read it with `collectAsStateWithLifecycle` and send events back
as function calls, so data only flows one way.

### Coroutines and Flow

Repositories expose `Flow`s for reading and `suspend` functions for changes. We wait for Firestore calls
with `await()` and wrap its listeners in `callbackFlow`, removing them in `awaitClose`, so a listener only
lives while something collects it. ViewModels use `flatMapLatest` to switch to a new user's data after
sign-in, and run actions in `viewModelScope.launch`, catching errors but rethrowing
`CancellationException`. An app-wide scope in `AppContainer` clears private data on sign-out and
reschedules reminders.

### Data layer

- **Room is the source of truth.** Screens only read Room, and the repositories copy Firestore into it.
  Discover refreshes when it opens or when you pull it down, and open pods, groups and chats have live
  listeners, so everything still reads offline.
- **Firestore and Firebase Auth** are our backend and third-party API. Sign-in uses Credential Manager
  with Google.
- **DataStore** keeps settings, and **WorkManager** schedules a reminder for each pod you're going to.
- **Location** is read only when you tap Nearest first, for walking times, and never stored.
- `AppContainer` wires everything by hand. Without Firebase settings it uses sample data, so a fresh clone
  and CI run with no setup.

### Code decisions and trade-offs

| Decision | Why | Cost |
|---|---|---|
| Room as the source of truth, not Firestore directly | Works offline; screens read one place | Mapping code and two copies to keep in sync |
| New pods and messages are queued; joining, keeping, voting and scheduling are transactions | Someone might take the last spot, so those need the server | They fail offline with a message |
| Every app check is repeated in the Firestore rules | We can't trust the app alone | Two places to keep in sync and test |
| No server code (Cloud Functions need billing and aren't Kotlin) | Simpler, and free | No push notifications |
| The focus timer's start time is set by the server | Every phone counts down from the same moment | Each phone's clock still affects what it shows |
| Semesters come from the Boston date, in the app and the rules | Groups close on time whatever a phone's clock says | Fixed dates, not BU's real calendar |
| Walking times and Open in Maps instead of a map | No map SDK or extra API key | No map in the app |

We changed one decision along the way: quick states like "I'm here" first updated the phone before the
server agreed, until a review showed a rejected write would leave a wrong value, so they became
transactions too (PR #43).

> **YOU WRITE (1 to 2 sentences each):** which decision each of you would change now, and why.

## 3. Testing, quality, security and accessibility

### Automated testing

| Layer | Count (Dec 7, `main` at `7520870`) | What it covers |
|---|---|---|
| Unit tests (JVM) | 322 pass | Pod and group rules, the @bu.edu check, Firestore mapping, repository sync and errors, reminders, semesters, every ViewModel |
| Instrumented tests (emulator) | 88 pass | Room DAOs, every screen with Compose UI tests including rotation, an accessibility audit |
| Security rules (Firestore emulator) | 132 pass | Who can read and change pods, groups, chats, reports, blocks and the timer |
| CI (GitHub Actions) | Every PR and push to `main` | Builds the app, runs unit tests and lint |

After the first two weeks, every change went through a pull request with CI. The instrumented and rules
tests need an emulator, so we run those ourselves.

> **Rerun the counts on the final commit** and update this table.

### Manual testing

We ran two emulators signed in as different people against the real Firebase project to test the parts
that need two people: keeping a group, invites, chat and votes. On Dec 6 we walked through reminders,
private chat and the focus timer on a test pod. We also tried a 320dp phone at 2x text, which is how we
found broken layouts (PR #40, #32).

> **YOU WRITE:** anything else you checked by hand, and the TalkBack walkthrough once it's done.

### Debugging

- **Nearest first spun forever** on the emulator, because it waited for a fresh location fix the emulator
  never sends. It now uses a recent known location, with four tests (PR #25).
- **Open in Maps crashed** on Android 8 to 12. It used an Android 13 API, and our newer emulator hid the
  problem. We fixed it and added lint to CI to catch calls like that (PR #24).
- **Groups would have broken next semester.** Three tests we had marked as ignored showed it, and they
  passed once semesters were worked out automatically (PR #44, #48).
- **A device test was flaky** and only failed in the full run, since it checked a label that changes
  before the save finishes. Slowing down the fake server made it fail every time, which confirmed the
  cause (PR #51).

### Security and privacy

- The app and the rules both check for a verified @bu.edu account.
- The rules only let people change their own membership, keep chats to their members, and require the
  server's time on messages and timers. Nobody can delete a pod, a group or a group message.
- Permissions are asked in context, never at startup: location on Nearest first, notifications when you
  turn reminders on.
- Location and read markers never leave the phone, and cached groups and chats are deleted on sign-out.
- Firebase settings stay in an uncommitted `local.properties`.

On Nov 24 we reviewed our own rules as attackers and found five gaps:

| Gap | Status |
|---|---|
| Blocking only works one way | Partly fixed: private chats check both ways; group chat only hides messages for the blocker |
| No rate limit | Partly fixed: a new private chat allows one message until a reply; group chat has none |
| A display name isn't tied to the account | Open |
| Any member can replace a group's proposal | Open |
| Nobody is named to review reports | Open: we check them in the Firebase console |

> **Shuxun: confirm each status.**

### Accessibility

An automated audit runs Google's Accessibility Test Framework on the main screens in light and dark mode,
and fails on a missing label, a touch target under 48dp or low contrast. At 2x text on a 320dp phone we
fixed six words that split mid-word and two broken layouts. Every action has a button, and pull to refresh
also has a Refresh pods action for TalkBack.

> **YOU WRITE:** what the TalkBack walkthrough found. Say that the Blocked people screen isn't in the
> audit, or add it.

### Release readiness

The final commit is tagged (TAG), builds from a clean checkout by following the README, and passes every
test. The release build is shrunk by R8 from 16.3 MB to 4.6 MB and signed with an upload key kept outside
the repo (PR #57). It isn't ready for Google Play yet: there's no account deletion or privacy policy,
Play's reviewers can't sign in without a BU account, demo data shares the real Firestore project, and
there are no push notifications.

## 4. Responsible use of AI

**Tools.** We used Claude Code as a pair programmer to explain, write and review code, tests and docs.
Codex automatically reviewed 30 of our 57 merged pull requests.

**Example prompts** (from Jimmy; **Shuxun: add yours**):

- "Nearest first spun forever on the emulator: find why the location never came back."
- "Open in Maps crashed on an older phone: find the cause."
- "Review our Firestore rules as an attacker would."
- "Fix the flaky device test."

**Critical evaluation.** We decided for each suggestion whether to keep, change or reject it:

| Suggestion | Decision | Why |
|---|---|---|
| Use a recent known location for Nearest first | Kept | Tests and an emulator run showed it worked (PR #25) |
| Fix the Maps crash and add lint to CI | Kept | Lint now catches calls like that (PR #24) |
| Five security gaps from the rules review | Kept as findings | Two are partly fixed and three are documented |
| A reminder change from a Codex review | Change removed | It could cancel its own reminder (PR #38) |
| Fix a brief flash of the Keep button after saving | Rejected for now | Only a flash, nothing wrong is saved |
| **YOU WRITE: at least one more you rejected** | | |

**Verification and corrections.** Every AI-assisted change went through a pull request, CI and our own
reading, and we reproduced bugs with a failing test before fixing them. The AI was also wrong sometimes:
a README draft gave Firebase Auth the wrong license, and a draft of this report claimed every change went
through a pull request from the start. We caught both before merging.

**Code ownership.** We designed every feature, chose which suggestions to keep, and can explain every line
we submitted. AI isn't an author on any commit, and we never gave it credentials or other students' data.
**(Both of you: confirm.)**

## 5. Limitations and future work

The README lists all known limitations. The main ones: semesters use fixed dates, a group can only shrink
from its pod, a group's sessions are public on Discover, blocking in group chat is one-way, and private
chats have no notifications. Compared with our design doc, a pod can now hold up to 50 people instead of 8, walking times
replaced a map, pod goals were dropped, and we added private chats and a focus timer. Next, we'd add a
group invite link, breakout pods, BU's academic calendar and the Play Store items above.

## References

> **Keep only the pages you actually used.**

1. Android Developers. Guide to app architecture. https://developer.android.com/topic/architecture
2. Android Developers. Build an offline-first app. https://developer.android.com/topic/architecture/data-layer/offline-first
3. Android Developers. WorkManager. https://developer.android.com/topic/libraries/architecture/workmanager
4. Firebase. Get started with Cloud Firestore Security Rules. https://firebase.google.com/docs/firestore/security/get-started
5. Android Developers. Test your app's accessibility. https://developer.android.com/guide/topics/ui/accessibility/testing
6. Fonts and icons: IBM Plex (SIL Open Font License 1.1), Lucide and Feather (ISC, MIT); see `licenses/`.
