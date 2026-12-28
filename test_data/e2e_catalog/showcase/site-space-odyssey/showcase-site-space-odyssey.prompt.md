Build a scroll-driven storytelling page about the history of space exploration, in a single
self-contained file (HTML, CSS and JavaScript, no frameworks or libraries). The text is in English.

Use these images (public domain, mostly NASA):
- https://upload.wikimedia.org/wikipedia/commons/b/be/Sputnik_asm.jpg
  Sputnik 1, first artificial satellite, 1957 | NSSDC,
  NASA | Public domain | https://commons.wikimedia.org/wiki/File:Sputnik_asm.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e5/Yuri_Gagarin_%281961%29_-_Restoration.jpg/1280px-Yuri_Gagarin_%281961%29_-_Restoration.jpg
  Yuri Gagarin, first human in space,
  1961 | Arto Jousi / Finnish Museum of Photography | Public domain |
  https://commons.wikimedia.org/wiki/File:Yuri_Gagarin_(1961)_-_Restoration.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/1/16/Apollo_11_Launch_-_GPN-2000-000630.jpg/1280px-Apollo_11_Launch_-_GPN-2000-000630.jpg
  Apollo 11 lifts off on a Saturn V,
  16 July 1969 | NASA | Public domain | https://commons.wikimedia.org/wiki/File:Apollo_11_Launch_-_GPN-2000-000630.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/98/Aldrin_Apollo_11_original.jpg/1280px-Aldrin_Apollo_11_original.jpg
  Buzz Aldrin on the Moon, Apollo 11,
  1969 | Neil Armstrong | Public domain | https://commons.wikimedia.org/wiki/File:Aldrin_Apollo_11_original.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a8/NASA-Apollo8-Dec24-Earthrise.jpg/1280px-NASA-Apollo8-Dec24-Earthrise.jpg
  Earthrise, seen from lunar orbit by Apollo 8,
  1968 | NASA/Bill Anders | Public domain | https://commons.wikimedia.org/wiki/File:NASA-Apollo8-Dec24-Earthrise.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/97/The_Earth_seen_from_Apollo_17.jpg/1280px-The_Earth_seen_from_Apollo_17.jpg
  The Blue Marble, Earth seen from Apollo 17,
  1972 | NASA / Apollo 17 crew | Public domain | https://commons.wikimedia.org/wiki/File:The_Earth_seen_from_Apollo_17.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/29/Voyager_spacecraft.jpg/1280px-Voyager_spacecraft.jpg
  Voyager spacecraft, launched 1977 | NASA/JPL | Public domain | https://commons.wikimedia.org/wiki/File:Voyager_spacecraft.jpg
- https://upload.wikimedia.org/wikipedia/commons/7/73/Pale_Blue_Dot.png
  Pale Blue Dot, Earth from 6 billion km by Voyager 1,
  1990 | Voyager 1 | Public domain | https://commons.wikimedia.org/wiki/File:Pale_Blue_Dot.png
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/04/International_Space_Station_after_undocking_of_STS-132.jpg/1280px-International_Space_Station_after_undocking_of_STS-132.jpg
  International Space Station, 2010 | NASA/Crew of STS-132 | Public domain |
  https://commons.wikimedia.org/wiki/File:International_Space_Station_after_undocking_of_STS-132.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0d/Hubble_ultra_deep_field_high_rez_edit1.jpg/1280px-Hubble_ultra_deep_field_high_rez_edit1.jpg
  Hubble Ultra Deep Field, 2004 | NASA
  and ESA | Public domain | https://commons.wikimedia.org/wiki/File:Hubble_ultra_deep_field_high_rez_edit1.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c7/Saturn_during_Equinox.jpg/1280px-Saturn_during_Equinox.jpg
  Saturn at equinox, Cassini, 2009 | NASA / JPL / Space Science Institute | Public domain |
  https://commons.wikimedia.org/wiki/File:Saturn_during_Equinox.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f1/Pillars_of_Creation_%28NIRCam_Image%29.jpg/1280px-Pillars_of_Creation_%28NIRCam_Image%29.jpg
  Pillars of Creation, James Webb Space Telescope, 2022 | NASA, ESA, CSA,
  STScI | Public domain | https://commons.wikimedia.org/wiki/File:Pillars_of_Creation_(NIRCam_Image).jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/4/44/NASA%E2%80%99s_Webb_Reveals_Cosmic_Cliffs%2C_Glittering_Landscape_of_Star_Birth.jpg/1280px-NASA%E2%80%99s_Webb_Reveals_Cosmic_Cliffs%2C_Glittering_Landscape_of_Star_Birth.jpg
  Cosmic Cliffs in the Carina Nebula, James Webb Space Telescope, 2022 | NASA, ESA, CSA,
  STScI | Public domain |
  https://commons.wikimedia.org/wiki/File:NASA%E2%80%99s_Webb_Reveals_Cosmic_Cliffs,_Glittering_Landscape_of_Star_Birth.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.

Experience:
- Opening: a full-screen animated starfield on a canvas (stars move with the scroll and react
  subtly to the mouse), the title, and a scroll hint.
- Timeline: the story runs from 1957 to 2022 as at least twelve chapters, one per image. Each
  chapter is a pinned scene: the photo fills the screen or a large frame, the year counts up as it
  scrolls in, and the text (written by you, accurate) appears in steps. A progress rail on the side
  shows all years and jumps to a chapter on click.
- Scale of distance: a section where scrolling travels from Earth to the Moon, Saturn, Voyager 1
  and the Carina Nebula on a logarithmic scale, with live distance in kilometers and light travel
  time.
- Mission cards: a filterable grid (crewed, robotic, telescope) with key facts for each mission.
- Pale Blue Dot moment: a quiet section that slowly zooms into the dot with a short quotation
  attributed to Carl Sagan.
- Quiz: eight questions about what the page told, with score and explanations.
- Credits section with every image's author, license and source page.

Quality: smooth 60 fps scrolling (use IntersectionObserver and requestAnimationFrame, avoid heavy
work in scroll handlers), responsive layout, a reduced-motion mode that turns animations off,
keyboard navigation of the timeline, and lazy loading of images.

Use file name "space_odyssey_{{MODEL_ID}}_01.html".
