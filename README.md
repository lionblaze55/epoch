<p><img src="docs/favicon.svg" width="64" alt=""></p>

# Epoch

[![Build](https://github.com/lionblaze55/epoch/actions/workflows/build.yml/badge.svg)](https://github.com/lionblaze55/epoch/actions/workflows/build.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Support on Ko-fi](https://img.shields.io/badge/Support%20on-Ko--fi-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/lionblaze55)

Epoch is a household budget for Android and the browser that keeps everything in a folder you own. Plan the month as a pie, add spending in a couple of taps, and see whether you're on track. Your devices stay in sync through [Syncthing](https://syncthing.net), so there are no accounts and no servers, and your budget never leaves your devices. The only thing the Android app connects to is GitHub, to check for new versions, and you can turn that off.

<p>
  <img src="docs/screenshots/android-91-clean-insights.webp" width="200" alt="Insights">
  <img src="docs/screenshots/android-90-clean-add.webp" width="200" alt="Adding an expense">
  <img src="docs/screenshots/android-92-clean-plan.webp" width="200" alt="Planning the month">
  <img src="docs/screenshots/android-93-clean-activity.webp" width="200" alt="Activity">
</p>
<p>
  <img src="docs/screenshots/web-91-clean-insights-1920.webp" width="812" alt="Epoch in a desktop browser">
</p>

**[Website](https://lionblaze55.github.io/epoch/) · [Wiki](https://lionblaze55.github.io/epoch/wiki/) · [⬇ Download the latest APK](https://github.com/lionblaze55/epoch/releases/latest/download/epoch.apk) · [Open in your browser](https://lionblaze55.github.io/epoch/app/)** · [All releases](https://github.com/lionblaze55/epoch/releases) · [Support on Ko-fi](https://ko-fi.com/lionblaze55)

The Android app needs Android 8.0 or newer. The browser version works in Chrome, Edge, Brave, Vivaldi and Opera on a computer.

## Features

- **Plan the month as a pie.** Split your take-home pay between categories in dollars or percent. Unassigned money is its own slice, and the pie turns red if you've planned more than you earn.
- **Add spending in seconds.** A big keypad that does maths (`45.20+12.80`), category tiles showing what's left in each, an optional note, and refunds.
- **Track extra income.** Gifts, side jobs and other one-off money go in without a category, and show on Insights without touching your budget.
- **See if you're on track.** Each category has a pacing bar with a marker for how far through the month you are: amber when you're spending faster than the month is going, red when you're over. The top card shows what's left and a month-end forecast: how far under or over budget you'll finish at your current pace.
- **New months set themselves up.** Each month uses your latest plan automatically. Change it when something changes, and the change carries forward.
- **Rollover.** Unspent money carries into next month, and so does overspending, including from December into January.
- **Fixed bills.** Log the mortgage, rent or phone bill with one tap, and get a reminder for any you haven't logged.
- **Made for a household.** Everyone's spending goes into one budget with a name on each entry. Log for a partner who doesn't use the app, see what each person spent, filter by person or category, and edit or delete anything.
- **The year at a glance.** Switch Insights to Year for spending month by month against the budget, your average month, and which categories are creeping up or easing off.
- **Export to a spreadsheet.** Save a month, a year or everything as a CSV file for Excel, Google Sheets or Numbers, plus a year summary with a column per month.
- **Home screen widget (Android).** See what's left this month at a glance, with a + that opens the keypad. There's a Quick Settings tile and an app shortcut too.
- **Undo.** Add, edit or delete something by mistake and take it back with one tap.
- **Backup and restore.** Save the whole folder as one zip. Restoring only puts back what's missing.
- **Privacy mode.** One tap hides every amount.
- **An icon and colour for every category**, picked automatically from the name or chosen from 52 icons.
- **Plain files you own.** A few small JSON files in your folder. Back them up however you like.

## How sync works

You share one folder between your devices with Syncthing. Each device only ever adds lines to its own log file (`tx-<device>-<month>.jsonl`), and edits and deletes are new lines too. Since no two devices write the same file, Syncthing never has anything to merge, and every device combines the logs with the same rules, so everyone sees the same numbers. The monthly plan (`plan-YYYY-MM.json`) is the one shared file; if two people change it while apart, Epoch keeps going with the main copy and shows a banner.

The details are in the wiki: [How sync works](https://lionblaze55.github.io/epoch/wiki/How-Sync-Works.html) and [File format](https://lionblaze55.github.io/epoch/wiki/File-Format.html).

## Install

1. **Android:** download [epoch.apk](https://github.com/lionblaze55/epoch/releases/latest/download/epoch.apk) on your phone and open it.
2. **Computer:** [open Epoch in your browser](https://lionblaze55.github.io/epoch/app/), or download `Epoch.html` from the [latest release](https://github.com/lionblaze55/epoch/releases/latest) and open the file to use it fully offline.
3. **Sync:** install [Syncthing](https://syncthing.net) on each device and share a folder between them, then point Epoch at that folder on each one. The wiki has a [step-by-step guide](https://lionblaze55.github.io/epoch/wiki/Syncing-with-Syncthing.html).

## Working on the code

```sh
cd web && npm install && npm test && npm run build     # → web/dist/Epoch.html
cd android && ./gradlew testDebugUnitTest assembleDebug
tools/check.sh                                         # every check, before you push
```

The [Developer guide](https://lionblaze55.github.io/epoch/wiki/Developer-Guide.html) is the place to start. It covers setup, the rules that keep budgets safe, and where everything is. From there:

- [Architecture](https://lionblaze55.github.io/epoch/wiki/Architecture.html): how it's designed, and why
- [Code tour](https://lionblaze55.github.io/epoch/wiki/Code-Tour.html): every file and what it does
- [Changing and extending](https://lionblaze55.github.io/epoch/wiki/Changing-and-Extending.html): step-by-step recipes
- [Building and testing](https://lionblaze55.github.io/epoch/wiki/Building-and-Testing.html), [Releasing](https://lionblaze55.github.io/epoch/wiki/Releasing.html), [Maintenance](https://lionblaze55.github.io/epoch/wiki/Maintenance.html)

Every source file starts with a comment that says what it's for, and every function has one saying what it does.

## Support

Epoch is free and always will be. If it helps your household, you can [buy me a coffee on Ko-fi](https://ko-fi.com/lionblaze55). Found a bug or have an idea? [Open an issue](https://github.com/lionblaze55/epoch/issues). Contributions are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

Epoch is released under the [GPL-3.0](LICENSE). Icons are from [Lucide](https://lucide.dev) (ISC); see [NOTICE.md](NOTICE.md).
