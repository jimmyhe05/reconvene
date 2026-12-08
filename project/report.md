# Reconvene: study together, all semester

Jimmy He and Shuxun Zhou. CS 501 Mobile Application Development, Fall 2026. Final report.

Repository: https://github.com/jimmyhe05/reconvene (final release: TAG)

## 1. Problem and solution

A good study session at BU often ends with everyone walking away, and the group never meets again.
Reconvene turns one session into a semester-long group. A student posts a study pod, a short in-person
session at a campus building, and other students find it and join. If it goes well, the host keeps the
pod as a group, which chats, proposes the next session, votes on it, and schedules it as a new pod.
Only verified @bu.edu accounts can sign in, because people meet in person.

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

*Figure 1. Reconvene's layers. Arrows show calls and data; Room is what every screen reads.*

### Kotlin and Compose

The app is written in Kotlin, and all UI is Jetpack Compose with Material 3, with no XML views or
Fragments. Navigation Compose uses type-safe `@Serializable` routes: three bottom tabs (Discover, Groups,
Profile), with pod, group and chat screens on top, so back always returns to where you came from. Each
screen is split into a stateful `Screen` that gets its ViewModel and a stateless `Content(uiState,
callbacks)`, so state is hoisted and the content can be previewed and tested on its own. Lists use keyed
`LazyColumn` items, and drafts and open dialogs use `rememberSaveable`, so they survive rotation.

### MVVM and StateFlow

Each of the eight ViewModels exposes one `StateFlow` of a sealed UI state (Loading, Content, Empty or
Error). It's built by `combine`-ing repository flows with the signed-in user and in-progress actions,
then `stateIn(viewModelScope, WhileSubscribed(5_000), Loading)`, so it survives rotation and stops
listening shortly after the screen goes away. Screens read it with `collectAsStateWithLifecycle` and send
events back as function calls: one-way data flow. One-time results, such as "Group created. Invites
sent.", are part of the state and cleared once the snackbar has shown.

### Coroutines and Flow

Repositories expose `Flow`s to observe and `suspend` functions to change data. Room DAOs are suspend
functions and `Flow`s; Firestore calls are awaited with `await()`, and Firestore listeners are wrapped in
`callbackFlow` and removed in `awaitClose`, so a listener lives only as long as its collector. ViewModels
use `flatMapLatest` to switch to the new user's data on sign-in, and run actions in
`viewModelScope.launch`, catching errors to show a message while rethrowing `CancellationException`.
Room and Firestore do their work off the main thread. One app-wide scope in `AppContainer` clears private
data on sign-out and reschedules reminders when pods or the setting change.

### Data layer

- **Room is the source of truth.** Screens read Room, and repositories bring Firestore into it: a
  refresh for Discover, and live listeners for an open pod, groups and chats. Pods and groups stay
  readable offline. Room is at version 7 with exported schemas.
- **Firestore and Firebase Auth** are the shared backend (our third-party API). Sign-in uses Credential
  Manager with Google, and only verified @bu.edu accounts get in.
- **DataStore** keeps settings (appearance and reminder lead time).
- **WorkManager** keeps one reminder per pod the user is going to, built from the pods in Room.
- **Location** is read only when someone taps Nearest first, to show walking times, and is never stored.
- Dependencies are wired by hand in `AppContainer`. Without Firebase settings it swaps in sample data and
  turns sign-in off, so a fresh clone and CI build and run anywhere.

### Code decisions and trade-offs

