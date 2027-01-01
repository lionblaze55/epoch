# Changelog

All notable changes to Epoch. Each release's section becomes its release notes on GitHub.

## [Unreleased]

## [1.7.0] - 2027-01-01

### Added
- **Missing categories are easy to bring back.** If a month already has its own version of the plan, categories you add to the month before don't reach it. The Plan tab now lists the ones that are missing. **Add them** brings them in exactly as they were, with their amounts, rollover and history. **Leave out** keeps them out of that month. Categories you remove yourself aren't offered back.

## [1.6.0] - 2026-12-31

### Added
- **Extra income.** For a gift, a side job or other money that comes in, type the amount and tap the new **Income** tile. No category, and it doesn't count as spending or change your budget. Insights shows the month's total, and Activity lists the entries in green.
- Spreadsheet exports include extra income: a last column, **Income**, in the transactions file, and an **Extra income** row in the year summary.

### Changed
- On small phones the keypad is a little shorter, so more categories fit above it.
- An error on the Add screen, like "Pick a category", goes away as soon as you do something about it.

### Fixed
- The browser's "Undone" message said "Undone null".

**Update every device that shares the budget.** Older versions skip extra income and show a banner about unreadable lines until they're updated. Their spending totals stay right.

## [1.5.2] - 2026-12-28

### Fixed
- **Getting back to the keypad after writing a note (Android).** The phone's keyboard used to stay in the way if you wrote the note before the amount. Now tapping the amount, a category, the date or an empty spot brings the keypad back, and so does Done on the keyboard. The amount says "Tap to enter the amount" while you're writing a note. Switching who you're logging for no longer brings the keyboard back.

## [1.5.1] - 2026-12-28

### Fixed
- The widget's "days left" now counts today, the same as the app.

### For developers
- A developer guide in the wiki: setup, a tour of every file, step-by-step recipes for changing and extending the app, testing, releasing and maintenance.
- Every source file has a header describing it and its sections, and every function and class has a comment.
- The check that keeps the Android and browser logic identical is now part of both test suites (`web/test/golden/`), and tests no longer depend on the date they run.
- New scripts: `tools/check.sh` (every check), `tools/bump_version.py` and `tools/update_screenshots.py`.

## [1.5.0] - 2026-12-23

### Added
- **Home screen widget (Android).** "Left this month" shows what's left in the budget and the days remaining, and its + opens Epoch straight on the keypad. It keeps itself up to date, including spending synced from other devices, and hides the amount in privacy mode.
- **Quick Settings tile and app shortcut (Android).** "Add expense" from the notification shade, or by long-pressing the Epoch icon.
- **Undo.** After you add, edit, move or delete an entry, or log fixed bills, the confirmation has an Undo button for a few seconds. It works on every device that shares the budget.
- **Backup and restore.** Settings → Backup saves every plan and log as one zip. Restoring a backup only puts back entries and plans that are missing; it never changes or removes what's in the folder. Backups made on Android open in the browser and the other way round.

### Changed
- The delete warning no longer says a delete can't be undone, since it now can be for a few seconds.
- Messages on Android match the dark theme.

## [1.4.0] - 2026-12-18

### Added
- **Settings → Devices.** Lists every device that has written to the budget folder, with when it was last used, how many entries it has, who used it and which months. **Move into this device** tidies away an old one: its entries are copied into this device's logs, checked, and only then are its files deleted, so your budget doesn't change. **Tidy up** does this for every device not used in 30 days.

### Changed
- **Reinstalling no longer starts a new device (Android).** A fresh install now takes its device id from the phone, so it keeps writing the same logs after a reinstall instead of adding new files. Existing installs keep their current id.

## [1.3.0] - 2026-12-18

### Added
- **Year view.** Switch Insights to Year to see the whole year: spending month by month against each month's budget, your average and biggest month, income and what's left over, each person's spending, and every category with a small chart of its twelve months. Tap a month to open it.
- **Trends.** The Year view shows which everyday categories are creeping up or easing off, comparing your last few finished months with the ones before.
- **Export to a spreadsheet.** Settings → Export saves a month, a year or all your transactions as a CSV file for Excel, Google Sheets, Numbers or LibreOffice, plus a year summary with a column per month. On Android you choose where it's saved; in the browser it goes to your downloads.

