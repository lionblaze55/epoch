# Developer guide

This is the place to start if you want to change Epoch. It's written for one person working alone: everything you need to build, understand, change and release the app is in the repository and described in these pages.

| Page | Read it when |
|---|---|
| Developer guide (this page) | First. Setup, the rules, and where to find things |
| [Architecture](Architecture.md) | You want to know why it's built this way |
| [Code tour](Code-Tour.md) | You're looking for the file that does something |
| [Changing and extending](Changing-and-Extending.md) | You're about to add or change something; step-by-step recipes |
| [Building and testing](Building-and-Testing.md) | You need to build, run a test, or a test failed |
| [Releasing](Releasing.md) | You're ready to publish a version |
| [Maintenance](Maintenance.md) | Nothing is broken; this is what to keep an eye on |

The pages under **How it works** ([How sync works](How-Sync-Works.md), [File format](File-Format.md), [Budget maths](Budget-Maths.md)) are the specification. The code is expected to do what they say.

## What Epoch is, in one minute

Epoch is two apps and no server:

- an **Android app** (Kotlin and Jetpack Compose), in `android/`
- a **browser page** (plain JavaScript, one HTML file when built), in `web/`

Both read and write the same small text files in a folder that the user shares between devices with Syncthing. Each app has its own copy of the budget logic (`Ledger.kt` and `core.js`), and a test called the parity check makes sure the two copies always give the same answers.

There is no database, no account, no backend and no framework on the web side. The whole thing is about 7,500 lines of Kotlin and 4,000 of JavaScript, tests aside.

## What you need

| Tool | Version | For |
|---|---|---|
| Git | any | everything |
| Node.js | 20 or newer | the browser page and its tests |
| JDK | 17 | the Android app |
| Android SDK | platform 35 and its build-tools | the Android app. Android Studio installs it for you |
| Python | 3.9 or newer, with `pip install markdown pillow` | the website, wiki and screenshot scripts |
| Chrome or Chromium | any recent | only for the browser walkthrough |

You don't need a phone or an emulator to run the tests. You do need one to try the real app.

## Your first hour

```sh
git clone https://github.com/lionblaze55/epoch.git
cd epoch

# 1. The browser page
cd web
npm install          # test tools only; the page itself has no dependencies
npm test             # the core tests and the parity check
npm run build        # makes dist/Epoch.html; open it in Chrome
cd ..

# 2. The Android app
cd android
echo "sdk.dir=/path/to/Android/Sdk" > local.properties    # or set ANDROID_HOME
./gradlew testDebugUnitTest     # all Android tests, no device needed
./gradlew assembleDebug         # app/build/outputs/apk/debug/
cd ..

# 3. Everything at once, the way you'd check before pushing
tools/check.sh
```

To work on the Android app, open the `android/` folder (not the repository root) in Android Studio.

To try the browser page while editing, open `web/src/index.html` straight from disk in Chrome. There's no build step in development; reload the page to see a change. Point it at a scratch folder, not your real budget. `web/test/fixture/` is a ready-made one: copy it somewhere first, because the page writes to the folder you choose.

## The rules

These five rules are what keep people's budgets safe. Each has a reason, and breaking one usually doesn't show up until two devices disagree.

1. **Change both cores together.** `web/src/core.js` and `android/.../core/Ledger.kt` must give identical results, because phones and browsers share the same files. Every function in one has a twin of the same name in the other. The parity check fails if they drift; see [Building and testing](Building-and-Testing.md#the-parity-check).

2. **A device only writes its own log.** Spending goes into `tx-<this device>-<month>.jsonl` and nowhere else. Changing or deleting someone else's entry is done by adding an `edit` or `delete` line to your own log. This is why Syncthing never has a conflict to resolve. (The one deliberate exception is Settings → Devices, which removes an old device's files after copying them.)

3. **Logs are only ever added to.** Never rewrite or remove a line. Undo, edits and deletes are all new lines. A half-written last line must be tolerated when reading and healed when appending.