| Decision | Why | Cost |
|---|---|---|
| Room as source of truth instead of reading Firestore directly | Works offline; one place screens read | Mapping code and two copies to keep in step |
| Queued writes for a new pod or message; transactions for joining, keeping, voting and scheduling | Someone may have taken the last spot, so those must reach the server | They fail offline with a message instead of waiting |
| Every app check repeated in the Firestore rules | The app can't be trusted alone | Rules and app logic to keep in step, tested twice |
| No server code (Cloud Functions need billing and aren't Kotlin) | Simpler, free | No push notifications; private chats are cleaned up by the members' apps |
| Focus timer stores a start time the server sets | Every phone counts down from the same moment | Each phone's own clock still sets what it shows |
| Semesters from the Boston date, in the app and in the rules | A group closes on time whatever a phone's clock says | Fixed dates, not BU's calendar |
| Walking times and Open in Maps instead of a Maps Compose map | Same value without a map SDK or another key | No map in the app |

One decision changed during the project. Quick states first updated the phone before the server agreed;
a review pointed out a rejected write would leave a wrong value on the phone, so they became
transactions too (PR #43).

> **YOU WRITE (1 to 2 sentences each):** which decision each of you would change now, and why.

## 3. Testing, quality, security and accessibility

### Automated testing

| Layer | Count (Dec 7, on `main` at `ffdab14`) | What it covers |
|---|---|---|
| Unit tests (JVM) | 318 pass | Pod and group rules, the @bu.edu check, Firestore mapping, repositories' sync and errors, reminders, semesters, every ViewModel; fake data sources and a fixed clock |
| Instrumented tests (emulator) | 84 pass | Room DAOs on an in-memory database; every screen with Compose UI tests, including rotation; an accessibility audit |
| Security rules (Firestore emulator) | 132 pass | Who can read and change pods, groups, chats, reports, blocks and the focus timer |
| CI (GitHub Actions) | Every PR and push to `main` | Builds the app, runs unit tests and lint, uploads the APK |

After the first two weeks, every change went through a pull request with CI. The instrumented and rules
tests need an emulator, so we run them by hand.

> **Rerun the counts on the final commit** and update this table.

### Manual testing

- Two emulators signed in as different people against the real Firebase project, for flows that need
  two people: keeping a group, invites, chat, votes, unread markers.
- A walkthrough on Dec 6 of reminders, groups, private chat and the focus timer, on a test pod that was
  canceled afterwards.
- A 320dp phone at 2x text, where we found split words and broken layouts (PR #40, #32).

> **YOU WRITE:** anything else you checked by hand, and the TalkBack walkthrough once it's done.

### Debugging

- **Nearest first spun forever** on the emulator. It always waited for a fresh location fix, which the
  emulator doesn't send; it now uses a recent known location, with four tests (PR #25).
- **Open in Maps crashed** on Android 8 to 12: it used an API added in Android 13, which our newer
  emulator hid. Lint now runs in CI to catch calls like it (PR #24).
- **A reminder could cancel itself.** A review caught it before merging, and the change came out (PR #38).
- **Groups would break next semester.** Three tests we marked ignored showed it; automatic semesters made
  them pass (PR #44, #48).
- **A flaky device test** failed only in the full run. It waited for a label that changes before the save
  finishes. Slowing the fake server made it fail every time, which confirmed the cause (PR #51).

### Security and privacy

- Only verified @bu.edu accounts can sign in; the app checks after sign-in and the rules check every request.
- The rules allow one kind of change at a time, let people change only their own membership, keep chats
  to their members, and require the server's time on messages and timers. Nobody can delete pods, groups
  or group messages.
- Permissions are asked for only in context: location on Nearest first, notifications when reminders are
  turned on. Nothing is asked at startup.
- Location and read markers never leave the phone. Cached groups and chats are deleted on sign-out. App
  data is left out of backups.
- Firebase settings stay in an uncommitted `local.properties`; `google-services.json` is gitignored.

On Nov 24 we reviewed our rules as an attacker would and found five gaps:

| Gap | Status |
|---|---|
| Blocking works one way | Partly closed: private chats check both ways; group chat only hides messages for the person who blocks |
| No rate limit | Partly closed: a new private chat allows one message until the other replies; group chat has none |
| A display name isn't tied to the account | Open |
| Any member can replace a group's proposal | Open |
| No named reviewer for reports | Open: we review them in the Firebase console |

> **Shuxun: confirm each status.**

### Accessibility

- An automated audit runs Google's Accessibility Test Framework on the main screens in light and dark, and
  fails on a missing label, a touch target under 48dp or low contrast.
- On a 320dp phone at 2x text we fixed six words that split mid-word and two broken layouts (PR #40, #32).
- Rotation keeps the open tab, a half-written message and an open dialog.
- Every action has a button, never only a gesture; icons and status dots have spoken labels.

> **YOU WRITE:** what the TalkBack walkthrough found. Say that the Blocked people screen isn't in the
> audit, or add it.

### Release readiness

- **Ready for submission:** the final commit is tagged (TAG), it builds from a clean checkout by following
  the README, CI builds the APK on every push, all tests pass, and the README lists the known limitations.
- **Release build:** R8 shrinks the APK from 16.3 MB to 4.6 MB, and it's signed with an upload key kept
  outside the repo, named in `local.properties` (PR #57).
- **Not ready for Google Play yet:** no account deletion in the app, no privacy policy, Play reviewers
  can't sign in without a BU account, demo data sits in the same Firestore project, and there are no
  push notifications.

## 4. Responsible use of AI

**Tools.** Claude Code (Anthropic) as a pair programmer in the terminal and desktop app, to explain, write
and review code, tests and docs. Codex reviewed 29 of our 55 merged pull requests automatically.

**Example prompts** (from Jimmy; **Shuxun: add yours**):

- "Nearest first spun forever on the emulator: find why the location never came back."
- "Open in Maps crashed on an older phone: find the cause."
- "Review our Firestore rules as an attacker would."
- "Fix the flaky device test."

**Critical evaluation.** We kept, changed or rejected each suggestion:

| Suggestion | Decision | Why |
|---|---|---|
| Use a recent known location for Nearest first | Kept | Four tests and an emulator run confirmed it (PR #25) |
| Fix the Maps crash and add lint to CI | Kept | Lint now fails on calls like it (PR #24) |
| Five security gaps from the rules review | Kept as findings | Each checked against the rules; two partly fixed, three documented |
| A reminder change that could cancel itself (from a Codex review) | Change removed | We confirmed the bug (PR #38) |
| Fix a brief flash of the Keep button after saving | Rejected for now | Found after the feature freeze; too small to risk before the demo |
| **YOU WRITE: at least one more you rejected** | | |

**Verification and corrections.** Every AI change went through a pull request, CI and our own reading;
bugs were reproduced with a failing test before the fix (PR #44, #51). AI was also wrong: a README draft
listed Firebase Auth under the wrong license and said Codex reviewed every pull request, and a report draft
said every change went through a pull request, which wasn't true for the first two weeks. We caught and
fixed each before merging.

**Code ownership.** We designed every feature, chose which suggestions to keep, and can explain every line
we submitted. AI is not listed as an author on any commit. We never shared credentials, `local.properties`
or other students' data with an AI tool. **(Both of you: confirm.)**

## 5. Limitations and future work

The README's Known limitations has the full list. The main ones: semesters use fixed dates, not BU's
calendar; a group can only shrink from its pod; a group's sessions are public pods on Discover; blocking
in group chat is one-way; private chats have no notifications.

Compared with our design doc, pods hold 2 to 50 people instead of 2 to 8, walking times replaced a map,
pod goals were dropped, private chats, a focus timer and unread markers were added, and the Board and
people matching were deferred. Next: a group invite link, breakout pods within a session, BU's academic
calendar, and the Play Store items above.

## References

> **Keep only the pages you actually used.**

1. Android Developers. Guide to app architecture. https://developer.android.com/topic/architecture
2. Android Developers. Build an offline-first app. https://developer.android.com/topic/architecture/data-layer/offline-first
3. Android Developers. WorkManager. https://developer.android.com/topic/libraries/architecture/workmanager
4. Firebase. Get started with Cloud Firestore Security Rules. https://firebase.google.com/docs/firestore/security/get-started
5. Android Developers. Test your app's accessibility. https://developer.android.com/guide/topics/ui/accessibility/testing
6. Fonts and icons: IBM Plex (SIL Open Font License 1.1), Lucide and Feather (ISC, MIT); see `licenses/`.
