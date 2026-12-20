# JBOS redesign: implementation plan

The chosen design is the **Rail mix** in the Glass visual language: page 3 of the design canvas,
and `design/mix/rail-mix.html`. In short:

- **Look:** Glass (`design/directions/01-glass.html`, Spec page): Inter, neutral glass on blurred
  art, white focus surfaces, lift + scale + sheen on cards.
- **Navigation:** a collapsible left rail (Home, Live, Movies, Series, Search, Settings). It
  opens on ←, pushes the content right, and focus lands on the current section.
- **Home:** a films-first featured banner, then Continue watching (initial focus), then Live now
  (a small preview of the last channel plus favourite channels), then the apps row.
- **Live TV:** a guide with a picture-in-picture preview, category pills and a time grid.
- **Movie detail:** full-bleed artwork (layout A).
- **Player:** layout A's bottom glass bar for films, and the same bar for live TV
  (channel, now/next, Guide · Audio · Info).

Rules for every step: one step is one commit, `./gradlew assembleDebug` and the unit and UI tests
stay green, and D-pad behaviour (initial focus, Back, focus restore) is covered by the existing
Robolectric tests in `app/src/test` and extended as screens change.

## 1. Design tokens: one theme module

Replace `ui/theme/Theme.kt` with `ui/theme/`:

| File | Contents |
|---|---|
| `Color.kt` | `JbosPalette`: Base #0A0B0E, Panel #16181E, Glass fill 10%, Glass stroke 16%, Text #F5F5F7, Secondary #C4C7CE, Focus #FFFFFF, Live #E5443A |
| `Type.kt` | Inter (bundled variable font in `res/font`, SIL OFL). Display 56sp, Hero 48, Headline 20, Row header 16, Body 14, Meta 12 (minimum) |
| `Shape.kt` | Card 8dp, row 9dp, panel 14–16dp, pill = full |
| `Spacing.kt` | 4dp grid, safe margins 48dp × 27dp, row gap 20dp, card gap 20dp |
| `Motion.kt` | Focus in 220 ms `CubicBezier(0.2, 0.8, 0.2, 1)`, out 160 ms, backdrop cross-fade 400 ms, row scroll 300 ms; respects the system animation scale |
| `Focus.kt` | Focus specs per component: card (scale 1.10, lift 6dp, shadow, sheen), surface (white fill, 1.08), row (1.035) |
| `JbosTheme.kt` | `CompositionLocal`s for the tokens, mapped onto tv-material's `ColorScheme`/`Typography` |

`JbosColors` stays as a deprecated alias until the last screen is migrated, then it is deleted.

## 2. Glass backdrop (performance-critical)

- `BlurredBackdrop(url)`: a Coil `Transformation` downscales to 1/8 (240×135), runs StackBlur
  r=12 on `Dispatchers.Default`, and caches in memory and on disk by URL. The result is drawn
  scaled up, full-screen, with a 400 ms cross-fade. Focus changes are debounced by 250 ms.
- Glass panels are a tint plus a 1px highlight stroke drawn over that bitmap. No `RenderEffect`
  (API 31+; Fire OS 7/8 is API 28/30).
- Shadows and the glow are drawn only on the focused item (a pre-rendered bitmap), never on
  every card.
- Big art is decoded at 1280×720 with `RGB_565`.

## 3. Reusable focusable components (`ui/components/`)

Each component has a `@Preview` and a Robolectric screenshot test.

- `Modifier.jbosFocus(spec)`: scale, lift, shadow and sheen driven by the motion tokens.
- `GlassPanel`, `LiveBadge`, `ProgressLine`, `Pill` / `PillRow`.
- `JbosButton` (glass at rest, white when focused) and `JbosIconButton`.
- `PosterCard` (2:3), `LandscapeCard` (16:9 with progress), `ChannelTile`, `LivePreviewTile`,
  `AppTile`.
- `JbosRow`: a header and a `LazyRow` with `focusRestorer` and pivot scrolling.
- `ListItem`.
- `SideRail`: collapsed and expanded states, focus-driven, pushing the content.
- `FeatureBanner`.
- `GuideGrid`: a lazy two-dimensional grid with a now-line.

## 4. Shell: the rail replaces the tab bar

Rewrite `HomeScreen` as `AppShell`: the rail on the left and the selected section on the right.
Keep the existing `EntryFocus` and focus-restore model:

- Back inside content goes to the rail.
- Back on the rail exits.
- Returning from the player restores focus to the item you left from.

Search is a placeholder section until it exists.

## 5. Migrate screens one at a time

1. Settings (simplest; proves the tokens and components)
2. Movies: category pills plus a poster grid
3. Movie detail (full artwork; Resume appears once step 6a lands)
4. Film player overlay (bottom glass bar, scrubber, audio)
5. Live player bar (replaces `ChannelBanner`; Guide · Audio · Info)
6. Live TV guide (needs step 6b)
7. Home
8. Onboarding and Sync, restyled with the same components

## 6. Data the design needs (separate commits, each behind its own UI)

These are new features, not restyling. Each one can ship on its own.

- **a. Playback positions:** a Room table, written every 10 s and on exit. This enables
  Continue watching and Resume.
- **b. EPG:** use the existing `XmltvParser` (or `get_short_epg` for the visible channels).
  Cache a window of about 6 hours for the visible rows. This enables the guide grid, now/next
  and the live bar.
- **c. Favourites:** a Room table; toggle it from the live bar and the guide. This enables the
  Live now row. Until it exists, the row shows the last-watched channels.
- **d. Apps row:** `PackageManager` query for `LEANBACK_LAUNCHER` activities (needs a
  `<queries>` entry in the manifest).
- **e. Featured banner:** recently added movies from the catalog.

Home ships after step 5.6 and shows only the rows that have data. The others appear as 6a–6e
land.

## 7. Verify on a real Fire TV Stick

Check frame timing while scrolling rows and the guide, memory with the backdrops cached, live
preview start time, and that every screen has an initial focus and a working Back.

## Status

Sections 1–6 are implemented on `claude/adoring-shannon-xzjv5w`, one commit per step, with the
build and all unit and Robolectric UI tests green. Notes:

- The film and live player bars landed in one commit, as did resume points and favourites.
- Live previews hold a provider connection while they play. They start only after focus rests
  for 0.8 s, stop before the full-screen player opens, and can be turned off in Settings for
  one-connection accounts.
- Favourites and resume points live in Room. The database still uses destructive migration, so
  the next schema change needs a real `Migration` or they are lost.
- Search and Series are still placeholders, as before the redesign.
- Section 7 (a real Fire TV Stick) has not been done yet.
