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

It's recursive: last month's available amount includes its own carry, and so on back. It stops at the first month with no plan, or after 24 months. It works across years, so December carries into January.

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

## Left to spend and safe per day

```
left = total available − total spent
safe per day = max(0, left) / days left in the month, including today
```

## Unallocated

```
unallocated = income − sum of allocated
```

If it's negative, you've planned more than you earn and the Plan pie shows a red ring.
