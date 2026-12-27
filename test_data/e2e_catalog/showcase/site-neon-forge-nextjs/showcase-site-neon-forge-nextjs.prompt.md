Create a production-ready, visually stunning website with a **cyberpunk product studio** theme.

GOAL
Build a single-page (optional /work/[slug]) website for a fictional studio:
**“NEON FORGE”** - design + engineering for ambitious startups.

TECH STACK (use exactly this unless something breaks)
- Next.js (latest stable) + TypeScript
- Tailwind CSS
- Framer Motion (scroll/entrance animations)
- next/image for optimized images
- No backend required (mock data in code)

DESIGN DIRECTION
- Cyberpunk minimal: near-black base, neon edge highlights,
  subtle scanlines/noise (very light), holographic gradients.
- Palette: #070A12 background, #EAF0FF text, accents: electric blue ↔ hot pink ↔ acid green.
- Typography: premium geometric headings + readable body.
- Micro-interactions: hover glow rings, slight tilt on cards, animated underline,
  shimmering borders, smooth section reveal.
- Responsive: mobile-first; looks excellent on iPhone + 4K desktop.
- Accessibility: contrast, focus states, keyboard nav, semantic headings, aria labels.
- Performance: keep animation lightweight, lazy-load imagery.

PAGES / SECTIONS
1) Sticky glass navbar: logo + anchors (Work, Process, Results, Pricing, Contact) + CTA “Book a Call”.
2) HERO
   - Headline: “Ship products that feel inevitable.”
   - Subtext: short pitch + credibility line (years, launches, etc. mock)
   - Primary CTA: “Start a Project”
   - Secondary CTA: “View Work”
   - Cinematic hero background + animated gradient overlay + subtle noise.
3) SELECTED WORK (grid of 6)
   - Each card: project name, industry tag, 1-line outcome, metric (“+32% conversion” mock)
   - Hover: shimmer, tilt, quick facts reveal
   - Click: modal or /work/[slug] (optional)
4) PROCESS (4 steps)
   - Discover → Design → Build → Launch
   - Animated progress line on scroll + step cards
5) RESULTS
   - Metrics grid (8) + mini case highlights (3)
6) PRICING (3 tiers + custom)
   - “Sprint / Product / Partner”
   - Feature list, “Best for” line, CTA
7) TESTIMONIALS
   - Carousel or stacked cards, include roles & companies (fictional)
8) CONTACT
   - Form fields: name, email, company, budget (select), timeline, message
   - Validate client-side; on submit show toast “Request received”
9) FOOTER
   - Minimal; links; “Image Credits” list

IMAGERY (IMPORTANT)
Use attractive photos **from the web** that are safe to use.
Prefer **Unsplash Source** (no API key).
- Use remote images (do NOT commit copyrighted assets).
- Configure Next.js to allow the remote image domains.
- Provide “Image Credits” in footer.
Use these remote image URLs:
- Hero: https://source.unsplash.com/featured/2400x1400?cyberpunk,city,night
- Work cards:
  1) https://source.unsplash.com/featured/1200x900?neon,interface
  2) https://source.unsplash.com/featured/1200x900?startup,team,night
  3) https://source.unsplash.com/featured/1200x900?ai,lab,lighting
  4) https://source.unsplash.com/featured/1200x900?product,design,dark
  5) https://source.unsplash.com/featured/1200x900?code,terminal,neon
  6) https://source.unsplash.com/featured/1200x900?futuristic,architecture

FEATURE POLISH (make it feel premium)
- Use two Google fonts (e.g., Space Grotesk + Inter).
- Add subtle animated gradient blob behind hero text.
- Thin animated conic-gradient borders for CTAs and key cards.
- Scroll-based section reveal (Framer Motion).
- Active section highlight in navbar while scrolling.
- Floating “Book a Call” button on mobile.
- SEO metadata (title, description, OpenGraph) + nice SVG favicon.

PROJECT STRUCTURE
- /app with layout, page, components folder
- components: Navbar, Hero, WorkGrid, Process, Results, Pricing, Testimonials, ContactForm, Footer
- data: work + testimonials + pricing (typed)
- utilities: classnames helper
- Tailwind config with custom colors, gradients, shadows

DELIVERABLES
1) Complete repo that runs:
   - npm install
   - npm run dev
   - npm run build
2) README.md with:
   - What it is
   - How to run
   - Image credits note
3) Ensure it looks “finished”: spacing, typography scale, consistent radii (rounded-2xl), shadows, transitions.

QUALITY BAR
This must look like a premium studio landing page (Apple-level polish). No template-y feel.

Now implement it end-to-end.

Put the project in the current folder, with `package.json` in its root, so that `npm install` and `npm run build` work there.
