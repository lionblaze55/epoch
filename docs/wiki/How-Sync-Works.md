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

## Nothing is rewritten

Logs are only ever added to, one line per change (this is called event sourcing):

- **add** records a new expense or refund,
- **edit** records a change to an existing entry, naming it by id,
- **delete** records that an entry was removed.

To show the month, Epoch reads every device's log, puts all the lines in one order and replays them. Every device uses the same rules and the same order, so every device ends up with the same list of transactions. The JavaScript and Kotlin versions of these rules are tested to give identical results.

## The merge rules

1. Read every file named `tx-<device>-<YYYY-MM>.jsonl` for the month. Skip anything containing `.sync-conflict-`.
2. Read each line on its own.
   - A last line with no newline at the end is a write still in progress (Syncthing is mid-copy). Skip it quietly.
   - Any other line that isn't valid is skipped and counted, and a banner says how many.
3. Sort all events by timestamp (`ts`, as milliseconds), then file name, then line number. Timestamps are parsed with one strict ISO-8601 rule on every platform, so the order never depends on a device's time zone.
4. Apply them in that order:
   - **add:** the first add for an id wins; later adds with the same id are ignored.
   - **delete:** the target is gone for good, whatever order things arrive in.
   - **edit:** only the fields in the edit (amount, category, note, date or person) are changed, so the most recent edit wins for each field. An edit that would move the date into another month is ignored (see below).

## Moving an entry to another month

Each month has its own log files, so moving an entry from November to December is saved as a **delete** in November's log and an **add** in December's.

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
