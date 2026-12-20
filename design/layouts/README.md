# JBOS: four Glass layouts

The Glass visual language (palette, type, frosted panels, focus, motion) is fixed. Only the
structure changes. Each file has Home, Home D-pad path (numbered presses), Live TV, Movie
detail and Player overlay, at 1920×1080. Build with `python3 design/layouts/_generate.py`.

| File | Layout |
|---|---|
| `01-tabs-rows.html` | A · Top tab bar, hero, horizontal rows (closest to tvOS) |
| `02-side-rail.html` | B · Collapsible left rail that opens on ←; content pushes right |
| `03-top-shelf.html` | C · Big featured area that follows focus, one shelf visible at a time, tab bar hidden until ↑ |
| `04-live-first.html` | D · Home is a live preview + favourites mini guide; films and apps underneath |

Presses from Home (including OK):

| Action | A | B | C | D |
|---|---|---|---|---|
| Continue a film | 3 | 1 | 1 | 2 |
| Favourite channel (first) | 4 | 2 | 2 | 1 (if last watched) · 3 otherwise |
| Launch an app (first) | 5 | 3 | 3 | 5 |
| Settings | 5 | 6 | 6 | 5 |

Favourites, Continue watching and the apps row are new features (see ../directions/README.md).
