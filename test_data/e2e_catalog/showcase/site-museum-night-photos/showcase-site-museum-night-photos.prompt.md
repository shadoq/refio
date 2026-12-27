Create a production-ready single-file website in one html file.

GOAL
Build a premium event landing page for **“ARTIFACT:
Museum Night”** - a ticketed night museum event with ticket selection, but no real payment.

TECH / STRICT
- One html file only.
- HTML, CSS, and Vanilla JavaScript only.
- No frameworks.
- No libraries.
- Inline CSS and inline JS.
- Remote images are allowed.
- Must work by opening the file directly in a browser.

DESIGN DIRECTION
Create a visually striking cinematic museum-night website.

The design should feel like:
- luxury museum after dark
- velvet darkness
- golden spotlights
- quiet mystery
- art-house cinema
- premium cultural event

Visual style:
- dark velvet / near-black background
- deep burgundy and midnight navy gradients
- soft spotlight effects
- elegant serif headlines
- modern readable sans-serif body text
- thin gold dividers
- subtle grain/noise overlay using CSS only
- large editorial hero layout
- asymmetric image cards
- glass-like dark panels
- premium ticket cards
- smooth hover states
- scroll reveal animations
- strong typography hierarchy

Color palette:
- Background: `#070506`
- Velvet: `#1a0710`
- Burgundy: `#3a0f1d`
- Midnight navy: `#07111f`
- Gold: `#d6ad60`
- Soft gold: `#f3d79b`
- Ivory text: `#f8efe2`
- Muted text: `#b9a999`
- Panel: `rgba(255, 244, 220, 0.06)`
- Border: `rgba(214, 173, 96, 0.28)`

TYPOGRAPHY
Use CSS font stacks only:
- Headlines: `Georgia`, `Times New Roman`, serif
- Body: `Inter`, `system-ui`, `Segoe UI`, sans-serif

LAYOUT
Single-page landing with sticky navbar and smooth scrolling.

SECTIONS

1. Navbar
- Logo: ARTIFACT
- Links:
  - Program
  - Artists
  - Venue
  - Tickets
  - FAQ
- CTA button: “Get Tickets”
- Active nav state while scrolling
- Mobile responsive menu

2. Hero
- Full cinematic hero section
- Large serif headline:
  “Museum Night, Reimagined”
- Event name:
  “ARTIFACT: Museum Night”
- Date/time/place:
  - 18 October 2026
  - 19:00-02:00
  - The Old Gallery, Warsaw
- CTAs:
  - Get Tickets
  - Save to Calendar
- Hero image:
  `https://source.unsplash.com/featured/2400x1400?museum,night`
- Add dark overlay and spotlight gradient
- Add small event metadata badges

3. Concept / Intro
- Short editorial paragraph about the event
- 3 feature cards:
  - After-hours exhibitions
  - Live performances
  - Guided hidden-room tours

4. Program Timeline
Hour-by-hour vertical timeline:
- 19:00 - Doors Open
- 19:30 - Curator Welcome
- 20:00 - Hidden Collection Tour
- 21:00 - Live Ambient Performance
- 22:00 - Sculpture Hall Projection
- 23:00 - Artist Talk
- 00:00 - Midnight Gallery Walk
- 01:00 - Closing Sound Session

Each timeline item should have:
- time
- title
- short description
- location tag

5. Artists / Speakers
Show 8 artist/speaker cards.

Each card:
- image
- name
- role
- short teaser
- “View details” button

Use these images:
1. `https://source.unsplash.com/featured/1200x900?gallery,art`
2. `https://source.unsplash.com/featured/1200x900?exhibition,lights`
3. `https://source.unsplash.com/featured/1200x900?sculpture,museum`
4. `https://source.unsplash.com/featured/1200x900?museum,crowd`
5. `https://source.unsplash.com/featured/1200x900?art,installation`
6. `https://source.unsplash.com/featured/1200x900?theater,stage`

