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
  tools/          icon generator, site and wiki builders, docs checker
```

## The shared logic

| Web | Android | What it does |
|---|---|---|
| `web/src/core.js` | `core/Ledger.kt` | Parsing logs, the [merge rules](How-Sync-Works.md#the-merge-rules), [budget maths](Budget-Maths.md) for a month and a year, CSV export, writing files, icon guessing |

Both take the raw file contents and produce a "month view": the plan, every category with its carry, spending and status, the merged transactions, warnings, and which plan the Add screen should use. Neither touches storage directly, which keeps them easy to test.

When you change one, change the other the same way. The core tests and the shared fixture folder (`web/test/fixture`, copied into the Android test resources) catch differences.

## Web

| File | Role |
|---|---|
| `src/core.js` | Shared logic (above). Also runs in Node for the tests |
| `src/store.js` | Storage: the File System Access API folder handle (kept in IndexedDB), reading with a cache, appending, plan writes, polling, the device id |
| `src/app.js` | All screens, built with small DOM helpers. No framework |
| `src/icons.js` | Generated Lucide icons (see below) |
| `src/index.html`, `src/styles.css` | The page shell and styles |
| `build.mjs` | Inlines everything into `dist/Epoch.html` and adds a Content Security Policy that blocks network requests and pins each inline script by hash |

Writes are serialised with the Web Locks API, so two tabs can't interleave lines.

## Android

| Package | Role |
|---|---|
| `core` | `Ledger.kt`, the shared logic |
| `data` | `SyncFolder` (Storage Access Framework: list, read, append, write), `BudgetRepository` (reads the folder for a month, caching unchanged files and their parsed contents), `SettingsStore` (DataStore: folder, name, device id, privacy) |
| `ui` | `BudgetViewModel` (state, polling, saving), one file per screen, `Components.kt` (shared pieces), `Charts.kt` (the donuts), `Theme.kt`, `IconRes.kt` (generated) |

The manifest keeps `INTERNET` for one thing only: the update check in `data/UpdateChecker.kt`, which reads GitHub's public release list. `ACCESS_NETWORK_STATE` is removed so no library can merge it in. Storage work runs on a background thread behind a mutex. Plan edits are saved 800 ms after you stop typing.

## Icons

Both apps use the same [Lucide](https://lucide.dev) icons (ISC licence). `tools/gen-icons.mjs` turns one list of names into `web/src/icons.js`, the Android vector drawables (`res/drawable/lc_*.xml`) and `IconRes.kt`:

```sh
npm i lucide-static@0.468.0
node tools/gen-icons.mjs node_modules/lucide-static
```

Category icon names (like `cart` or `paw`) are what's stored in plan files, so don't rename them.
