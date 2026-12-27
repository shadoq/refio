Build a jigsaw puzzle game in a single self-contained file (Canvas, no external libraries).

Use these paintings:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/d/d8/Pieter_Bruegel_the_Elder_-_Hunters_in_the_Snow_%28Winter%29_-_Google_Art_Project.jpg/1280px-Pieter_Bruegel_the_Elder_-_Hunters_in_the_Snow_%28Winter%29_-_Google_Art_Project.jpg
  Pieter Bruegel the Elder, Hunters in the Snow,
  1565 | Pieter Bruegel the Elder | Public domain |
  https://commons.wikimedia.org/wiki/File:Pieter_Bruegel_the_Elder_-_Hunters_in_the_Snow_(Winter)_-_Google_Art_Project.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/b/b7/Georges_Seurat_-_A_Sunday_on_La_Grande_Jatte_--_1884_-_Google_Art_Project.jpg/1280px-Georges_Seurat_-_A_Sunday_on_La_Grande_Jatte_--_1884_-_Google_Art_Project.jpg
  Georges Seurat, A Sunday on La Grande Jatte,
  1884 | Georges Seurat | Public domain |
  https://commons.wikimedia.org/wiki/File:Georges_Seurat_-_A_Sunday_on_La_Grande_Jatte_--_1884_-_Google_Art_Project.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/fc/Pieter_Bruegel_the_Elder_-_The_Tower_of_Babel_%28Vienna%29_-_Google_Art_Project_-_edited.jpg/1280px-Pieter_Bruegel_the_Elder_-_The_Tower_of_Babel_%28Vienna%29_-_Google_Art_Project_-_edited.jpg
  Pieter Bruegel the Elder, The Tower of Babel,
  1563 | Pieter Bruegel the Elder | Public domain |
  https://commons.wikimedia.org/wiki/File:Pieter_Bruegel_the_Elder_-_The_Tower_of_Babel_(Vienna)_-_Google_Art_Project_-_edited.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a5/Tsunami_by_hokusai_19th_century.jpg/1280px-Tsunami_by_hokusai_19th_century.jpg
  Katsushika Hokusai, The Great Wave off Kanagawa, c.
  1831 | Katsushika Hokusai | Public domain | https://commons.wikimedia.org/wiki/File:Tsunami_by_hokusai_19th_century.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/54/Claude_Monet%2C_Impression%2C_soleil_levant.jpg/1280px-Claude_Monet%2C_Impression%2C_soleil_levant.jpg
  Claude Monet, Impression, Sunrise,
  1872 | Claude Monet | Public domain | https://commons.wikimedia.org/wiki/File:Claude_Monet,_Impression,_soleil_levant.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/6/66/VanGogh-starry_night_ballance1.jpg/1280px-VanGogh-starry_night_ballance1.jpg
  Vincent van Gogh, The Starry Night,
  1889 | Vincent van Gogh | Public domain | https://commons.wikimedia.org/wiki/File:VanGogh-starry_night_ballance1.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.
Load the images with crossOrigin = "anonymous" (the server allows it) so the canvas is
not tainted.

Pieces: cut the chosen painting into a grid of classic jigsaw pieces with tabs and blanks drawn as
smooth curves (Bezier paths), random per edge but matching between neighbors, with straight outer
edges. Render each piece with a subtle bevel or shadow so it reads as cardboard.

Play:
- Choose a painting from thumbnails and a size: 24, 48, 96, 150 or 300 pieces (keep the aspect
  ratio of the painting).
- Pieces start scattered around a board. Drag with the mouse or touch; a piece snaps when dropped
  near its correct neighbor, and connected pieces merge into a group that moves together.
  Snapping to the board in the right place locks the group.
- Options: rotation (pieces start rotated by 90-degree steps and rotate by click or the R key),
  a faint ghost image on the board, a "show edges only" filter, a "gather" button that sorts
  pieces into edge and inner piles, and zoom and pan of the table for large puzzles.
- HUD: timer, pieces placed of total, a preview thumbnail that can be enlarged.
- Satisfying feedback: a soft snap sound with the Web Audio API, a short highlight on merge, and a
  completion animation followed by a card about the painting (artist, year, a few sentences you
  write) and the credit line.
- Progress of an unfinished puzzle (piece positions and groups) is saved to localStorage and
  restored; best times per painting and size are kept.

Performance: dragging must stay smooth with 300 pieces (cache each piece on an offscreen canvas).
A credits panel lists every image's author, license and source page.

Use file name "masterpiece_jigsaw_{{MODEL_ID}}_01.html".
