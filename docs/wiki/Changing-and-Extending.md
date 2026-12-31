# Changing and extending

Step-by-step recipes for the changes you're most likely to make. Each one lists every place that has to change, so nothing is forgotten. File paths for Android are under `android/app/src/main/java/app/epoch/budget/`.

After any of them: run `tools/check.sh`, update the wiki page that describes the feature, and add a line under **Unreleased** in `CHANGELOG.md`.

## Change the shared logic

This covers anything about how numbers are worked out: carry-over, pace, the forecast, trends, what counts as a person's spending.

The logic lives twice, in `web/src/core.js` and `core/Ledger.kt`, and the two must agree exactly.

1. Decide what should change and update [Budget maths](Budget-Maths.md) or [How sync works](How-Sync-Works.md) first. Those pages are the specification; writing the rule down in words before coding it catches most mistakes.
2. Change `core.js`. Add or adjust a test in `web/test/core.test.js` that would have failed before. Run `npm test` in `web/`.
3. The parity tests will now fail, because `core.js` no longer matches `web/test/golden/`. That's expected.
4. Make the same change in `Ledger.kt`, in the function of the same name. Keep the order of operations the same, especially rounding.
5. In `web/`, run `npm run golden`, then `git diff test/golden`. The diff should show exactly the change you intended and nothing else. If unrelated lines changed, something is wrong.
6. In `android/`, run `./gradlew testDebugUnitTest`. `ParityTest` compares `Ledger.kt` with the new golden files and names the first line that differs.

Things that bite:

- **Rounding.** JavaScript's `Math.round` and Kotlin's `Math.round` both round halves up, and both are used on purpose. Don't swap in `roundToInt()` or integer division on one side only.
- **Sorting.** Whenever two things can tie, say what breaks the tie (usually the id or name), on both sides. Otherwise the two apps list things in different orders.
- **Integers.** Do sums in cents. Divide last.
- **Text comparison.** Compare ids and file names as plain strings on both sides, never with locale-aware comparison.

### Add a number to the month view

A worked example: showing the largest single purchase of the month.

1. `core.js`, in `computeMonthView`: work it out from `transactions` and add `largestCents` to the object it returns.
2. `Ledger.kt`: add `val largestCents: Long = 0` to `data class MonthView`, and set it in `computeMonthView`.
3. Add it to both parity dumps, so the two are compared from now on: in `dump()` in `web/test/parity.js` and in `dump()` in `ParityTest.kt`, add it to the line that starts `totals=`.
4. `npm run golden`, check the diff, run the Android tests.
5. Show it: see the next recipe.

The year view (`computeYearView`) works the same way.

## Add something to a screen

Screens only draw what's in the state, so there are two cases.

**The number already exists** in the month view (`state.snap` in the browser, `state.view` on Android). Then it's only drawing:

- Browser: find the screen's section in `web/src/app.js` (the contents list at the top says where). Each card is a function that returns an element built with `h(...)`. Add yours and append it where the screen is assembled, for example in `renderInsights`. Style it in `styles.css`.
- Android: find the screen in `ui/`. Each card is a `@Composable` function. Add yours and call it from the screen's `LazyColumn`. Reusable pieces (`Card`, `CardHeader`, `StatBox`, `Pill`, `MoneyText`) are in `Components.kt`.

Amounts must respect privacy mode. In the browser use `money(cents)`, which is blurred in privacy mode (plain text made with `fmt(cents)` is not). On Android use `MoneyText(cents, privacy)`.

**The number doesn't exist yet.** Add it to the shared logic first (above), then draw it.

