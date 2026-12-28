Build a hiking guide website for the Polish Tatra mountains in a single self-contained file
(HTML, CSS and JavaScript, no frameworks or libraries). All visible text is in Polish.

Use these real photos:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e9/Tatry_-_panorama_z_Polskiego_Spiszu.jpg/1280px-Tatry_-_panorama_z_Polskiego_Spiszu.jpg
  Panorama Tatr z Polskiego Spiszu (hero,
  very wide) | Qvidemus | CC BY 3.0 | https://commons.wikimedia.org/wiki/File:Tatry_-_panorama_z_Polskiego_Spiszu.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/7/71/Morskie_Oko_o_poranku.jpg/1280px-Morskie_Oko_o_poranku.jpg
  Morskie Oko o poranku, odbicie szczytów w wodzie | Aneta Pawska | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Morskie_Oko_o_poranku.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/6/60/Frozen_Morskie_Oko_2019.jpg/1280px-Frozen_Morskie_Oko_2019.jpg
  Zamarznięte Morskie Oko zimą | kallerna | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Frozen_Morskie_Oko_2019.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/28/Ko%C5%9Bcielec_view_2.jpg/1280px-Ko%C5%9Bcielec_view_2.jpg
  Kościelec zimą | kallerna | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Ko%C5%9Bcielec_view_2.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/3/37/Giewont%2C_Tatry%2C_20210906_1101_2347.jpg/1280px-Giewont%2C_Tatry%2C_20210906_1101_2347.jpg
  Giewont latem, szlak w kosodrzewinie | Jakub Hałun | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Giewont,_Tatry,_20210906_1101_2347.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/9d/20161230_Kasprowy_Wierch_2443.jpg/1280px-20161230_Kasprowy_Wierch_2443.jpg
  Kasprowy Wierch zimą, stacja kolejki | Jakub Hałun | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:20161230_Kasprowy_Wierch_2443.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0c/Dolina_Pi%C4%99ciu_Staw%C3%B3w_Polskich%2C_Tatry%2C_20201010_0940_1787.jpg/1280px-Dolina_Pi%C4%99ciu_Staw%C3%B3w_Polskich%2C_Tatry%2C_20201010_0940_1787.jpg
  Dolina Pięciu Stawów Polskich | Jakub Hałun | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Dolina_Pi%C4%99ciu_Staw%C3%B3w_Polskich,_Tatry,_20201010_0940_1787.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c8/Hala_G%C4%85sienicowa_-_sierpie%C5%84.jpg/1280px-Hala_G%C4%85sienicowa_-_sierpie%C5%84.jpg
  Hala Gąsienicowa w sierpniu, szałasy i wierzbówka | Aneta Pawska | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Hala_G%C4%85sienicowa_-_sierpie%C5%84.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/4/4e/Winter_in_Tatry_Mountains_-_Poland.jpg/1280px-Winter_in_Tatry_Mountains_-_Poland.jpg
  Zimowe granie Tatr Zachodnich | Radek Kucharski | CC BY 4.0 |
  https://commons.wikimedia.org/wiki/File:Winter_in_Tatry_Mountains_-_Poland.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/8/89/Tatra_Chamois.jpg/1280px-Tatra_Chamois.jpg
  Kozica tatrzańska | Jakub Fryš | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Tatra_Chamois.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a5/Nosal_i_widok_na_Tatry.jpg/1280px-Nosal_i_widok_na_Tatry.jpg
  Nosal i Zakopane o zmierzchu | Qvidemus | CC BY 3.0 | https://commons.wikimedia.org/wiki/File:Nosal_i_widok_na_Tatry.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.

Sections:
- Hero: the panorama as a full-bleed background with a slow parallax or Ken Burns effect, a
  headline, a short intro and a call to action that scrolls to the trail finder.
- Trail finder: at least eight real Tatra trails (for example Morskie Oko from Palenica
  Białczańska, Giewont from Kuźnice, Kasprowy Wierch, Dolina Pięciu Stawów, Kościelec, Rysy) as
  cards with a photo from the list, difficulty, distance, ascent, time and season. Filters for
  difficulty, duration and season, sorting, and a search field; the count of results updates live.
- Trail detail: clicking a card opens a panel with a description, an elevation profile drawn as
  inline SVG from a list of points (hovering shows height and distance), a list of waypoints and
  the photo.
- Summer and winter switch: a toggle that swaps the hero and the card photos to the winter ones
  where they exist, changes the color theme, and shows winter warnings (avalanche risk).
- Gallery: a responsive masonry grid of all photos with a lightbox (next, previous, Esc, arrow keys,
  swipe on touch, caption and credit under the photo).
- Wildlife and rules of the national park (with the chamois photo), and a safety section with the
  mountain rescue number 985 and 601 100 300.
- Credits section and footer.

Quality: responsive from 360 px phones to wide screens, sticky navigation that highlights the current
section, smooth scrolling, keyboard accessible, lazy loading of images below the fold, good contrast.

Use file name "tatra_trails_{{MODEL_ID}}_01.html".
