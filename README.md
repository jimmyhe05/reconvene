# Reconvene

*Study together, all semester.*

Reconvene is an Android app for Boston University students. You post a study pod (a short, in-person
study session at a building on campus), and other BU students find it and join. If it goes well, the host
keeps the pod as a group that chats and plans its next session for the rest of the semester. It is our
final project for CS 501 (Mobile Application Development) in Fall 2026.

## Status

This is the app for our final submission (December 8, 2026).

| | Features |
|---|---|
| **Done** | Sign in with a verified @bu.edu Google account. Discover upcoming and ongoing pods, grouped by day, with search, filters and walking times. Create a pod for 2 to 50 people, with suggested buildings and meeting points. Join and leave a pod; the host can cancel it, and anyone else can report it, and block people going. On a pod, the people going can mark themselves Here or Running late, the host can leave a one-line note, and both update live while the pod is open; while it's happening, the host can start a shared focus timer (25 or 50 minutes of focus, or a 5 or 10 minute break) that everyone going counts down together; a pod you're going to can be added to your calendar. Groups: the pod's host keeps it as a group until the semester ends (in Boston time, spring runs December 20 to May 15, summer May 16 to August 31 and fall September 1 to December 19), with invites, group chat (new messages show as a dot on the Chat tab and a line on the group's card), and proposing, voting on and scheduling the next session, which then shows on the group's Plan; members can report a message and block someone. Two members can chat privately inside the group, from the Members tab or a group message's menu: whoever starts it sends one message and waits for a reply, and the chat is deleted, not kept, when either of them ends it, leaves or blocks the other, or when the group is disbanded or the semester ends; a new private message shows as a dot on the Members tab and a line on the group's card. A Members tab lists who's in the group with the host marked; members can leave, and the host can hand the role to another member (leaving once they accept; the request also shows on that member's group card) or disband the group. Profile shows this semester's pods, hours and groups, the next pod, an appearance choice (follow the phone, light or dark), reminders before a pod starts (10, 25, 40 or 60 minutes ahead, or any time from 1 minute to a day under Other; off by default), blocked people, advice on meeting safely, the terms and deleting the account. After signing in, each user agrees to short terms and rules before using the app. Pods and groups stay readable offline. App data is left out of backups and device transfer. |
| **Next (after Dec 8)** | A group invite link, so groups can grow past the pod they came from, then breakout pods for different topics within one group session. |
| **Deferred** | A board for asks and offers, matching people by courses and free time, push notifications from the server. |

### Known limitations

- A group lasts only the semester it was kept in, then it's read-only. To keep studying together, the
  host keeps a pod from the new semester as a new group.
- Semesters use the same dates every year, not BU's academic calendar, so they can be a few days off
  from when classes and exams start and end.
- A group can only shrink: the people invited are the ones in the pod it was kept from.
- A session a group schedules is a public pod, so other BU students can see it on Discover and join.
- Blocking someone hides their messages and the pods they host for you only, except pods you're already going to.
  They stay in the group, still see your messages and pods, and can still join your pods.
- Private chats have no notifications: a new message shows only when the app is open. Once a private
  chat is ended, the same two people can't start another in that group.
- Without a server, a private chat's messages are deleted by the app of either person, the next time it
  runs and sees the chat is gone. If neither opens the app again, the messages stay on the server, where
  the rules let no one read them. The empty marker of an ended chat is never deleted. A Firestore TTL
  policy on `expiresAt` would clean both up, but it needs billing, which the project doesn't have.
- A reminder can come up to 10 minutes before the time you chose, since exact alarms need another permission.
  It can still be late if you join within 10 minutes of the reminder time, or if the phone has lain untouched for
  a long time, such as overnight.
- A reminder can still come for a pod that was canceled if the phone is offline. That can also happen before
  Android 12 when the phone has been asleep, because Android keeps the app off the network.

## Team

| | Role |
|---|---|
| Jimmy He ([@jimmyhe05](https://github.com/jimmyhe05)) | Product and Android UI: UX, Compose screens, navigation, design system |
| Shuxun Zhou ([@ShuxunZhou](https://github.com/ShuxunZhou)) | Backend and data: Firebase Auth and Firestore, security rules, the data layer |

The scrum master rotates weekly. Both of us work across the whole app.

## Architecture

The app follows MVVM with a single source of truth on the device. Screens never talk to Firestore
directly: they show what Room has, and the repository keeps Room in sync with Firestore.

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
        AM["AlarmManager<br/>pod reminders"]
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
    AC[AppContainer] -- "user, pods, reminder setting" --> AM
```

- **Reading pods.** Discover collects a Room `Flow`. A refresh fetches pods that haven't ended from
  Firestore and upserts them into Room, so the list updates on its own and still shows cached pods offline.
  It runs when Discover opens and when you pull the list down (TalkBack offers it as a Refresh pods action).
  An open pod also has a live listener, so quick states and the host's note change as people set them.
- **Creating a pod** saves it to Room first and then hands it to Firestore, which queues the write until
  the network is back.
- **Joining, leaving and canceling** run as Firestore transactions against the server's copy of the pod
  (someone else may have taken the last spot). Room changes only after the server agrees.
- **Groups and chat** use live Firestore listeners that write into Room, and the screens read Room. A message
  is saved as sending first, queues offline, and can be retried if the server refuses it. Keeping a pod,
  invites, proposals, votes and scheduling are transactions. While the Groups tab is open it also listens to
  each group's newest message only, so a card can say there are new ones; when each chat was last read is
  kept in Room, as the server time of its newest message, never the phone's clock.
- **Reminders** are worked out from the user, the pods in Room and the setting in DataStore, then kept as
  one alarm for the next one. The alarm can wake the phone. When it goes off, a short expedited job
  (Android 12 and up) gets the app network access even while the phone sleeps, and `ReminderCoordinator`
  checks the pod again, shows what's due and sets the next. Offline, it shows what's stored on the phone
  after five seconds. Restarting the phone clears alarms, so the app sets it again then.
- **Private chats** follow the group chat's pattern with their own listener. A chat is gone once it's ended
  or either person is no longer in the open group; the app then deletes its messages on the server and
  on the phone, and tries again on its next run until the server agrees.
- **Deleting an account** runs step by step from the app (`FirebaseAccountRepository`), the sign-in last, so
  one that stops partway can be finished from Profile.
- **The terms** (`ui/terms`) open over the whole app after sign-in until the user agrees or signs out. The phone
  saves which account agreed to which version; raise `TERMS_VERSION` when they change to ask everyone again.
- **Google Play's reviewers** sign in with an email and password from the bottom of Profile. `FirestoreRoot`
  points them at `review/sandbox`, which `FirestoreReviewSandbox` fills with the sample pods, groups and chats.
- **Signing out** deletes cached pods, groups, chat and private chats from the phone.
- **Who may do what** is enforced twice: in the app, and in [`firebase/firestore.rules`](firebase/firestore.rules),
  which only lets verified @bu.edu users read pods, limits each user to adding or removing themselves, and
  keeps a group and its chat to the people in it.

Dependencies are wired by hand in [`AppContainer`](app/src/main/java/com/reconvene/AppContainer.kt). Without
Firebase settings it swaps in sample pods and groups and turns sign-in off, so the app builds and runs anywhere.

### Code layout

All code is under `app/src/main/java/com/reconvene/`.

| Package | What it holds |
|---|---|
| `data/model` | `Pod`, `Group`, `PodMember` and the rules for joining, canceling, handing over and disbanding |
| `data/local` | Room database, entities, DAOs and type converters |
| `data/remote` | Firestore data source, document mapping, and the sample-data fakes for pods and groups |
| `data/repository` | `OfflineFirstPodRepository` and `OfflineFirstGroupRepository`, which sync Room with the remote |
| `data/location` | The phone's location for walking times, and the list of campus buildings |
| `data/reminders` | Which pods to remind about, the alarm and the notification |
| `data/settings` | Appearance and reminder settings in DataStore |
| `data/auth` | Firebase Auth repository and the @bu.edu account check |
| `ui/discover`, `ui/create`, `ui/pod`, `ui/groups`, `ui/group`, `ui/profile` | The screens, with their ViewModels and UI state |
| `ui/navigation` | Type-safe routes and the bottom navigation tabs |
| `ui/theme`, `ui/components` | Colors, type, shapes and shared composables |

### Tech stack

Kotlin, Jetpack Compose with Material 3, Navigation Compose, ViewModel with `StateFlow`, Kotlin coroutines
and Flow, Room, DataStore, Cloud Firestore, Firebase Auth, Credential Manager with Sign in with
Google, and kotlinx.serialization. Versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

## Build and run

You need Android Studio with its bundled JDK (or JDK 21 or newer), and a device or emulator running
Android 8.0 (API 26) or newer.

```bash
git clone https://github.com/jimmyhe05/reconvene.git
cd reconvene
./gradlew assembleDebug
```

Or open the folder in Android Studio and run the `app` configuration. Building from the command line needs
the Android SDK: Android Studio writes its location to `local.properties` when it opens the project, or set
`ANDROID_HOME`.

A fresh clone builds and runs without any Firebase setup. The app then shows sample pods and groups, sign-in is
turned off, and you create and join pods as a local "You". Nothing leaves the device, and the samples start
over each time the app does.

To use the real backend with BU sign-in, follow [`firebase/README.md`](firebase/README.md). It walks through
creating the Firebase project, registering your debug certificate, putting four values in `local.properties`,
and publishing the security rules.

### Demo build

`./gradlew assembleDemo` makes a version anyone can try without a BU account: the release build on the sample
pods and groups. It never gets the Firebase settings and has no internet permission. It installs next to the
real app as Reconvene Demo, and the texts it changes are in `app/src/demo`.

[`site/try`](site/try) is its download page, online at <https://www.jimmyhe05.com/reconvene/try/>. The page
expects the app beside it, where Git ignores it:

```bash
./gradlew assembleDemo && cp app/build/outputs/apk/demo/app-demo.apk site/try/reconvene-demo.apk
```

Without a release key, the debug key of the computer that builds it signs it. When the key changes, people
have to uninstall the old demo before they can install the new one.

To publish a new demo, copy `site/` to the personal site as in [`firebase/README.md`](firebase/README.md).

### Release build

The release build is shrunk and optimized with R8 (about 5 MB, down from 16 MB). To sign it:

1. Create an upload key in Android Studio with Build → Generate Signed App Bundle or APK → Create new.
   Save it outside the repository, for example `~/keystores/reconvene-upload.jks`, and keep the file and its
   passwords backed up: Git ignores `*.jks` and `*.keystore`, so nothing else has a copy.
2. Add these lines to `local.properties` (or set `RECONVENE_STORE_FILE`, `RECONVENE_STORE_PASSWORD`,
   `RECONVENE_KEY_ALIAS` and `RECONVENE_KEY_PASSWORD` on a build machine):

   ```properties
   release.storeFile=/Users/you/keystores/reconvene-upload.jks
   release.storePassword=...
   release.keyAlias=upload
   release.keyPassword=...
   ```

3. Register the key's SHA-1 and SHA-256 in Firebase the same way as the debug certificate in
   [`firebase/README.md`](firebase/README.md), or Google sign-in fails on the release build:

   ```bash
   keytool -list -v -keystore ~/keystores/reconvene-upload.jks -alias upload
   ```

4. Build:

   ```bash
   ./gradlew assembleRelease    # app/build/outputs/apk/release/app-release.apk, to install directly
   ./gradlew bundleRelease      # app/build/outputs/bundle/release/app-release.aab, for Google Play
   ```

Raise `versionCode` (and `versionName`) in `app/build.gradle.kts` for each upload; Google Play refuses a `versionCode`
it has already seen.

Without step 2 the release APK is built unsigned. Keep each build's
`app/build/outputs/mapping/release/mapping.txt` with the release, since it turns R8's renamed classes in a
crash trace back into ours. A release build is signed with a different key from a debug build, so Android
won't install one over the other: uninstall the app first, then sign in again. On Google Play, also register
the fingerprints of the Play app signing key, shown in Play Console under Test and release → App integrity.

Drafts of the store listing, screenshots, Data safety answers and tester guide are in [`store/`](store/README.md).

## Tests

```bash
./gradlew testDebugUnitTest            # unit tests on the JVM
./gradlew connectedDebugAndroidTest    # instrumented tests on a running emulator or device
```

- **Unit tests** (`app/src/test`) cover the pod and group rules, the @bu.edu check, Firestore document
  mapping, the repositories' sync and error handling, settings, reminders, and the ViewModels.
- **Instrumented tests** (`app/src/androidTest`) cover the Room DAOs against an in-memory database and
  every screen with Compose UI tests, including state kept across rotation.
- **Accessibility**: `AccessibilityAuditTest` runs Google's Accessibility Test Framework on the main screens
  in light and dark, and fails on a missing label, a touch target that's too small or text with too little
  contrast. Screens were also checked by hand on a 320dp-wide phone at 2x text.
- **Security rules** are tested on the Firestore emulator with the tests in
  [`firebase/rules-test`](firebase/rules-test); see [`firebase/README.md`](firebase/README.md).
- **CI** ([`.github/workflows`](.github/workflows)) builds the app and runs the unit tests and lint on every
  pull request and every push to `main`. The instrumented and rules tests are run by hand.

Note that `connectedDebugAndroidTest` uninstalls the app when it finishes, which signs you out on that device.

## Privacy and security

- Only verified @bu.edu Google accounts can sign in, and the Firestore rules check this on the server too.
  The one exception is a review account for Google Play, listed by hand in the Firebase console. It works in
  its own area with made-up people: it can't reach students' data, and students can't reach its area.
- A pod stores its host's and members' Google display names and Firebase user ids, nothing else about them.
  Location is read on the phone only when someone taps Nearest first, to show walking times; it is
  never stored or sent.
- A group stores its members' names and ids, its chat and its proposals. Only its members can read the chat.
  Members can report a message, any signed-in user but the host can report a pod, and anyone can block someone
  from a group chat or a pod. Only the reporter and we (in the Firebase console) can read a report. Cached
  groups and chat leave the phone on sign-out.
- A private chat stores the two people's names and ids and its messages. Only those two can read it, the
  rules close it as soon as either leaves or the group closes, and its messages are deleted then. A report
  keeps a copy of the message's text so it can be reviewed after the chat or its author's account is gone.
- Deleting an account from Profile removes the person's name from pods, groups and chats, and deletes their
  messages, private chats, block list and sign-in. Reports are kept with the text that was reported, and so
  are random ids that no longer lead to an account. A name someone else saved in their own block list stays.
- Quick states and the host's note are stored on the pod, so any signed-in BU user who can see the pod
  can see them. Leaving a pod clears the leaver's state. Add to calendar hands the pod to the phone's
  calendar app; Reconvene doesn't read or write the calendar itself.
- Reminders are scheduled on the phone with an alarm from the pods already synced there; nothing is
  sent to a server to notify the user. The app asks for permission to notify only when reminders are turned on.
- The app opts out of Android backup and device-to-device transfer, so cached pods and the signed-in
  session stay on the phone they were made on.
- Firebase settings live in `local.properties`, and `google-services.json` is gitignored. Neither is
  committed. Demos use test pods, not real student data.

## Generative AI use

- We used Claude Code (Anthropic) as a pair programmer to help write and review code, tests and docs,
  and Codex to review most pull requests.
- We designed each feature ourselves, and read, tested and reviewed every change before merging. CI
  must pass on every pull request.
- We keep a log of AI suggestions, with whether we kept or rejected each one and why.

## Outside resources and licenses

- Fonts: [IBM Plex Sans and IBM Plex Mono](https://github.com/IBM/plex), under the SIL Open Font
  License 1.1. The license text is in [`licenses/`](licenses).
- Icons: the users and back icons match [Lucide](https://lucide.dev) (ISC License), and the alert icon closely
  follows [Feather](https://feathericons.com) (MIT License), which Lucide is based on. Both license texts are
  in [`licenses/Lucide-LICENSE.txt`](licenses/Lucide-LICENSE.txt). The other icons and the design system
  follow our own Study Pod prototype.
- Libraries, pulled in through Gradle: AndroidX and Jetpack Compose (including Room, DataStore
  and Credential Manager), Kotlin coroutines, kotlinx.serialization and Cloud Firestore are under the Apache
  License 2.0. Firebase Auth and the Google ID library are under the Android Software Development Kit License.
