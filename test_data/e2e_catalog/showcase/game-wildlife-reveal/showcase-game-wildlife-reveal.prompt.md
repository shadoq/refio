Build a wildlife photo quiz game in a single self-contained file (HTML, CSS, JavaScript and
Canvas, no external libraries).

Use these photos; the text after the URL is the correct answer:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/8/8e/Alaska_Red_Fox_%28Vulpes_vulpes%29.jpg/1280px-Alaska_Red_Fox_%28Vulpes_vulpes%29.jpg
  red fox | Gregory "Slobirdr" Smith | CC BY-SA 2.0 |
  https://commons.wikimedia.org/wiki/File:Alaska_Red_Fox_(Vulpes_vulpes).jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/d/d0/Panthera_uncia_-_Zoo_Karlsruhe.jpg/1280px-Panthera_uncia_-_Zoo_Karlsruhe.jpg
  snow leopard | H.
  Zell | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:Panthera_uncia_-_Zoo_Karlsruhe.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/ff/Bison_bonasus_bonasus.jpg/1280px-Bison_bonasus_bonasus.jpg
  European bison | Michael Gäbler | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:Bison_bonasus_bonasus.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/26/02_Atlantic_puffin_on_Treshnish_Isles_by_Romaniviatores.jpg/1280px-02_Atlantic_puffin_on_Treshnish_Isles_by_Romaniviatores.jpg
  Atlantic puffin | Romaniviatores | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:02_Atlantic_puffin_on_Treshnish_Isles_by_Romaniviatores.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/5d/Giraffa_camelopardalis_%28Girafe%29_-_382.jpg/1280px-Giraffa_camelopardalis_%28Girafe%29_-_382.jpg
  giraffe | William Crochot (Medium69) | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Giraffa_camelopardalis_(Girafe)_-_382.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/7/77/6_maja_06_r._ZOO_204.jpg/1280px-6_maja_06_r._ZOO_204.jpg
  axolotl | Monika Korzeniec | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:6_maja_06_r._ZOO_204.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c0/Aix_galericulata_%28Male%29%2C_Richmond_Park%2C_UK_-_May_2013.jpg/1280px-Aix_galericulata_%28Male%29%2C_Richmond_Park%2C_UK_-_May_2013.jpg
  mandarin duck | Diliff | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Aix_galericulata_(Male),_Richmond_Park,_UK_-_May_2013.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/7/7c/Portrait_of_a_Carpathian_Lynx.jpg/1280px-Portrait_of_a_Carpathian_Lynx.jpg
  Eurasian lynx | Wilfredo Rodríguez
  (Wilfredor) | CC0 | https://commons.wikimedia.org/wiki/File:Portrait_of_a_Carpathian_Lynx.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a7/Ailurus_fulgens_%28Panda_roux%29_-_128.jpg/1280px-Ailurus_fulgens_%28Panda_roux%29_-_128.jpg
  red panda | William Crochot (Medium69) | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Ailurus_fulgens_(Panda_roux)_-_128.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/05/Koala_%28Phascolarctos_cinereus%29%2C_S%C3%ADdney%2C_Australia18.JPG/1280px-Koala_%28Phascolarctos_cinereus%29%2C_S%C3%ADdney%2C_Australia18.JPG
  koala | Diego Delso | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Koala_(Phascolarctos_cinereus),_S%C3%ADdney,_Australia18.JPG
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/97/Bengal_tiger_%28Panthera_tigris_tigris%29_female_3.jpg/1280px-Bengal_tiger_%28Panthera_tigris_tigris%29_female_3.jpg
  Bengal tiger | Charles J.
  Sharp | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Bengal_tiger_(Panthera_tigris_tigris)_female_3.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/8/8c/Oophaga_pumilio_33426838.jpg/1280px-Oophaga_pumilio_33426838.jpg
  strawberry poison dart frog | Lara Maleen Beckmann | CC BY 4.0 |
  https://commons.wikimedia.org/wiki/File:Oophaga_pumilio_33426838.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/5f/Kerkuil_Andr%C3%A9.JPG/1280px-Kerkuil_Andr%C3%A9.JPG
  barn owl | André Eijkenaar | CC BY 3.0 nl | https://commons.wikimedia.org/wiki/File:Kerkuil_Andr%C3%A9.JPG
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/5c/Octopus_vulgaris_03.jpg/1280px-Octopus_vulgaris_03.jpg
  common octopus | H.
  Zell | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:Octopus_vulgaris_03.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/3/36/Oustalet%27s_chameleon_%28Furcifer_oustaleti%29_juvenile_Montagne_d%E2%80%99Ambre.jpg/1280px-Oustalet%27s_chameleon_%28Furcifer_oustaleti%29_juvenile_Montagne_d%E2%80%99Ambre.jpg
  chameleon | Charles J.
  Sharp | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Oustalet%27s_chameleon_(Furcifer_oustaleti)_juvenile_Montagne_d%E2%80%99Ambre.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f3/Polar_bear_%28Ursus_maritimus%29_in_Krossfjord%2C_Svalbard.jpg/1280px-Polar_bear_%28Ursus_maritimus%29_in_Krossfjord%2C_Svalbard.jpg
  polar bear | AWeith | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Polar_bear_(Ursus_maritimus)_in_Krossfjord,_Svalbard.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.
Load the images with crossOrigin = "anonymous" (the server allows it) so they can be
drawn and processed on a canvas.

Game:
- A round shows one photo hidden by a reveal effect that slowly uncovers it over 15 seconds. Three
  effects, chosen at random or in the settings: extreme zoom on a random detail that zooms out,
  pixelation that gets finer, and tiles that flip open one by one.
- Classic mode: four answer buttons (the right one and three plausible others from the list); keys
  1-4 answer. Expert mode: type the name; accept small typos and common alternative names (for
  example "lynx", "polar bear", "ice bear").
- Score: faster correct answers give more points, a streak multiplier, three lives; a wrong answer
  costs a life and shows the full photo. A game is ten rounds without repeating an animal.
- After each round: the full photo with the animal's name, scientific name, habitat, diet and one
  surprising fact (write accurate ones), plus the photo credit.
- End screen: score, accuracy, best streak, a grid of the photos with right and wrong marks, and a
  top-10 leaderboard with names saved in localStorage.
- Feedback: sound effects with the Web Audio API (correct, wrong, tick in the last seconds), a
  confetti burst on a perfect game, and smooth transitions.
- A "Field guide" screen lists all sixteen animals with their photos and facts, and the credits of
  every image.

Quality: responsive and touch friendly, works with keyboard only, colorblind-safe right and wrong
colors (use icons as well as color).

Use file name "wildlife_reveal_{{MODEL_ID}}_01.html".