Keep the two apps saying the same thing in the same words. Then add a step to both walkthroughs so it gets a screenshot and a check; see [Building and testing](Building-and-Testing.md#adding-to-a-walkthrough).

## Add a setting

Settings are stored on the device and never synced.

**Android**

1. `data/SettingsStore.kt`: add a field to `AppSettings` with a default, a key in `Keys`, a line in `load()`, and a `set…` function. Never rename an existing key.
2. `ui/BudgetViewModel.kt`: add a field to `UiState`, copy it from the settings where the others are copied (search for `updateCheckOn = s.updateCheck`), and add a function that updates the state and calls the store's setter. `setUpdatePopup` is a short one to copy.
3. `ui/SettingsScreen.kt`: add it to an existing section, or add a section with `Setting("icon", "Title", "hint") { ... }`. For an on/off setting use `SwitchRow` (in `UpdateUi.kt`).

**Browser**

1. `web/src/store.js`: add a key to `LS` and read or write it with `ls(...)`. If the page needs it at start-up, add it to `config()`.
2. `web/src/app.js`, `renderSettings`: add a `row('icon', 'Title', 'hint', content)`.

Small display choices that only the page cares about (the Insights sort order, Month or Year) are read and written with `localStorage` directly in `app.js`, under keys starting `epoch.`. Wrap those in `try`/`catch`, as the existing ones do, because storage can be blocked.

## Add an icon

All icons come from [Lucide](https://lucide.dev) and are generated for both apps from one list.

1. Find the icon's Lucide name.
2. `tools/gen-icons.mjs`: add `yourKey: 'lucide-name'` to `CATEGORY` (icons people can pick for a category; the order is the picker's order) or to `UI` (interface icons).
3. In `web/`, run `npm install` once, then `npm run icons`. This rewrites `web/src/icons.js`, `ui/IconRes.kt` and the `lc_*.xml` drawables.
4. For a category icon only: add the key to `ICON_KEYS` in **both** `core.js` and `Ledger.kt`, in the same position. If a category name should pick it automatically ("Dentist" → a tooth), add a rule to `ICON_RULES` in both.
5. Use it: `ic('yourKey')` in the browser, `EIcon("yourKey")` on Android.

Never rename or remove a category icon key. Plan files store the key, and an unknown key falls back to a guess from the category's name.

## Add a field to the files

Read [File format](File-Format.md) first. The rule is that every version of the app, older and newer, must keep working with every file.

**A new optional field on an entry** (say, a `tag`):

1. Readers: in `mergeEvents`, in both cores, read it with a default when it's missing or the wrong type, exactly like `note`. Old files don't have it.
2. Writers: add it to `makeAddEvent` and to `serializeEvent` in both cores. Write it only when it's set, so files stay as they were for people who don't use it. `logged_by` is the example to copy.
3. If it can be edited, handle it in `makeEditEvent` and where edits are applied in `mergeEvents`.
4. Carry it through to `TxView` (Android) and the transaction object (browser), and add it to the parity dump lines that start `tx`.
5. Document it in [File format](File-Format.md).

What older versions do with it: they ignore fields they don't know, so they keep working, but they won't show the new field. When an older version edits such an entry, it writes an `edit` line with only the fields it changed, so your field survives.

**A new field in the plan file:** same idea, in `normalizePlan` (read with a default) and `serializePlan` (write). One difference matters: plan files are rewritten whole, so an older version that saves a plan will drop a field it doesn't know. Only add plan fields that are safe to lose, or treat it as a breaking change.

**A new kind of entry** (beyond `add`, `income`, `edit`, `delete`): older versions count an unknown kind as an unreadable line and ignore it. `income` was added this way; search both cores for `isIncome` and `makeIncomeEvent` to see every place it needed. If ignoring it would make their totals wrong, that's a breaking change: raise the first version number and say so in the changelog.

**Never:** rename a field, change what an existing field means, change the file name patterns, or change the order rule in `compareEntries`.

## Add a screen or tab

**Android**

1. Add a value to `enum class Tab` in `ui/BudgetViewModel.kt`.
2. Write the screen as `@Composable fun YourScreen(state: UiState, vm: BudgetViewModel)` in a new file in `ui/`.
3. `ui/AppRoot.kt`: add a `NavItem(...)` to the bottom bar and a line to the `when (state.tab)` that shows the screen.

The bottom bar is comfortable with five tabs. A sixth is better as a section inside an existing tab; the Year view is a mode of Insights for that reason.

**Browser**

1. `web/src/index.html`: add a `<button class="nav-item" data-view="yours">` to the sidebar and a `<section id="view-yours">` next to the others.
2. `web/src/app.js`: add the title to `VIEW_TITLES`, write `renderYours()`, and call it from `renderView`.

## Add an export

The CSV exports are built in the shared logic so both apps produce identical files.

1. Add a function next to `transactionsCsv` and `yearCsv` in both cores. Build rows of cells with `csvText` (text) and `csvAmount` (money), and finish with `csvJoin`.
2. Give it a `kind` name and handle that in `exportCsv` in `web/src/store.js` and in `data/BudgetRepository.kt`.
3. Add a button in Settings → Export on both sides (`ExportSetting` in `ui/YearUi.kt`; the `export-grid` in `renderSettings`).
4. Add it to the parity dump, and document it in [Exporting to a spreadsheet](Exporting.md).

## Change the widget

The widget isn't Compose. The launcher draws it from `res/layout/widget_epoch.xml`, and `widget/EpochWidgets.kt` fills in the text.

- What it says: `EpochWidgets.views`.
- What it's based on: `WidgetSnapshot` and `EpochWidgets.snapshot`.
- How it looks: the layout file and the `widget_*.xml` drawables. Only a limited set of views works in widgets (text, images, progress bars, simple layouts).
- Size and refresh rate: `res/xml/epoch_widget_info.xml`. Android won't refresh a widget more often than every 30 minutes on its own; the app also pushes an update whenever it reloads the month.

The `widget` test in `WalkthroughTest.kt` checks the text for each state and that the content fits the smallest size. Try layout changes on a real home screen too, because launchers differ.

## Change colours or wording

- **Colours and type.** The browser's are CSS variables at the top of `web/src/styles.css`. Android's are in `ui/Theme.kt`. The two lists mirror each other; change both.
- **Category colours** offered when planning: `PALETTE` in both cores.
- **Starter categories** for a new plan: `starterCategories` in both cores.
- **Wording.** Screen text is written where it's used, in `app.js` and the `ui/*.kt` files, not in a strings file. Search for the phrase and change it on both sides. Keep it plain and specific, and the same in both apps. The walkthroughs find some elements by their text, so run them afterwards.
- **Limits and thresholds** (how far back carry-over looks, how far ahead of pace counts as "ahead", how many months a trend compares): constants at the top of both cores. They change results, so treat it as a change to the shared logic.

## Make your own version

To publish a fork under your own name:

1. **Identity.** In `android/app/build.gradle.kts` change `applicationId` (and `namespace` if you also move the package). The app name is in `res/values/strings.xml` and the manifest.
2. **Updates.** `REPO` in `data/UpdateChecker.kt` is where the app looks for new versions. Point it at your repository, or users will be told about the original's releases.
3. **Signing.** Make your own key and keep it safe; see [Releasing](Releasing.md#the-signing-key). An app signed with a different key can't update the original; it installs alongside it.
4. **Links.** Search the repository for `lionblaze55` to find the website, issue, download and Ko-fi links (Settings in both apps, `docs/index.html`, the wiki, the workflows and `tools/`).
5. **Licence.** Epoch is GPL-3.0. Your version must stay under it and keep the notices in `LICENSE` and `NOTICE.md`.

If your fork changes the file format, change the file name patterns too, so the two apps never read each other's folders.

## Add a wiki page

1. Create `docs/wiki/Page-Name.md`.
2. Add it to `docs/wiki/_Sidebar.md`, under **User guide** or **Developer guide**. The sidebar sets the order and the previous/next links.
3. Link to it from `Home.md`.
4. `python3 tools/build_wiki.py` and `python3 tools/check_docs.py`.

Write plainly, use ordinary labels for headings, and describe what the app does today.
