# Google Play drafts

Everything to paste into Play Console if we decide to publish. Nothing here has been sent to Google.

| | |
|---|---|
| [`listing/`](listing/README.md) | Name, descriptions, release notes and which image goes where |
| [`images/`](images) | Icon, feature graphic and six screenshots |
| [`data-safety.md`](data-safety.md) | Data safety, reviewer sign-in, audience and content rating answers |
| [`tester-guide.md`](tester-guide.md) | The 14-day closed test: invitation, tasks and questions |

Google's rules were checked on December 22, 2026. Check them again before submitting.

## Before you can submit

- [ ] Publish the Firestore rules and index to the live project, before anyone installs this version
- [ ] Create the reviewer account
- [ ] Create the Play developer account, which has a one-time fee
- [ ] Build the signed bundle (`./gradlew bundleRelease`), upload it, then register the Play signing key's
      fingerprints in Firebase, or Google sign-in fails
- [ ] Try real BU sign-in with the version installed from Google Play

The steps are in [`../firebase/README.md`](../firebase/README.md) and the release section of
[`../README.md`](../README.md).
