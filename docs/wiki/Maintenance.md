# Maintenance

What to keep an eye on when nothing is broken. Epoch has few moving parts, so this is a short list.

## Each release

1. `tools/check.sh --e2e` passes.
2. `CHANGELOG.md` says what changed, in words a user would understand.
3. The wiki page for anything that changed is up to date.
4. If screens changed: `python3 tools/update_screenshots.py` after the walkthroughs.
5. Install the release build on a real phone and try the thing you changed, plus one add, one edit and one delete. The tests can't try the widget on a real home screen, the Quick Settings tile, or Android's folder picker.

[Releasing](Releasing.md) has the steps for publishing.

## Once or twice a year

### Android's target version

Google raises the Android version that apps should target every year. Epoch isn't on the Play Store, so nothing forces the change, but newer phones show a warning when installing apps that target a very old version.

In `android/app/build.gradle.kts`, `compileSdk` and `targetSdk` are both 35 (Android 15). To raise them: install the new SDK platform, change both numbers, build, run the tests, and read Android's behaviour-changes page for that version. The parts of Epoch most likely to be affected are folder access (`data/SyncFolder.kt`), the widget and the tile.

`minSdk` is 26 (Android 8). Raising it drops support for older phones; there's no reason to unless a library requires it.

### Updating dependencies

Everything is pinned to an exact version, so nothing changes until you change it.

| What | Where the version is | How to check after updating |
|---|---|---|
| Gradle | `android/gradle/wrapper/gradle-wrapper.properties` | `./gradlew testDebugUnitTest assembleRelease` |
| Android Gradle plugin, Kotlin, Compose compiler | `android/build.gradle.kts` | same. These three have to be compatible with each other and with Gradle; update them together and check the Android Gradle plugin's compatibility table |
| Android libraries (Compose, lifecycle, DataStore, ...) | `android/app/build.gradle.kts`, under `dependencies` | same, then try the app on a phone |
| Robolectric, Roborazzi (tests only) | same file | the tests. Robolectric decides which Android versions tests can run as; the tests use 34 (`@Config(sdk = [34])`) |
| Playwright (browser walkthrough only) | `web/package.json` | `npm run e2e` |
| Lucide icons | `web/package.json`, and the version named in `tools/gen-icons.mjs` | `npm run icons`, then look at the diff: icons are sometimes redrawn or renamed between versions |
| GitHub Actions | the `uses:` lines in `.github/workflows/*.yml` and `tools/publish-apk.yml` | push and watch the run |

The app itself ships with no JavaScript dependencies at all and only Google's AndroidX libraries on Android. There's no need to update for its own sake. Update when something stops working, when a security fix affects a library Epoch uses, or when raising the target version requires it.

Update one thing at a time, and run `tools/check.sh --e2e` between each.

### The signing key

Every release is signed with one key, and Android refuses to install an update signed with a different one. If the key or its password is lost, every user has to uninstall and reinstall.

- Keep two copies in two places, neither of them in the repository.
- Once a year, check you can still build a signed release (`tools/drop-release.sh` checks the signature before publishing anything).
- The key's fingerprint is in [Releasing](Releasing.md#the-signing-key).

## Things that can break on their own

| What | Why | Where to look |
|---|---|---|
| The update check | GitHub changes its API, or the repository is renamed or moved | `data/UpdateChecker.kt`. It fails quietly: the app keeps working and just doesn't announce updates |
| Folder access on Android | A new Android version changes the Storage Access Framework, or a phone maker's file manager behaves differently | `data/SyncFolder.kt`, which already has fallbacks for providers that don't support appending |
| The browser page | Chrome changes the File System Access API | `web/src/store.js`. Firefox and Safari don't support the API at all; the page says so on start-up |
| The widget | Launchers differ in how they size and draw widgets | `res/layout/widget_epoch.xml`, `res/xml/epoch_widget_info.xml` |
| The GitHub build | Their runners or an action version change | The run's log. A failure where every Android test fails at `MavenArtifactFetcher` is a download problem; re-run it |

## Known limits

These are deliberate trade-offs or unfinished edges. They're listed so they aren't mistaken for mysteries.

- **The logic is written twice.** `core.js` and `Ledger.kt` are separate copies kept in step by the parity check. Sharing one implementation would need a cross-platform toolchain, which would be a bigger maintenance burden than the duplication.
- **A few files are long.** `app.js`, `Ledger.kt`, `core.js` and `BudgetViewModel.kt` are each one file on purpose: the two cores are easier to keep identical as single files with the same order, and the page has no build step that could stitch modules together. Each starts with a contents list.
- **Screen text is in the code**, not in a strings file, and only in English. Translating the app would mean pulling the text out on both sides first.
- **The currency is fixed** to dollars with two decimals (`formatMoney`).
- **Test data is stored twice** (`web/test/` and the Android test resources). A check keeps the copies identical.
- **Logs grow forever.** They're split by month, so each file stays small and old months are only read for the Year view, carry-over and exports. A household's entries for a year are well under a megabyte.
- **The browser page only works in Chromium-based browsers**, because it needs the File System Access API.
- **Plan files are last-writer-wins.** If two people edit the same month's plan at the same moment before syncing, Syncthing keeps one and saves the other as a conflict copy, and Epoch shows a banner. Spending logs can't conflict; plans can.

## If you stop maintaining it

The files are plain text and documented in [File format](File-Format.md). Nothing about a user's budget depends on the app continuing to exist, on a server, or on an account. An export to CSV (Settings → Export) or a backup zip (Settings → Backup) can be opened anywhere.
