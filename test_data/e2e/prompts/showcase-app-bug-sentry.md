Create a production-ready single-file web app in ONE `index.html` (HTML/CSS/Vanilla JS only).

GOAL
Build **“BUG SENTRY”** - issue tracker - SPA with routes:
#/issues, #/board, #/issue/:id, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Issues table with filters + search + sorting
- Bulk select + bulk actions (status/assignee/label)
- Board lanes (New/Triaged/In Progress/QA/Done) with accessible move menu
- Issue detail with:
  - tabs (Details/Activity/Related)
  - activity timeline of events
  - markdown-like preview (basic: **bold**, `code`, lists)
- SLA badge computed from createdAt
- Toasts + empty states + skeletons

DELIVERABLE
Single index.html.

Save the result as `index.html` in the project root.
