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

## Starting a new month

Use the arrows next to the month name to move between months. When you reach a month with no plan, you can:

- **Clone** the most recent month that has a plan. You get the same income and categories, and rollover balances carry over, including from December into January.
- Start with **Starter categories**.
- Start with a **Blank plan**.

You can plan ahead for next month at any time. Tap the month name to jump back to the current month.

## When two people edit the plan

The plan is the one file that more than one device writes. If two people change it while their devices can't see each other, Syncthing keeps both versions, and Epoch shows a banner about a "sync conflict copy". Epoch uses the main file. Open the conflict copy in a text editor if you want to see what the other person changed, then delete it. See [Troubleshooting](Troubleshooting.md#syncthing-conflict-copy-ignored).

If the plan file is still being copied when you open the Plan tab, Epoch shows **Waiting for Syncthing…** instead of offering to create a new plan, so it can never overwrite a plan that's on its way. Adding expenses keeps working in the meantime.
