Create a production-ready single-file web app in ONE `app_invoice_pilot_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS only).

GOAL
Build **“INVOICE PILOT”** - clients + invoices - as SPA with hash routes:
#/dashboard, #/clients, #/client/:id, #/invoices, #/invoice/new, #/invoice/:id, #/settings

TECH (STRICT)
One app_invoice_pilot_{{MODEL_ID}}_01.html; inline CSS/JS; no libs; hash routing; localStorage optional.

DESIGN
Accounting SaaS: tables, forms, clarity, excellent print layout.

FEATURES (MUST)
- Clients CRUD (name, email, address, tax id mock, notes)
- Invoice builder:
  - line items table (desc, qty, unit price, VAT rate, discount)
  - totals net/VAT/gross computed live
  - statuses Draft/Sent/Paid/Overdue (computed by due date)
- Invoice preview:
  - “Print / Save as PDF” button using window.print
  - dedicated @media print CSS for clean PDF-like layout
- Export/Import JSON
- Validation + inline errors + toasts + confirm dialogs

IMAGERY
Minimal. Logo as inline SVG. No external assets.

DELIVERABLE
Single app_invoice_pilot_{{MODEL_ID}}_01.html only. Must be fully usable.

Save the result as `app_invoice_pilot_{{MODEL_ID}}_01.html` in the project root.
