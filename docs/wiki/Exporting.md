# Exporting to a spreadsheet

Epoch can save your spending as CSV files, which open in Excel, Google Sheets, Numbers and LibreOffice. Amounts are plain numbers, so you can add them up, sort them and make charts.

## Where to find it

- **Settings → Export** has four buttons:
  - **[month] transactions:** everything logged in the month you're looking at.
  - **[year] transactions:** everything logged that year.
  - **[year] by category and month:** the year summary described below.
  - **Everything:** every transaction in your folder, from the first month to now.
- **Insights → Year → Export** saves the year summary for the year on screen.

On Android, Epoch asks where to save the file. In the browser, it goes to your downloads folder.

## Transactions file

One row per entry, oldest first.

| Column | What's in it |
|---|---|
| Date | The day it was spent, `YYYY-MM-DD` |
| Category | The category's name, or `Income` for extra income |
| Amount | A plain number like `84.50`. Refunds are negative. Empty for extra income |
| Note | The note, if any |
| Person | Whose spending it is, or who received the income |
| Logged by | Who entered it, if that was someone else |
| ID | Epoch's id for the entry; fixed bills start with `fixed-` |
| Income | The amount of an [extra income](Adding-Expenses.md#extra-income) entry. Empty for spending |

Income has its own column so that adding up **Amount** always gives what you spent.

## Year summary file

One row per category, with a column for each month, then **Total**, **Monthly average** and **Budget** (the year's budget for that category). The last four rows are **Total spent**, **Budget**, **Income** (from the plans) and **Extra income** for each month. Months that haven't happened yet, or have nothing logged, are left empty.

## Details

- The files are UTF-8 with Windows line endings, which is what Excel expects, so names with accents and emoji come through correctly.
- A note or name that starts with `=`, `+`, `-` or `@` gets an apostrophe in front, so a spreadsheet shows it as text instead of trying to run it as a formula.
- Exporting only reads your folder. Nothing in it changes, and nothing is sent anywhere.
