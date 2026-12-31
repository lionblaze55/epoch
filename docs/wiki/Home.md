# Epoch wiki

Epoch is a free, open-source household budget. There's an Android app and a page that runs in your computer's browser, and both work on the same small files in a folder you share between devices with Syncthing. There are no accounts and no servers, and your budget never leaves your devices.

This wiki has two parts. The **user guide** explains what every screen does. The **developer guide** explains how the app is built and how to change it.

New to Epoch? Start with [Getting started](Getting-Started.md). Here to work on the code? Start with the [Developer guide](Developer-Guide.md).

## User guide

| Page | What's in it |
|---|---|
| [Getting started](Getting-Started.md) | Installing on Android and in the browser, and the first-run setup |
| [Syncing with Syncthing](Syncing-with-Syncthing.md) | Sharing the budget folder between phones and computers, step by step |
| [Planning a month](Planning-a-Month.md) | Income, categories, the pie, icons and colours, how new months work |
| [Rollover and fixed bills](Rollover-and-Fixed-Bills.md) | Carrying leftovers into next month, and logging regular bills in one tap |
| [Adding expenses](Adding-Expenses.md) | The keypad, maths, refunds, extra income, logging for someone else, notes and dates |
| [Insights](Insights.md) | Pace, the forecast, last month's comparison, each person's spending, and the year view with trends |
| [Activity](Activity.md) | Searching, filtering, editing, deleting and undo |
| [Exporting to a spreadsheet](Exporting.md) | Saving your spending as CSV files |
| [Backup and restore](Backup-and-Restore.md) | Saving a copy of the whole folder, and getting things back |
| [Settings and privacy mode](Settings-and-Privacy.md) | Your name, the folder, devices, updates, privacy mode, and what Epoch never does |
| [Troubleshooting](Troubleshooting.md) | Banners, warnings and fixes for common problems |
| [FAQ](FAQ.md) | Short answers to common questions |

## How it works

For the curious, and the specification the code follows.

| Page | What's in it |
|---|---|
| [How sync works](How-Sync-Works.md) | Why there are no sync conflicts, and the exact merge rules |
| [File format](File-Format.md) | The plan file and the transaction logs, field by field |
| [Budget maths](Budget-Maths.md) | How carry-over, pacing and the forecast are worked out |

## Developer guide

Everything needed to build, understand, change and release Epoch on your own.

| Page | What's in it |
|---|---|
| [Developer guide](Developer-Guide.md) | Start here: setup, your first hour, the rules, and where to find things |
| [Architecture](Architecture.md) | How the app is designed, and why |
| [Code tour](Code-Tour.md) | Every file, what it does, and how an action travels through the code |
| [Changing and extending](Changing-and-Extending.md) | Step-by-step recipes: the shared logic, screens, settings, icons, the file format, exports, the widget, forking |
| [Building and testing](Building-and-Testing.md) | Builds, every test, the parity check, test data, and what to do when a test fails |
| [Releasing](Releasing.md) | Publishing a version, version numbers and the signing key |
| [Maintenance](Maintenance.md) | Routine upkeep, updating dependencies, what can break, and known limits |

Contribution guidelines are in [CONTRIBUTING.md](https://github.com/lionblaze55/epoch/blob/main/CONTRIBUTING.md).

## Links

- [Website](https://lionblaze55.github.io/epoch/)
- [Download the latest APK](https://github.com/lionblaze55/epoch/releases/latest/download/epoch.apk)
- [Open Epoch in your browser](https://lionblaze55.github.io/epoch/app/)
- [Report a problem](https://github.com/lionblaze55/epoch/issues)
- [Support on Ko-fi](https://ko-fi.com/lionblaze55)
