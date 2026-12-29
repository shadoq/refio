Create a production-ready **single-file web app** in ONE `app_task_atlas_{{MODEL_ID}}_01.html` using only HTML + CSS + Vanilla JS.

GOAL
Build **“TASK ATLAS”** - tasks, kanban, calendar, reports - as a single-page app with hash routes:
#/dashboard, #/board, #/calendar, #/reports, #/settings (and #/login optional).

TECH (STRICT)
- One file: app_task_atlas_{{MODEL_ID}}_01.html only (inline CSS/JS)
- No external libs
- Use hash routing (location.hash) + simple view renderer
- Data is mock in JS; may persist via localStorage

DESIGN DIRECTION
Modern SaaS UI: clean layout, sidebar + topbar, light/dark toggle, consistent spacing.
A11y + perf + reduced motion support.

CORE UI
- App shell: sidebar nav (active highlight), topbar search, avatar menu (mock).
- Toast system, modal system (focus trap).

FEATURES (MUST)
1) Board (Kanban): Backlog/In Progress/Review/Done
   - Move tasks via accessible “Move to…” menu (drag optional)
   - Task modal: title, description, labels chips, assignee, due date, checklist
2) Calendar:
   - Month grid + agenda list
   - Create task from selected date
3) Reports:
   - Lightweight charts using pure CSS/JS (no libraries): bar chart + donut (SVG)
   - Insights cards computed from mock data
4) Settings:
   - Theme toggle
   - Reset demo data
   - Export/Import JSON (client-side)

DATA
- Seed 20 tasks, 6 labels, 4 assignees in JS
- Optional localStorage persistence with versioning

IMAGERY
Avatars can be initials; optional remote:
https://source.unsplash.com/featured/256x256?portrait

DELIVERABLE
Return only the single app_task_atlas_{{MODEL_ID}}_01.html content.

QUALITY BAR
Feels like a real SaaS product UI, coherent flows, no broken states.

Save the result as `app_task_atlas_{{MODEL_ID}}_01.html` in the project root.
