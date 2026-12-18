# Budget maths

The exact rules behind the numbers on [Insights](Insights.md) and [Plan](Planning-a-Month.md). Both apps use the same rules, and the tests check they give identical results.

## Available

For each category, the amount available this month is:

```
available = allocated + carry
```

`allocated` is the amount in the plan. `carry` comes from last month, if rollover is on.

## Carry

```
carry(this month) = rollover ? available(last month) − spent(last month) : 0
```

It's recursive: last month's available amount includes its own carry, and so on back. A month without a plan file of its own uses the newest plan before it (see [Which plan a month uses](#which-plan-a-month-uses)), so carry passes through those months too. It stops before the first plan, or after 24 months. It works across years, so December carries into January.

A positive carry means money left over; a negative one means overspending being paid back.

## Spent

The sum of all transactions in the category this month, after [merging](How-Sync-Works.md#the-merge-rules). Refunds are negative and reduce it. Transactions whose category isn't in the plan count as **Uncategorized**.

## How far through the month

```
elapsed = today's day of the month / days in the month
```

On the 14th of December that's 14 / 31 = 45%. Past months count as 100% and future months as 0%.

## Pace

For each category:

| Status | Rule |
|---|---|
| Over | spent > available |
| Ahead of pace | spent / available > elapsed + 10 percentage points (never for fixed bills) |
| On track | anything else |

The 10-point margin stops a single big shop early in the month from raising the alarm.

## Left to spend

```
left = total available − total spent
```

## Month-end forecast

For the current month, each category gets a projected total:

```
fixed bill:  projected = max(spent, available)
other:       projected = spent + rate × days left after today

             rate   = w × (spent so far ÷ day of month) + (1 − w) × (available ÷ days in month)
             w      = min(1, day of month ÷ 7)
```

The weight `w` means the projection leans on your plan in the first week and on your actual spending after that. Negative spending (more refunds than purchases) counts as zero for the rate.

```
projected total = sum of every category's projection + uncategorized spending
forecast        = total available − projected total     (positive: under budget)
```

A finished month shows `total available − total spent`. A month that hasn't started has no forecast.

## Compared with last month

```
this month  = everything spent so far this month
last month  = everything spent last month up to the same day of the month
```

Both leave out fixed bills logged with one tap. A finished month is compared with the whole of the month before. Each category gets the same comparison.

## Spending per person

Each transaction counts toward its `author`. Fixed bills logged with one tap (their ids start with `fixed-`) are left out and totalled separately as shared bills. A person's share is their total divided by everyone's totals (ignoring anyone whose total is negative because of refunds).

The list of people you can log for is everyone with spending in this month or the two before it, plus any names added on the device.

## Which plan a month uses

A month with its own `plan-YYYY-MM.json` uses that file. A month without one uses the newest readable plan before it, from up to 24 months back. Its income and categories are the same, and its own spending and carry are worked out as usual. The first time you change that month's plan, Epoch writes a plan file for it.

If a month's plan file exists but can't be read yet (it's still syncing), Epoch shows the earlier plan's numbers in the meantime, and won't let you edit the plan until the file has arrived.

## Unallocated

```
unallocated = income − sum of allocated
```

If it's negative, you've planned more than you earn and the Plan pie shows a red ring.
