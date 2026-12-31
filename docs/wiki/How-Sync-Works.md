# How sync works

Epoch is built so that file-syncing tools like Syncthing never have to merge anything. This page explains how, and lists the exact rules every device follows.

## One writer per file

The folder holds two kinds of file:

```
Budget/
  plan-2026-12.json                 the month's plan
  tx-android-a8f3-2026-12.jsonl     written only by one phone
  tx-android-71c2-2026-12.jsonl     written only by another phone
  tx-linux-3fa1-2026-12.jsonl       written only by one browser
```

Every install of Epoch makes up a device id the first time it runs (like `android-a8f3` or `linux-3fa1`) and only ever writes transactions to its own `tx-<device>-<month>.jsonl` file. Because no file has two writers, Syncthing never sees two different versions of the same log, so it never needs to merge or make conflict copies of them.

### Why not one file?

Syncthing copies whole files and can't merge two edits. If two phones both changed one shared file before they had synced, Syncthing would keep one version and rename the other to a `.sync-conflict` copy, and whatever was only in that copy would silently drop out of the budget. Separate logs make that impossible. The logs are split by month so each file stays small and quick to sync and read.

So a normal folder has a plan file and one log per device for each month: with two phones, three files a month.

### Device ids and reinstalls

On Android, the device id comes from the phone itself (a hash of Android's per-app id), so reinstalling Epoch keeps the same id and carries on writing the same logs. It changes after a factory reset. Versions before 1.4.0 picked a random id at each install, so older folders may have several ids from one phone. In the browser, clearing the site's data starts a new id.

Old ids can be tidied up from **Settings → Devices**: Epoch copies an old device's lines into this device's logs exactly as written, checks they're all there, and then deletes the old files. Every entry keeps its id, so the budget doesn't change, and doing it twice (or on a device that's still in use) can't double-count anything; the merge simply ignores ids it has already seen.

## Nothing is rewritten

Logs are only ever added to, one line per change (this is called event sourcing):

- **add** records a new expense or refund,
- **income** records extra income, which has no category,
- **edit** records a change to an existing entry, naming it by id,
- **delete** records that an entry was removed.

Undo works the same way: it adds lines that reverse the last change (a delete for an add, an edit back to the old values, or a fresh copy of a deleted entry). Nothing is ever taken out of a log.

To show the month, Epoch reads every device's log, puts all the lines in one order and replays them. Every device uses the same rules and the same order, so every device ends up with the same list of transactions. The JavaScript and Kotlin versions of these rules are tested to give identical results.

## The merge rules

1. Read every file named `tx-<device>-<YYYY-MM>.jsonl` for the month. Skip anything containing `.sync-conflict-`.
2. Read each line on its own.
   - A last line with no newline at the end is a write still in progress (Syncthing is mid-copy). Skip it quietly.
   - Any other line that isn't valid is skipped and counted, and a banner says how many.
3. Sort all events by timestamp (`ts`, as milliseconds), then file name, then line number. Timestamps are parsed with one strict ISO-8601 rule on every platform, so the order never depends on a device's time zone.
4. Apply them in that order:
   - **add** and **income:** the first one for an id wins; later ones with the same id are ignored.
   - **delete:** the target is gone for good, whatever order things arrive in.
   - **edit:** only the fields in the edit (amount, category, note, date or person) are changed, so the most recent edit wins for each field. A category in an edit of extra income is ignored. An edit that would move the date into another month is ignored (see below).

## Moving an entry to another month

Each month has its own log files, so moving an entry from November to December is saved as a **delete** in November's log and an **add** (or **income**) in December's.

## Fixed bills logged twice

When you log a [fixed bill](Rollover-and-Fixed-Bills.md#fixed-bills), its id isn't random: it's `fixed-<category>-<month>`, for example `fixed-cat_housing-2026-12`. If two devices both log the mortgage while offline, both write an add with the same id, and the "first add wins" rule keeps just one. If you delete it and log it again, the new one gets `-r2`, `-r3` and so on.

## The plan file

The plan is the one file more than one device can write. It changes rarely and on purpose, so Epoch handles it differently. A new month doesn't create a plan file at all: it uses the newest plan before it, and gets a file only when someone changes its plan. So the start of a month never has two devices racing to create the same file.

- It's written whole, never appended. In the browser that's through a temporary file that's swapped in; on Android it's truncated and rewritten.
- If two devices change it while apart, Syncthing keeps both and names one a conflict copy. Epoch uses the main file and shows a banner.
- If the plan file is unreadable because it's still arriving, the Plan tab waits instead of offering to create a new one, so nothing overwrites it. Adding expenses keeps working using the newest plan that can be read.

## Healing a torn line

If a device's own log ends with an unfinished line (say the phone died mid-write), the next time it adds something it starts on a fresh line first, so the new event is never glued to the broken one.

## Noticing changes

Neither Android nor browsers can reliably tell an app when another program changes a file, so Epoch checks: every 3 seconds in the browser and every 4 seconds on Android, while it's open. A check only lists the folder and compares names, sizes and modified times; files are read again only if they changed.