### Fixed
- The Delete, Cancel and Save changes buttons on the edit screen are now the same height, and so are Download and Check now in Settings → Updates.
- The update popup and Settings → Updates use a proper download icon.

## [1.2.0] - 2026-12-18

### Added
- **Update check (Android).** Epoch checks GitHub for new releases when it starts. If there's one, a popup shows what changed, straight from the release notes, with a Download button.
- **Settings → Updates.** See your version, check now, read what's new, and choose whether Epoch checks automatically and whether it shows the popup. "Don't show again" on the popup turns the popup off until you switch it back on here.

### Changed
- The Android app now has permission to use the internet, only for the update check. It downloads GitHub's public list of releases and sends nothing about you or your budget. The browser page still blocks every network request.

## [1.1.1] - 2026-12-18

- **Signed with Epoch's permanent release key.** From this version on, updates install over the previous version. Versions 1.0.0 and 1.1.0 were signed with a temporary key, so coming from those you need to uninstall once, install this, and pick your budget folder again. Your budget is safe in the folder.
- New release setup: releases are built and signed with the release key, published from the `apk-drop` branch, and come with a SHA-256 checksum. See the Releasing page in the wiki.

## [1.1.0] - 2026-12-18

- **Insights says more, in plain words.** Each category card now says where it's heading ("on pace to finish $36 under") and how it compares with the same point last month. The top card has a "Vs last month" comparison.
- **The line on the bars explains itself.** It marks today; hover over a bar (or tap it on a phone) for what that means for that bar. The unlabelled "today" legend is gone, and fixed bills no longer show a pace line.
- **Sort the category cards**: plan order, needs attention first, most spent, most of budget used, least left, biggest change from last month, or name.
- **Spending by day** chart and **Biggest purchases** replace the "Recent activity" list, which only repeated the Activity tab.

- **Log spending for someone else.** Tap the avatar at the top right of Add to switch who you're logging for, including a partner who doesn't use Epoch. It stays switched until you switch back. Entries record whose spending it is and who typed it in, and you can change the person when editing.
- **Each person's spending on Insights.** A "Who spent what" card, and a view of one person's month: total, average and biggest purchase, where it went and their purchases. One-tap fixed bills count as shared, not against whoever tapped.
- **Tidier category picker on Add.** Slim one-line tiles that keep the coloured used-so-far bar; the amount left shows once you pick one; fixed bills are folded away behind "Show bills". In the browser the keypad now sits below the categories, like on the phone.
- Settings has a People list, and the two device sections are merged into one.
- Housekeeping: one shared transaction row on Android instead of two copies, and unused code and styles removed.

- **New months set themselves up.** A month without its own plan now uses your latest plan automatically, rollover included, so there's no more cloning. Change a month's plan and that change carries forward to later months. The Plan tab says when a month is using an earlier plan.
- **Month-end forecast** replaces "Safe per day" on Insights. It shows how far under or over budget you'll finish at your current pace: fixed bills count at their planned amount, other categories at their spending rate, leaning on the plan during the first week.
- **Clearer delete warning.** Deleting shows exactly what will go and warns that it's removed on every device and can't be undone. Cancel is the safe default. You can now also delete from the edit screen.
- Plan saves refuse to overwrite a plan file that's still arriving from another device.

## [1.0.0] - 2026-12-14

The first public release.

- **Android app** (Android 8.0+) and a **browser page** for Chrome, Edge and other Chromium browsers, working on the same folder.
- **Sync through Syncthing** with no conflicts: each device writes only its own log, and every device merges them the same way.
- **Plan** each month as a pie, in dollars or percent, with an icon and colour per category, rollover, fixed bills and one-tap cloning of last month.
- **Add** spending from a keypad that does maths, with what's left in each category shown before you pick it, and refunds.
- **Insights**: pace through the month, left to spend, safe per day, a "needs attention" list, planned vs actual charts and a pacing bar for every category.
- **Activity**: search, filter by person or category, edit and delete.
- **Privacy mode** hides every amount.
- No accounts, no servers, no tracking. The Android app has no internet permission.
- Fast reloads: unchanged files are cached, and saving an expense takes one storage call.
