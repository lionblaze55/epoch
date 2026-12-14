# Building and testing

## Web

You need Node 18 or newer.

```sh
cd web
npm run build      # → dist/Epoch.html, open it straight from disk
npm test           # core tests: merging, rollover, torn lines, round-trips
```

While developing you can open `web/src/index.html` directly.

### The browser walkthrough

`npm run e2e` drives the built page in Chromium through every screen and saves screenshots to `web/shots/`. It uses a real folder on disk (`web/.e2e-folder/`) through a stand-in for the folder picker.

```sh
npm install                                   # playwright-core, dev only
CHROME_PATH=/usr/bin/google-chrome npm run e2e
```

`node test/perf.mjs` (same setup) times view switches, slider drags and reloads.

## Android

You need JDK 17 and the Android SDK (set `sdk.dir` in `android/local.properties`, or `ANDROID_HOME`).

```sh
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/
./gradlew assembleRelease      # minified, with baseline profiles; the one to actually use
./gradlew testDebugUnitTest    # everything below
```

Debug builds are several times slower than release builds. Judge speed on a release build.

### Tests

They all run on the JVM with Robolectric, so no phone or emulator is needed.

| Test | What it covers |
|---|---|
| `SyncFolderTest` | Storage Access Framework listing, reading, appending, truncating and file creation through a test document provider |
| `WalkthroughTest` | The real app through every screen, saving screenshots to `build/test-out/android-screens/` |
| `PerfTest` | Counts storage calls for reloads and saves on a year of data, and checks appends after a torn line |

## Website

```sh
python3 tools/build_site.py    # → _site/, open _site/index.html
```

It copies `site/`, the screenshots and a fresh build of the browser page (at `_site/app/`), and fills in the version and APK size.

## Wiki

```sh
python3 tools/check_docs.py    # every link between wiki pages and headings resolves
```

## Screenshots

`docs/screenshots/` holds the screenshots from both walkthroughs, as WebP. To refresh them, run both walkthroughs and convert the PNGs. `docs/SCREENSHOTS.md` lists them all.
