Create a production-ready, visually stunning **single-file** website in ONE
`web_aurora_luxe_{{MODEL_ID}}_01.html` using only **HTML + CSS + Vanilla JS**.

GOAL
Build a single-page website for fictional brand:
**“AURORA LUXE TRAVEL”** - ultra-premium concierge trips.

TECH (STRICT)
- One file: web_aurora_luxe_{{MODEL_ID}}_01.html only
- Inline <style> and <script>
- No external JS/CSS libraries, no build tools
- Remote images only (Unsplash Source)
- Works by just opening the file in a browser

DESIGN DIRECTION
- Futuristic luxury: dark mode, glassmorphism, neon accents, animated gradients,
  premium typography (system fonts; emulate premium).
- Palette: near-black background, icy white text, cyan↔purple↔magenta accents, subtle gold highlights.
- Micro-interactions: hover lift, glow rings, animated borders, smooth section reveal,
  subtle parallax-like hero (CSS/JS).
- Responsive: mobile-first, looks excellent on iPhone + 4K desktop.
- Accessibility + performance + prefers-reduced-motion.

SECTIONS
1) Skip link + Sticky glass navbar (logo + anchors + CTA “Request Itinerary”).
2) HERO with:
   - Big headline “Beyond First Class.”
   - Subtext pitch
   - Primary CTA “Design My Trip”
   - Secondary CTA “Explore Destinations”
   - Hero background image + animated gradient overlay + subtle noise (CSS)
3) DESTINATIONS grid (6 cards):
   - name, region, vibe, “from €X,XXX”
   - hover shimmer + slight tilt + quick facts
   - click opens accessible modal with details (focus trap, ESC close)
4) SIGNATURE EXPERIENCES (3-5)
5) MEMBERSHIP TIERS (3)
6) TESTIMONIALS (carousel built in vanilla JS; keyboard accessible)
7) CONCIERGE FORM:
   - name, email, dates, travelers, interests chips, budget select, notes
   - client validation, inline errors, submit toast “Request received”
8) FOOTER with Image Credits

IMAGERY (USE EXACT URLS; if any fails, pick similar Unsplash Source)
Hero: https://source.unsplash.com/featured/2400x1400?luxury,travel
Cards:
1) https://source.unsplash.com/featured/1200x900?maldives,resort
2) https://source.unsplash.com/featured/1200x900?tokyo,night,skyline
3) https://source.unsplash.com/featured/1200x900?switzerland,alps,luxury
4) https://source.unsplash.com/featured/1200x900?dubai,luxury,hotel
5) https://source.unsplash.com/featured/1200x900?safari,lodge,luxury
6) https://source.unsplash.com/featured/1200x900?yacht,mediterranean

FEATURE POLISH (MUST)
- Section reveal on scroll (IntersectionObserver)
- Active section highlight in navbar while scrolling
- Floating CTA button on mobile
- Animated conic-gradient border around primary CTA + key cards
- Toast system (vanilla)
- Light “aurora blob” gradient behind hero text (CSS animation)
- SEO meta + OG + inline SVG favicon

DELIVERABLE
Return a single `web_aurora_luxe_{{MODEL_ID}}_01.html` file content only.

QUALITY BAR
Must look like a high-end luxury brand landing page.
No template feel.
No lorem ipsum except minimal.
