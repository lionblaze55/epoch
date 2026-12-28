# Building and testing

Everything here runs on your own machine. No phone or emulator is needed for the tests.

## The short version

```sh
tools/check.sh           # every check: wiki links, web tests, web build, shared test data, Android tests
tools/check.sh --e2e     # the same, plus the browser walkthrough
```

GitHub runs the same checks on every push (`.github/workflows/build.yml`).

## The browser page

You need Node 20 or newer.

```sh
cd web
npm install        # once; installs the two test tools (playwright-core, lucide-static)
npm test           # core tests and the parity check
npm run build      # → dist/Epoch.html, a single file you can open from disk
npm run golden     # rewrite test/golden/ after an intended change to the shared logic
npm run e2e        # build, then the browser walkthrough → shots/*.png
npm run perf       # timings for view switches, slider drags and reloads
npm run icons      # regenerate the icons for both apps
```

While developing, open `web/src/index.html` directly in Chrome and reload after each edit. `dist/Epoch.html` is only needed for the walkthrough and for releases.

The page itself has no dependencies and no build tooling beyond `build.mjs`, which inlines the scripts and styles into one file and writes a Content Security Policy that pins each script by its hash and blocks all network requests. That's why you can't edit `dist/Epoch.html` by hand: the hashes would no longer match and the browser would refuse to run it.

## The Android app

You need JDK 17 and the Android SDK (platform 35). Tell Gradle where the SDK is with `android/local.properties` (`sdk.dir=/path/to/Sdk`) or the `ANDROID_HOME` variable.

```sh
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/; installs alongside the released app, not over it
./gradlew assembleRelease      # optimised; the one to judge speed on
./gradlew testDebugUnitTest    # all tests
./gradlew testDebugUnitTest --tests app.epoch.budget.ParityTest    # one test class
```