Reuse images if needed.

Artist modal:
- accessible modal
- name
- role
- image
- longer bio
- session time
- close button
- close on ESC
- close on backdrop click

6. Venue
Venue section should include:
- venue name
- address
- travel tips
- accessibility notes
- parking / public transport notes

Add a simple inline SVG map mock:
- gallery block
- nearby street lines
- metro/bus marker
- entrance marker
- gold route line

7. Ticket Tiers
Show 3 premium ticket cards:

Tier 1:
- Night Pass
- €29
- Entry after 19:00
- Main exhibition access
- Program access

Tier 2:
- Curator Pass
- €59
- Everything in Night Pass
- Hidden collection tour
- Reserved artist talk seating

Tier 3:
- Patron Pass
- €129
- Everything in Curator Pass
- VIP lounge access
- Signed event print
- Priority entrance

Each card:
- select tier button
- recommended badge for Curator Pass
- hover highlight

Ticket modal checkout mock:
- selected tier
- attendee name
- email
- number of tickets
- total price
- checkbox for terms
- confirm reservation button
- validation
- success message / toast
- no real payment

8. FAQ Accordion
Include at least 6 questions:
- Is payment processed on this page?
- Can I arrive late?
- Are photos allowed?
- Is the venue accessible?
- Can I change my ticket tier?
- How do I save the event to my calendar?

9. Newsletter
- Email input
- Submit button
- Inline validation
- Toast after signup

10. Footer
- ARTIFACT logo
- event credits
- social-style text links
- copyright
- small note: “Demo landing page - no real ticket purchase.”

SPECIAL FEATURE - SAVE TO CALENDAR
Add a “Save to Calendar” button.

Requirements:
- Generate a downloadable `.ics` file client-side using JavaScript.
- Event title:
  `ARTIFACT: Museum Night`
- Start:
  `20261018T190000`
- End:
  `20261019T020000`
- Location:
  `The Old Gallery, Warsaw`
- Description:
  `A cinematic after-hours museum event with exhibitions, performances, talks, and guided tours.`
- File name:
  `artifact-museum-night.ics`
- Use a Blob and temporary download link.
- The button must work without backend.

INTERACTIONS / POLISH
- Smooth scroll for nav links.
- Active nav state.
- Scroll reveal animations.
- Accessible modals.
- FAQ accordion.
- Toast notifications.
- Ticket tier selection modal.
- Form validation.
- Mobile responsive layout.
- Buttons must have visible hover/focus states.
- No console errors.

SEO / META
Include:
- title
- meta description
- Open Graph title
- Open Graph description
- Open Graph image
- simple inline SVG favicon using data URI

IMAGERY
Hero:
`https://source.unsplash.com/featured/2400x1400?museum,night`

Gallery images:
1. `https://source.unsplash.com/featured/1200x900?gallery,art`
2. `https://source.unsplash.com/featured/1200x900?exhibition,lights`
3. `https://source.unsplash.com/featured/1200x900?sculpture,museum`
4. `https://source.unsplash.com/featured/1200x900?museum,crowd`
5. `https://source.unsplash.com/featured/1200x900?art,installation`
6. `https://source.unsplash.com/featured/1200x900?theater,stage`

ACCEPTANCE CRITERIA
- One working html file.
- No external libraries.
- Remote images load correctly.
- Sticky navbar works.
- Active nav state works.
- Hero looks cinematic and premium.
- Program timeline is visible and readable.
- 8 artist/speaker cards exist.
- Artist modal works.
- Venue section includes inline SVG map mock.
- 3 ticket tiers exist.
- Ticket modal checkout mock works.
- FAQ accordion works.
- Newsletter form validates email.
- Toast notifications appear.
- `.ics` file downloads correctly.
- Page is responsive on mobile.
- No console errors.

DELIVERABLE
- Save the implementation to the file "website_museum_{{MODEL_ID}}_01.html"
- Create a production-ready single-file website in one html file.
