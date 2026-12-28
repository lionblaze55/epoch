# web

The browser page. Plain JavaScript, no framework, no dependencies; it builds into a single HTML file.

```sh
npm install      # test tools only
npm test         # core tests and the parity check
npm run build    # → dist/Epoch.html
npm run e2e      # browser walkthrough → shots/
```

| | |
|---|---|
| `src/core.js` | The shared budget logic (twin of the Android app's `Ledger.kt`) |
| `src/store.js` | Reading and writing the folder |
| `src/app.js` | Every screen |
| `src/index.html`, `src/styles.css` | The page shell and styling |
| `src/icons.js` | Generated; don't edit |
| `test/` | Tests, test data and the golden files for the parity check |

Each file starts with a comment describing it. See the [Developer guide](../docs/wiki/Developer-Guide.md) and the [Code tour](../docs/wiki/Code-Tour.md).
