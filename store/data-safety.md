# Data safety and other app content answers

Drafts for Play Console → App content. They follow what the app does today and must match
[`../site/privacy/index.html`](../site/privacy/index.html). If the app starts collecting something new, change both.
You submit these forms and are responsible for them, so read each answer first.

## Data safety

**Does your app collect or share any of the required user data types?** Yes

**Is all of the user data collected by your app encrypted in transit?** Yes. Firebase uses HTTPS.

**Do you provide a way for users to request that their data is deleted?** Yes. In the app: Profile → Delete
account. On the web: <https://www.jimmyhe05.com/reconvene/delete-account/>.

### Collected

"Collected" means it leaves the phone. Nothing here is only processed for a moment, so answer No to
"processed ephemerally" each time.

| Google's data type | What it is in Reconvene | Required or optional | Purposes to tick |
|---|---|---|---|
| Personal info → Name | Name from the Google account | Required | App functionality, Account management |
| Personal info → Email address | BU email, to check the person is at BU | Required | App functionality, Account management |
| Personal info → User IDs | Firebase user ID | Required | App functionality, Account management |
| Personal info → Other info | Link to the Google profile picture. Google sends it at sign-in; the app doesn't use it | Required | Account management |
| Messages → Other in-app messages | Group and private chats | Optional | App functionality |
| App activity → Other user-generated content | Pods, host notes, group names, proposed sessions, reports | Optional | App functionality; Fraud prevention, security, and compliance (for reports) |
| App activity → Other actions | Joining, voting, Here or Running late, the block list | Optional | App functionality |

### Shared

Answer **No** for every type. Google Firebase stores the data for us as a service provider, which Google doesn't
count as sharing. Other students see pods and messages because the person chose to post them.

### Not collected

| Data type | Why |
|---|---|
| Precise and approximate location | Read only after someone taps Nearest first, used on the phone for walking times, never sent |
| Crash logs, diagnostics, app interactions | No analytics or crash reporting is included |
| Device or other IDs | Firebase's documentation lists none for the two parts we use, Authentication and Firestore |
| Everything else (contacts, photos, files, payments, health, calendar) | Not used. Add to calendar opens the calendar app |

**Two answers to think about**

- **IP address.** Firebase Authentication records it to prevent abuse. The form has no box for it, and it counts
  as location only if it's used to work out where someone is, which we don't do. The privacy policy mentions it.
- **Profile picture link.** Listing it is the careful choice, since it's stored with the account.

## The other forms

| Form | Answer |
|---|---|
| Privacy policy | <https://www.jimmyhe05.com/reconvene/privacy/>, also linked from Profile |
| Ads | No, the app has no ads |
| Sign-in details (may be called App access) | Some of the app needs a sign-in. See below |
| Target audience | 18 and over only. Don't turn on Restrict Minor Access: some first-year students are 17 and couldn't install it |
| News, government, health, financial features | No to each, if asked |
| Advertising ID | No, the app doesn't use one |
| Location permission, if asked | Only while the app is open, never in the background |

### Sign-in details for Google's reviewers

First create the reviewer account, following "The Google Play review account" in
[`../firebase/README.md`](../firebase/README.md). Type the email and password straight into Play Console and
never into this project, which is public. Then paste:

> Students sign in with a verified @bu.edu Google account, which reviewers can't have. Please use the reviewer
> sign-in: open Profile, scroll down, tap "Google Play reviewer sign-in", and enter the email and password given
> here. Read the terms, tap More, then tap I agree. You'll be in a separate area with sample people, where you
> can try the whole app. To see account deletion, open Profile and tap Delete account. For a reviewer this empties the
> sample area and signs out, and the same details keep working.

### Content rating

The questionnaire is only shown inside Play Console, so its wording may differ. Answer from these facts:

| Topic | Answer |
|---|---|
| Kind of app | Not a game. If social or communication is offered as a category, choose it, because people can chat |
| Violence, sexual content, drugs, gambling, strong language | None from us |
| Can people talk to each other or share content? | Yes: group chat, private chat and pods |
| Can people report or block others? | Report pods and messages; block people from a pod or a group chat |
| Does the app show someone's location to others? | No. A pod shows the campus building its host typed, never where a person is |
| Can people buy anything? | No |