4. **Never break existing files.** Someone's phone may be a year out of date. New fields need defaults, readers must ignore fields they don't know, and nothing may be renamed: field names, category icon names (`cart`, `paw`), file name patterns, settings keys. If a change can't be made compatibly, it's a new major version; see [File format](File-Format.md).

5. **No network, apart from the update check.** The Android app makes one kind of request (GitHub's public release list, in `data/UpdateChecker.kt`). The browser page makes none, and its Content Security Policy enforces that. No analytics, no crash reporting, no web fonts. Budget data never leaves the device.

Two smaller ones:

- **Money is whole cents.** Amounts are integers everywhere except at the edge of a file. Never add or compare dollars as fractions.
- **Ask `Now` for the date** (Android). Code that calls the system clock directly works in the app but breaks tests when the calendar moves on.

## Where things are

```
android/     the Android app             → open this folder in Android Studio
web/         the browser page            → src/ is the code, test/ the tests
docs/        the website and this wiki   → GitHub Pages serves this folder
tools/       scripts: checks, icons, site, screenshots, releasing
.github/     the three GitHub workflows
CHANGELOG.md what changed in each version; becomes the release notes
```

[Code tour](Code-Tour.md) goes through every file.

## I want to...

| I want to | Go to |
|---|---|
| Change how a number is calculated | [Changing and extending: the shared logic](Changing-and-Extending.md#change-the-shared-logic) |
| Add something to a screen | [Changing and extending: screens](Changing-and-Extending.md#add-something-to-a-screen) |
| Add a setting | [Changing and extending: settings](Changing-and-Extending.md#add-a-setting) |
| Add a category icon | [Changing and extending: icons](Changing-and-Extending.md#add-an-icon) |
| Add a field to the files | [Changing and extending: file format](Changing-and-Extending.md#add-a-field-to-the-files) |
| Change colours or wording | [Changing and extending: look and wording](Changing-and-Extending.md#change-colours-or-wording) |
| Find where something happens | [Code tour](Code-Tour.md) |
| Understand a failing test | [Building and testing](Building-and-Testing.md#when-a-test-fails) |
| Publish a version | [Releasing](Releasing.md) |
| Update a dependency | [Maintenance](Maintenance.md#updating-dependencies) |
| Make my own version of the app | [Changing and extending: forking](Changing-and-Extending.md#make-your-own-version) |

## How a change usually goes

1. Read the relevant recipe in [Changing and extending](Changing-and-Extending.md).
2. Make the change. If it touches the shared logic, make it in both cores.
3. Add or update a test. For the shared logic that means a case in `web/test/core.test.js` and, if results changed on purpose, `npm run golden`.
4. Run `tools/check.sh`.
5. Update the wiki page that describes the feature, and add a line under **Unreleased** in `CHANGELOG.md`.
6. Commit. When you're ready to publish, follow [Releasing](Releasing.md).

## Reading the code

Every source file starts with a comment that says what it's for and lists its sections in order. Every function and class has a comment saying what it does. Long files are divided by banner comments like `// ───── PLAN ─────`; search for the banner to jump to a section.

Comments explain what a thing is for and why it's done that way. They don't repeat the code. Please keep that up: a function without a comment, or a file whose header no longer matches its contents, is a bug.

## If you get stuck building

| Problem | Fix |
|---|---|
| `SDK location not found` | Create `android/local.properties` with `sdk.dir=...`, or set `ANDROID_HOME` |
| Gradle can't download something on the first run | It needs the internet once, for Gradle itself, the libraries and the Android test runtime. After that it works offline |
| Android tests all fail at `MavenArtifactFetcher` | The Android test runtime couldn't be downloaded. It's a network problem, not a code problem; run again |
| `npm run e2e` can't find a browser | Set `CHROME_PATH=/path/to/chrome` |
| The built page shows nothing and the console mentions Content Security Policy | An inline script changed after the build. Run `npm run build` again; never edit `dist/Epoch.html` by hand |
| The parity test fails | See [When a test fails](Building-and-Testing.md#when-a-test-fails) |
| `tools/build_wiki.py` says `No module named markdown` | `pip install markdown` |
