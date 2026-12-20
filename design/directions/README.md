# JBOS redesign: three directions

Mockups only. No app code has changed. Open each HTML file in a desktop browser. Every
screen is a 1920×1080 TV frame. The yellow notes (initial focus, D-pad moves, title-safe area)
can be hidden with the "Toggle annotations" button.

| File | Direction |
|---|---|
| `01-glass.html` | **Glass**: closest to tvOS. Frosted panels over blurred art, white focus, lift + sheen. |
| `02-cinematic.html` | **Cinematic**: full-bleed art, serif headlines, deep black, gold ring + glow focus, a real programme guide. |
| `03-jbos-ember.html` | **JBOS Ember**: its own identity. Ember accent, "jb" mark, rounded surfaces, springy focus, an "On now" stack on Home. |

Each file has: Home, Live TV, Movie detail, Player overlay, Focus states (with the live
channel banner and the Home D-pad map) and a Spec page (palette, type scale, radii, spacing,
focus, motion, fonts, performance notes, rationale).

`_generate.py` builds all three from shared placeholder content:
`python3 design/directions/_generate.py`.

## What exists today (inventory)

Screens: Onboarding, Sync, Home shell (top tab bar: Live · Movies · Series · Settings, plus a
clock), Live (categories + channel list), Movies (categories + poster grid), Movie detail, Player
(live channel banner, movie controls with progress, audio-track dialog, buffering spinner, error
panel with Retry), Settings (account status, sync, live stream format, about). Series is a
"coming soon" message.

Shared components: `JbosButton`, `JbosListRow`, `LoadingState`, `MessageState`, `PosterCard`,
`ChannelRow`, `AccountStatusPanel`, entry-focus and focus-restore helpers.

## Shown in the mockups but not in the app yet

These were in the brief. Each needs new data or logic, not just a new look:

- Home tab with hero / Spotlight (needs a choice of featured item).
- Continue watching and Resume (needs saved playback positions).
- Apps row (needs the list of installed apps and permission to launch them).
- Now / next and the programme guide (the XMLTV parser exists in `core:xtream` but the UI does
  not use EPG yet).
- Search tab.