Debug builds are several times slower than release builds. Without a signing key, release builds are signed with the debug key, which is fine on your own phone; see [Releasing](Releasing.md#the-signing-key).

Test reports are in `android/app/build/reports/tests/testDebugUnitTest/index.html`.

## What the tests are

| Test | Where | What it proves |
|---|---|---|
| Core tests | `web/test/core.test.js` | The shared logic does what the specification says: merging, carry-over, torn lines, undo, restore, CSV, zip |
| Parity check | `web/test/core.test.js` and `android/.../ParityTest.kt` | `core.js` and `Ledger.kt` give identical results |
| Browser walkthrough | `web/test/e2e.mjs` | The built page works end to end in a real browser, against a real folder |
| Android walkthrough | `android/.../WalkthroughTest.kt` | The real app works end to end, screen by screen |
| Storage test | `android/.../SyncFolderTest.kt` | Reading, appending and writing through Android's storage framework |
| Performance test | `android/.../PerfTest.kt` | Reloads and saves don't make more storage calls than they should |
| Update checker test | `android/.../UpdateCheckerTest.kt` | Version comparison and reading GitHub's reply |

The Android tests run on the JVM using Robolectric, which provides a working copy of Android, including Compose rendering. The first run downloads that copy, which is large, and needs the internet.

## The parity check

The two apps each have their own copy of the budget logic, and they must agree. The parity check is how that's guaranteed.

- `web/test/parity.js` has a function, `dump()`, that runs everything the cores share (month views, year views, both CSV exports, device summaries, restore planning, the file writers, the keypad calculator, icon guessing) over a folder of budget files and prints the results as text.
- `ParityTest.kt` has the same `dump()` written in Kotlin.
- `web/test/golden/` holds the expected output for eight cases: different folders, dates and months.
- `npm test` fails if `core.js` doesn't produce the golden files. `./gradlew testDebugUnitTest` fails if `Ledger.kt` doesn't. If both pass, the two agree.

When you change the shared logic on purpose:

```sh
cd web
npm run golden               # rewrite the golden files from core.js
git diff test/golden         # read it: it should show the change you meant, and only that
cd ../android
./gradlew testDebugUnitTest  # now Ledger.kt must match
```

When you add something new to the cores, add a line for it to `dump()` in **both** files, or it isn't being compared.

To add a case, put a folder of budget files under `web/test/parity/` and add it to `CASES` in `parity.js` and `cases` in `ParityTest.kt`.

## Test data

| Folder | What it is |
|---|---|
| `web/test/fixture/` | A small household: November and December 2026, a phone and a laptop, two people. It deliberately contains a Syncthing conflict copy and a half-written log line, so the warning banners show |
| `web/test/year-history/` | January to November 2026 for the same household, for the Year view. Generated by `node test/make-year-history.mjs` |
| `web/test/parity/` | Three more folders used only by the parity check |
| `android/app/src/test/resources/fixture`, `year-history` | Copies of the first two, for the Android walkthrough |

The copies must stay identical. `tools/check.sh` and the GitHub build compare them. After changing a fixture or regenerating the history, copy it across:

```sh
cp -r web/test/fixture web/test/year-history android/app/src/test/resources/
```

### The date in tests

The test data is set in late 2026, so the tests pin "today" to **16 December 2026** instead of using the real date. Otherwise they'd start failing as soon as the calendar moved on.

- Android: `TestClock.pin()` in each test's `@Before` replaces `Now.date` and `Now.millis` (see `core/Now.kt`).
- Browser walkthrough: Playwright's clock is set before the page loads.
- Core tests and the parity check pass the date in explicitly.

If you write app code that needs the date or time, get it from `Now` on Android. In the shared logic, take it as a parameter like the existing functions do.

## The walkthroughs

Both walkthroughs do the same thing: start with the fixture folder, go through every screen the way a person would, check what happened in the files, and save a screenshot at each step.

- **Browser:** `npm run e2e` drives `dist/Epoch.html` in Chrome. The browser's folder picker can't be automated, so the test replaces it with one that reads and writes a real folder on disk (`web/.e2e-folder/`). Everything else is the page's own code. Set `CHROME_PATH` if Chrome isn't found.
- **Android:** `WalkthroughTest` runs the real UI under Robolectric against a real folder on disk, through a stand-in storage provider (`TestDocsProvider`). Screenshots go to `android/build/test-out/android-screens/`.

### Adding to a walkthrough

Add steps where the feature belongs in the flow. A good step does three things: performs the action through the UI, waits for the result, and checks it in the data, not only on screen.

- Browser: `await page.click(...)`, `await page.waitForSelector(...)`, then read the folder with the helpers already in the file and `throw` if it's wrong. `await shot(page, '57-my-feature')` saves a screenshot.
- Android: `compose.onNodeWithTag("my-tag").performClick()`, `waitFor("what you're waiting for") { ... }`, `assertEquals(...)`, `shot("57-my-feature")`. Give the element a `Modifier.testTag("my-tag")` so the test can find it.

Screenshot names start with a number, which sets their order in `docs/SCREENSHOTS.md`.

## When a test fails

| What you see | What it means |
|---|---|
| `core.js no longer matches test/golden/…` | The shared logic's output changed. If you meant it, run `npm run golden` and port the change to `Ledger.kt`. If you didn't, you've changed behaviour by accident; the message shows the line |
| `Ledger.kt no longer matches web/test/golden/…` | `Ledger.kt` and `core.js` disagree. The message shows the golden line and what `Ledger.kt` produced. Look at the function that produces that line in both files |
| A walkthrough times out waiting for something | The element wasn't found or the action didn't have its effect. Look at the last screenshot saved before the failure. Often a label or test tag was renamed |
| Every Android test fails at `MavenArtifactFetcher` | The Android test runtime couldn't be downloaded. Check the connection and run again |
| `Shared test data differs` | The fixture copies have drifted apart. Copy them across as shown above |
| A test passes locally but fails on GitHub | Usually a download failure on their side; open the run and re-run the failed job. If it keeps failing, it's real |

## Website, wiki and screenshots

GitHub Pages serves the `docs/` folder on `main`.

```sh
pip install markdown pillow          # once
python3 tools/build_site.py          # rebuild docs/app/, the version on the home page, and the wiki pages
python3 tools/check_docs.py          # every link between wiki pages resolves
python3 tools/update_screenshots.py  # after running both walkthroughs: refresh docs/screenshots/
```

- `docs/index.html` is the home page. Edit it by hand and open it in a browser to preview.
- The wiki is the Markdown in `docs/wiki/`. `build_wiki.py` turns each page into an HTML page beside it, using `tools/wiki-template.html`. Commit both the `.md` and the `.html`.
- The **Website** workflow runs `build_site.py` after every release and commits the result, so the version number and download size stay current by themselves.
