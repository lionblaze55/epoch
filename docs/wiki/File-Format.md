# File format

Everything Epoch knows is in these files. They're plain UTF-8 text, so you can read them in any editor.

## File names

| File | Contents |
|---|---|
| `plan-YYYY-MM.json` | The plan for one month. Months without one use the newest plan before them |
| `tx-<device>-YYYY-MM.jsonl` | One device's changes for one month, one JSON object per line |

Anything else in the folder is ignored, including Syncthing's `.sync-conflict-` copies and its temporary files.

## Plan

```json
{
  "month": "2026-12",
  "income": 6500,
  "updated_at": "2026-12-01T10:00:00.000Z",
  "categories": [
    {
      "id": "cat_groceries",
      "name": "Groceries",
      "color": "#34C38F",
      "icon": "cart",
      "allocated": 900,
      "rollover": true,
      "fixed_recurring": false
    }
  ]
}
```

| Field | Meaning |
|---|---|
| `month` | The month this plan is for |
| `income` | Take-home pay for the month, in dollars |
| `updated_at` | When it was last saved |
| `categories[].id` | Stable id; transactions refer to it. Never reuse an id for a different category |
| `categories[].name` | Shown everywhere |
| `categories[].color` | `#RRGGBB` |
| `categories[].icon` | Optional. One of the built-in icon names. If missing or unknown, Epoch picks one from the name |
| `categories[].allocated` | Planned amount, in dollars |
| `categories[].rollover` | Carry leftovers into next month ([Rollover](Rollover-and-Fixed-Bills.md#rollover)) |
| `categories[].fixed_recurring` | A fixed monthly bill ([Fixed bills](Rollover-and-Fixed-Bills.md#fixed-bills)) |
| `removed` | Optional. Ids of categories taken out of this month on purpose, so the Plan tab doesn't offer them back ([Missing categories](Planning-a-Month.md#missing-categories)) |

## Transaction log lines

Each line is one complete JSON object. Lines are never changed or removed.

```json
{"op":"add","id":"5d0c…","ts":"2026-12-14T14:22:00.000Z","date":"2026-12-14","device":"android-a8f3","author":"Sam","cat_id":"cat_groceries","amount":84.5,"note":"Aldi"}
{"op":"income","id":"c3e8…","ts":"2026-12-14T17:10:00.000Z","date":"2026-12-14","device":"android-a8f3","author":"Sam","amount":150,"note":"Gift from Grandma"}
{"op":"edit","id":"91b2…","target_id":"5d0c…","ts":"2026-12-14T18:03:11.000Z","device":"linux-3fa1","cat_id":"cat_household","note":"Aldi - cleaning supplies"}
{"op":"delete","id":"77aa…","target_id":"5d0c…","ts":"2026-12-15T08:40:00.000Z","device":"linux-3fa1"}
```

| Field | Used by | Meaning |
|---|---|---|
| `op` | all | `add` (spending or a refund), `income` (extra income), `edit` or `delete` |
| `id` | all | Unique id of this line (for `add` and `income`, also the entry's id) |
| `ts` | all | When the line was written, ISO-8601 in UTC. Decides the order lines are applied in |
| `device` | all | The device that wrote it |
| `target_id` | edit, delete | The entry being changed |
| `date` | add, income, edit | The day of the purchase, or the day the income came in, `YYYY-MM-DD` |
| `author` | add, income, edit | Whose spending it is, or who received the income |
| `logged_by` | add, income | Who typed it in. Only written when that's someone other than `author` |
| `cat_id` | add, edit | Category id from the plan. Extra income has none |
| `amount` | add, income, edit | Dollars. Negative for a refund. Always more than zero for income |
| `note` | add, income, edit | Free text, up to 200 characters |

An edit only includes the fields that changed.

`income` lines are new in version 1.6.0. Older versions ignore them, so their spending totals stay right, but they show a banner about unreadable lines until they're updated.

## Money

Inside the apps all amounts are whole cents, so there are no rounding errors. In the files they're written as plain numbers in dollars with no trailing zeros: `84.5`, `900`, `84.55`.

## Editing files by hand

It's safe as long as you close Epoch on every device first, keep each log line as one complete object on one line, and don't change ids. The easiest way to fix a transaction by hand is to add an `edit` line to your own device's log rather than changing an existing line.
