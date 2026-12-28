# Architecture

Epoch is two apps that share a file format, not a backend. Each has its own copy of the budget logic, and tests keep the two copies giving identical answers.

```
epoch/
  android/        Kotlin + Jetpack Compose app
  web/            the browser page, built into one HTML file
  docs/           the website (lionblaze55.github.io/epoch), served by GitHub Pages
    index.html    the page itself
    app/          the browser version, built from web/
    screenshots/
    wiki/         this wiki: Markdown source, and the pages built from it
  tools/          scripts: checks, releasing, icons, site, wiki, screenshots
```

This page explains why it's built this way. For where each file is, see the [Code tour](Code-Tour.md).

## The design in five decisions

1. **Files, not a server.** The budget is a folder of small text files. Syncthing (which the user already runs) moves them between devices. Epoch never needs an account, a backend or a connection, and a user's data is readable without the app.
2. **One log per device, only ever added to.** Syncthing copies whole files and can't merge edits, so two devices must never write the same file. Each device appends to its own log, and edits and deletes of other people's entries are new lines in your own. Every app replays all the logs in the same order and reaches the same result. [How sync works](How-Sync-Works.md) has the rules.
3. **Two native apps instead of one shared codebase.** The Android app is ordinary Kotlin and Compose; the browser page is ordinary JavaScript with no framework and no build tooling. Each is simple to build and will keep building for years. The cost is that the budget logic exists twice.
4. **A test keeps the two copies identical.** The parity check runs both copies over the same folders and compares the output line by line. See [Building and testing](Building-and-Testing.md#the-parity-check).
5. **Logic, storage and screens are kept apart.** The logic takes file contents and returns results; it never reads a file or draws anything. That's what makes it testable without a phone or a browser, and what makes the two copies comparable.

## The shared logic

| Web | Android | What it does |
|---|---|---|
| `web/src/core.js` | `core/Ledger.kt` | Parsing logs, the [merge rules](How-Sync-Works.md#the-merge-rules), [budget maths](Budget-Maths.md) for a month and a year, device summaries, undo, restore planning, CSV export, writing files, icon guessing |

Both take the raw file contents and produce a "month view": the plan, every category with its carry, spending and status, the merged transactions, warnings, and which plan the Add screen should use. Neither touches storage directly, which keeps them easy to test.

When you change one, change the other the same way. The parity check catches differences: both copies are compared with the same expected output in `web/test/golden/`. [Changing and extending](Changing-and-Extending.md#change-the-shared-logic) has the steps.

## Web

| File | Role |
|---|---|
| `src/core.js` | Shared logic (above). Also runs in Node for the tests |
| `src/store.js` | Storage: the File System Access API folder handle (kept in IndexedDB), reading with a cache, appending, plan writes, polling, the device id, exports, backup and restore |
| `src/app.js` | All screens, built with small DOM helpers. No framework |
| `src/icons.js` | Generated Lucide icons (see below) |
| `src/index.html`, `src/styles.css` | The page shell and styles |
| `build.mjs` | Inlines everything into `dist/Epoch.html` and adds a Content Security Policy that blocks network requests and pins each inline script by hash |

Writes are serialised with the Web Locks API, so two tabs can't interleave lines.

## Android

| Package | Role |
|---|---|
| `core` | `Ledger.kt`, the shared logic, and `Now.kt`, the clock that tests can pin |
| `data` | `SyncFolder` (Storage Access Framework: list, read, append, write, delete), `BudgetRepository` (reads the folder for a month, caching unchanged files and their parsed contents), `SettingsStore` (DataStore: folder, name, device id, display choices), `UpdateChecker` (the one network request), `Backup` (zip files) |
| `ui` | `BudgetViewModel` (state, polling, saving), one file per screen, `Components.kt` (shared pieces), `Charts.kt` (the donuts), `Theme.kt`, `IconRes.kt` (generated) |
| `widget` | The home screen widget and the Quick Settings tile |

The manifest keeps `INTERNET` for one thing only: the update check in `data/UpdateChecker.kt`, which reads GitHub's public release list. `ACCESS_NETWORK_STATE` is removed so no library can merge it in. Storage work runs on a background thread behind a mutex. Plan edits are saved 800 ms after you stop typing.

## Icons

Both apps use the same [Lucide](https://lucide.dev) icons (ISC licence). `tools/gen-icons.mjs` turns one list of names into `web/src/icons.js`, the Android vector drawables (`res/drawable/lc_*.xml`) and `IconRes.kt`:

```sh
cd web
npm install      # once
npm run icons
```

Category icon names (like `cart` or `paw`) are what's stored in plan files, so don't rename them.

## Why some things are the way they are

- **Why polling instead of file-change notifications?** Neither Android's Storage Access Framework nor the browser's File System Access API reliably reports changes made by another app. Comparing names, sizes and modified times every few seconds is cheap, because unchanged files are never re-read.
- **Why are plans whole files but spending is a log?** Spending is added constantly from several devices, so it must never conflict. A plan is edited occasionally, usually by one person, and it's much simpler to reason about as one file. The price is that two simultaneous plan edits can conflict; Epoch shows Syncthing's conflict copy in a banner instead of losing it silently.
- **Why can a deleted entry never come back?** If "delete" and "edit" for the same entry arrive from two devices in different orders, every device still has to reach the same result. Making delete always win is the simplest rule that guarantees it. Undo of a delete therefore adds a new entry.
- **Why does the device id come from the phone?** So a reinstall keeps writing the same logs instead of starting new ones. See [How sync works](How-Sync-Works.md#device-ids-and-reinstalls).
- **Why no dependency injection, navigation library or database on Android?** There is one screen container, five tabs, one view model and a folder of files. Each of those libraries would add more code to maintain than it removes.
