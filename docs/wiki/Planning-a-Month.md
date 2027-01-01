# Planning a month

Each month has its own plan: how much comes in, and how you want to split it. The **Plan** tab is where you set it up, usually once at the start of the month.

## Income

Enter your household's take-home pay for the month at the top. Everything else on the page is measured against it.

## Categories

Each category has a name, an amount, and an icon and colour. You can set the amount three ways, and they stay in step:

- type a dollar amount,
- type a percentage of income,
- or drag the slider (it moves in half-percent steps).

Use the **⋮** menu on a category to change its icon and colour, move it up or down, or remove it. Removing a category doesn't delete spending already logged against it; that spending shows as **Uncategorized** until you move it to another category from [Activity](Activity.md).

### Icons and colours

Tap a category's icon to open the picker. There are 52 icons and a palette of colours. If you never pick one, Epoch chooses an icon from the name: "Groceries" gets a cart, "Student loan" a graduation cap, "Pets" a paw print. **Auto icon** in the picker goes back to that guess.

## The pie

The donut at the top shows the plan as you build it.

- **Unallocated** is the grey slice: income you haven't given a job yet. The number under the pie tells you how much is left to assign.
- If you plan more than you earn, the pie gets a red outer ring and shows how much you're over.
- Tap a slice to see its amount and highlight that category in the list.

Changes save on their own about a second after you stop editing. "Saved" appears next to the Categories heading once they're written to the folder.

## Rollover and fixed bills

Every category has two switches:

- **Rollover** carries what's left (or what you overspent) into next month's amount.
- **Fixed bill** is for bills that are the same every month, like the mortgage or phone. You can log them with one tap.

Both are explained on [Rollover and fixed bills](Rollover-and-Fixed-Bills.md).

## New months

There's nothing to set up when a new month starts. Every month uses the most recent plan before it, so your plan simply carries on, along with any rollover balances (including from December into January).

You only touch the plan when something changes. Open the month, change what you need, and that month keeps its own version from then on. Later months follow the new version, and earlier months keep theirs.

A month that's still using an earlier plan says so at the top of the Plan tab ("Using your plan from November"). For example, if your plan last changed in October, then November, December and January all use October's plan. If you raise the groceries amount while looking at January, January and every month after it use the new amount, and November and December stay as they were.

### Missing categories

Once a month has its own version of the plan, it doesn't pick up categories you add to an earlier month afterwards. This can happen if someone changes January's plan early and then adds a category to December.

When that happens, the top of the Plan tab lists the categories that last month has and this month doesn't:

- **Add them** brings them in exactly as they were, with their amounts, icons and switches. Rollover and history stay connected.
- **Leave out** keeps them out of this month, and Epoch won't ask about them again.

A category you remove yourself isn't offered back. Don't make a missing category again by hand: Epoch would treat it as a new one, without the old one's rollover or history.

Use the arrows next to the month name to move between months, including months ahead. Tap the month name to jump back to the current month.

The very first time, before there's any plan, the Plan tab offers **Starter categories** (a common household set to adjust) or a **Blank plan**.

## When two people edit the plan

The plan is the one file that more than one device writes. If two people change it while their devices can't see each other, Syncthing keeps both versions, and Epoch shows a banner about a "sync conflict copy". Epoch uses the main file. Open the conflict copy in a text editor if you want to see what the other person changed, then delete it. See [Troubleshooting](Troubleshooting.md#syncthing-conflict-copy-ignored).

If the plan file is still being copied when you open the Plan tab, Epoch shows **Waiting for Syncthing…** instead of offering to create a new plan, so it can never overwrite a plan that's on its way. Adding expenses keeps working in the meantime.
