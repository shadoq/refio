# Expense tracker - how it should behave

`tracker.html` is the whole application: one file, no libraries, no server. Data lives in `localStorage` under the key `expenses-v1`.

## Entries

- An entry has a date, a description, a category and an amount. Amounts have at most two decimal places and are kept exactly to the cent; the sum of 0.10 and 0.20 is 0.30.
- Adding an entry needs a date, a description that is not blank and an amount greater than zero. Otherwise nothing is added and the message under the form says what is wrong.
- The description is plain text. Whatever the user types is shown exactly as typed.
- Every change (add, edit, delete, undo, import, budget) is saved at once and is still there after a reload.
- "Edit" loads an entry into the form; "Save" changes that entry, "Cancel" leaves it as it was.
- "Delete" removes the entry of that row. "Undo" brings the last deleted entry back.

## List

- Newest date first; entries of the same date in the order they were added.
- The month filter shows the entries of that calendar month, from its first day to its last, both included.
- The category filter and the search work together with the month filter. The search looks in the description and ignores upper and lower case.
- "Total" is the sum of the entries that are visible.
- The summary lists each category among the visible entries with its sum, the largest first.

## Budget

- The budget is an amount per month and is compared with everything spent in the month chosen in the month filter, whatever the other filters say. Without a chosen month or without a budget the status is empty.
- Below 80% of the budget the status is "ok". From exactly 80% up to and including 100% it is "near". Above 100% it is "over".

## CSV

- "Export" writes the visible entries into the text box, in the order of the list: a header line `date,description,category,amount`, then one line per entry, with amounts like `12.50`.
- A field that contains a comma, a double quote or a line break is wrapped in double quotes, and double quotes inside it are doubled.
- "Import" adds the entries from the text box to the existing ones and understands everything "Export" writes.
