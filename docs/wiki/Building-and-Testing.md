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

The screens start from `web/test/fixture/` (November and December). For the Year view, the walkthrough then adds January to November from `web/test/year-history/`, which `node test/make-year-history.mjs` generates. The Android walkthrough uses a copy of both folders in `android/app/src/test/resources/`; after regenerating, copy `year-history` there too.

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

GitHub Pages serves the `docs/` folder on `main`. The page is `docs/index.html`; edit it directly and open it in a browser to preview. It uses the screenshots in `docs/screenshots/`.

```sh
python3 tools/build_site.py
```

This rebuilds the browser version into `docs/app/`, updates the version and APK size shown on the page, and rebuilds the wiki pages. The **Website** workflow runs it after every release and commits the result, so you rarely need to run it yourself.

## Wiki

The wiki is the Markdown in `docs/wiki/`. It's published as pages on the website at `docs/wiki/*.html`.

```sh
pip install markdown           # once
python3 tools/build_wiki.py    # → docs/wiki/*.html
python3 tools/check_docs.py    # every link between wiki pages and headings resolves
```

To add a page, create `Page-Name.md` and add it to `_Sidebar.md`, which sets the order and the previous/next links. The page layout is `tools/wiki-template.html`.

## Screenshots

`docs/screenshots/` holds the screenshots from both walkthroughs, as WebP. To refresh them, run both walkthroughs and convert the PNGs. `docs/SCREENSHOTS.md` lists them all.
