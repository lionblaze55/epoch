# Changelog

All notable changes to Epoch. Each release's section becomes its release notes on GitHub.

## [Unreleased]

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
