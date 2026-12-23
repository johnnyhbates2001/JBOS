# JBOS auto-improve log

Branch `auto-improve` (from main 15798b9). Rules are in `CLAUDE.md`.

## How each cycle is measured

- **Build:** `./gradlew :app:assembleDebug`, the full unit test suite (Robolectric in `app`, JUnit5 in the core
  modules) and `./gradlew :app:lintDebug` (0 errors).
- **TV:** JBOS Test (`dev.jbos.tv.debug`, the release-speed "bench" build from `deployBench`) on the Fire TV
  Stick. The script `perf.sh` cold-starts the app, waits 7 s, resets `gfxinfo`, and drives a fixed D-pad
  journey through the remote's input device (it never presses OK):
  - Home: 4 rows down and back up;
  - Live: guide categories and 6 channels;
  - Movies: a category, then the poster grid;
  - Series: a category, then the poster grid;
  - back to Home.
  
  It then records `am start -W` TotalTime, `gfxinfo` frames, janky % and percentiles, the PSS total from
  `meminfo`, and crashes in the crash log.
- **Noise:** frame times vary by a few points between runs. A change counts as worse only if it is clearly
  outside the baseline range.

## Baseline (2026-12-23, commit 15798b9, 3 runs)

| Run | Start (ms) | Frames | Janky | p50 | p90 | p99 | PSS |
|---|---|---|---|---|---|---|---|
| 1 | 559 | 1232 | 24.7% | 11 ms | 32 ms | 150 ms | 253 MB |
| 2 | 460 | 1237 | 24.9% | 11 ms | 36 ms | 150 ms | 246 MB |
| 3 | 441 | 1231 | 22.1% | 11 ms | 29 ms | 150 ms | 250 MB |

The first run straight after an install was slower (693 ms start, 37% janky, p99 200 ms) and is not part of
the baseline. Each cycle's first run after an install is a warm-up and isn't compared.

Lint on 15798b9: 1 error, 72 warnings. The error was `ProduceStateDoesNotAssignValue` in Home's channel
card, which ran its own minute timer. The setup commit fixed it by using the shared `rememberMinuteClock()`.
This setup fix is not counted as a cycle.

## Cycles

| # | Kind | Area | Change | Commit | Tests | Lint | TV |
|---|---|---|---|---|---|---|---|
| 1 | UI polish | Search | Film and show results show Watchlist and watched badges; hold OK opens Watchlist / Mark as watched | 178c81a | 445/0 | 0 errors | Skipped: owner watching on real JBOS |
| 2 | Bug | Series / Trakt | Bulk "mark watched" sends one Trakt request instead of one per episode | 1dc34b8 | 446/0 | 0 errors | Skipped: owner watching |
| 3 | Small feature | Home | See all at the end of Recently added movies / TV shows, opening that category | 441f4dd | 448/0 | 0 errors | Skipped: owner watching |
| 4 | Performance | Live guide | Guide rows place programmes with a small Layout instead of a BoxWithConstraints (subcomposition) per row | 577d6e4 | 449/0 | 0 errors | Pending: owner watching; to measure when free |
| 5 | UI polish | Film page | Action row centred; the round watched button says what it does when focused | 1277bc9 | 450/0 | 0 errors | Skipped: TV offline (asleep) |
| 6 | Bug | Films / Trakt | Films marked watched or not by hand are sent to Trakt, as episodes are | 4ecc464 | 451/0 | 0 errors | Skipped: TV offline |
| 7 | UI polish + performance (owner's request) | Movies / Series grid | Categories beside 5 columns, 7 in the posters (the old design), switched in one layout pass and slid by drawing only; same poster size both ways | 23cdc01 | 452/0 | 0 errors | Pending: owner watching |
| 8 | Small feature | Movies / Series grid | The header names the category and the poster's place in it ("Action · 5 of 340") | d37d029 | 455/0 | 0 errors | Pending: owner watching |
| 9 | Bug (regression from 7) | For you Watchlist row | Row posters were ~61 dp (width and column count from different passes); now the grid's width, passed in | ed6fb21 | 455/0 | 0 errors | Pending: owner watching |
| 10 | Performance | Player | Time bar and skip bar drawn with drawBehind instead of a BoxWithConstraints of boxes (no subcomposition or relayout per tick) | 92d349d | 456/0 | 0 errors | Pending: owner watching |
| 11 | UI polish | Settings (all choice pills) | The chosen option of a choice shows a tick, so On and Off no longer look alike unless focused | 25e8c6d | 456/0 | 0 errors | Pending: owner watching |
| 12 | Bug | Reminders over live TV | The pop-up skips the channel on screen after zapping, not the one the player opened on | 8ac2818 | 460/0 | 0 errors | Pending: Stick asleep |
| 13 | Performance | Reminder banner over video | Countdown bar drawn in the draw phase instead of resized by recomposition every frame | 518da70 | 461/0 | 0 errors | Pending: Stick asleep |
| 14 | Feature | Channel list over live TV | A fixed "NEXT · 20:30 Weather Watch" line for the focused channel, under the list | 2e66548 | 461/0 | 0 errors | Pending: owner watching |
| 15 | UI polish | List rows (Settings pages, channel list, channel menus, grid header) | Second lines readable on the white focused row: no more light grey on white | f5f8885 | 461/0 | 0 errors | Pending: owner watching |
| 16 | Bug | Watched episodes / Continue watching | Ticking the episode Continue is part-way into makes Continue offer the next one, not resume it | ed74bfe | 462/0 | 0 errors | Pending: owner watching |
| 17 | Performance | Loading skeletons; Next episode card | Skeleton sweep and countdown bar read their animations while drawing, not composing | ae1aaf3 | 462/0 | 0 errors | Pending: owner watching |
| 18 | Feature | Movies grid | Hide / Show watched films from the Sort menu, remembered per account; the Sort button says when it's on | e47e530 | 463/0 | 0 errors | Pending: owner watching |
| 19 | UI polish | Next episode card | Both key hints fit: "Keep watching  Back" was cut to "Bac" | e27f83b | 463/0 | 0 errors | Skipped: owner using the real JBOS |
| 20 | Bug | Trakt import (films) | A film finished in another app gets its watched tick, as episodes already did | ffb8dab | 463/0 | 0 errors | Pending: owner watching |

**Run stopped by the owner on 2026-12-23 after cycle 20**, before cycle 21 changed anything (its performance review of Search debounce, Coil, the backdrop, card PhotoOver, Home and start-up found nothing to act on without TV measurements). Merged to main and installed on the real JBOS at the owner's request.

## Cycle details

### 1. Search posters: badges and a hold-OK menu (178c81a)

- **Review:** Search screen. Film and show results were drawn with `isFavorite = false` and an empty
  `onLongClick`. So a film already on the Watchlist looked like it wasn't, watched films had no tick, and
  hold OK did nothing. The Movies and Series grids and Home all have these.
- **Change:** `SearchViewModel` takes the library repository and exposes the Watchlist IDs for films and
  shows and the watched film IDs, with toggles via `FavouriteToggles` (the grid's). Results, trending and
  new posters draw both badges. Hold OK or the menu key opens Add/Remove from Watchlist, plus Mark as
  (not) watched for films, with an undo toast on removal. Sport results are unchanged: replays have no
  Watchlist.
- **Test:** new `BrowseFeaturesTest.search_holdOkOnAPoster_addsItToTheWatchlist` (D-pad to a show, menu key,
  check there is no watched entry for a show, add, then check the database).
- **Build:** `assembleDebug` OK; suite 445/0 (444 + 1 new); lint 0 errors, 72 warnings (unchanged).
- **TV:** skipped. An `ExoPlayer:WakeLockManager` wake lock was held by the real JBOS (pid 15547), so the owner was
  watching. Nothing was installed. The change adds three Room observers while Search is open; there is no
  per-frame work.
- **Rejected:** a "Hold OK for options" hint on each search row header. The row headers already carry
  counts, and the grid shows the hint, so this is clutter for a small gain.

### 2. Bulk episode ticks: one Trakt request (1dc34b8)

- **Review:** the series page and its view model (bugs). `setWatched` covers "mark season" and "everything up to
  here". It called `TraktRepository.setEpisodeWatched` once per episode. Each call queues an event on the
  single serial Trakt queue that does a show lookup and a POST, at least 1.1 s apart (`POST_GAP_MS`). Marking
  up to S10 of a long show queued hundreds of posts over several minutes. Scrobbles queued behind them were
  delayed just as long, and the pace risked Trakt's rate limit.
- **Change:** new `TraktRepository.setEpisodesWatched(items, watched)` groups the episodes by show and finds each
  show once. It sends one `/sync/history` POST per profile, and Trakt's endpoint accepts lists. The
  single-episode call now goes through the list version. The series page uses the list version.
- **Test:** new `TraktTest.tickingASeason_isOneRequest`. Nine episodes over two seasons give exactly one post
  with both seasons and nine `watched_at` entries. On the old code the first post holds one.
- **Build:** `assembleDebug` OK; suite 446/0; lint 0 errors.
- **TV:** skipped (owner still watching). The change isn't visible on screen. It would only show on Trakt, and
  JBOS Test mustn't write to the owner's Trakt history.
- **Rejected:** wrapping `toggleWatched` in try/catch as well. The Trakt call never throws, and the Room
  write is the same one used everywhere else. It isn't worth a cycle.

### 3. See all on Home's Recently added rows (441f4dd)

- **Order:** this cycle was due to be performance. Perf changes need the TV to measure, and the owner was
  watching, so a small feature came first.
- **Review:** Home rows. Pinned and For you rows end in See all (added in the UX review). The Recently added
  rows show 20 titles and stopped there, though Movies and TV Shows have a full "Recently added"
  category.
- **Change:** both rows end in a See all card that opens Movies or TV Shows on Recently added, focusing its
  newest title (the shell's `openCategory` path). That category exists only in the genre layout, so
  new `CatalogRepository.hasRecentlyAdded()` hides the card when the user picked the provider's own
  categories. Without that, See all would wait 5 s and land on For you.
- **Tests:** new `HomeFocusTest.home_recentlyAddedSeeAll_opensTheCategory` (genres: D-pad to See all, OK, focus on
  the newest film in Recently added) and `home_recentlyAdded_hasNoSeeAll_withTheProvidersCategories`.
- **Build:** `assembleDebug` OK; suite 448/0; lint 0 errors.
- **TV:** skipped (owner watching, about 55 min).
- **Rejected:** a new "New" virtual category usable with the provider's categories too. It duplicates the
  genre layout's Recently added, and it overfetches heavily (10 rows for each title shown).

### 4. Guide rows without a subcomposition (577d6e4)

- **Review:** the Live guide (performance). Each `GuideRow` placed its programmes and now line inside
  `BoxWithConstraints`, a SubcomposeLayout, to read `maxWidth`. Every row scrolled into view (and the guide is
  scrolled one row per key press) composed a nested subcomposition, then measured in two passes. The 220 dp
  name column, the striped "no data" panel and the cells are unchanged.
- **Change:** new `TimelineBox` (`ui/guide/Timeline.kt`), a plain `Layout`. A child with `Modifier.timeSpan(start,
  stop)` is placed and sized by its times, clipped to the window; an empty span is a point (the now line, sized
  by itself); any other child fills the box. Cell edges are rounded from times, so neighbours meet without gaps
  or overlaps. The time ruler keeps its single BoxWithConstraints (one per screen, not per row).
- **Test:** new `TimelineLayoutTest` (positions and widths of spans, a clipped long span, the now point and a
  fill child). Guide tests pass unchanged. The Robolectric guide screenshot (`11_guide`) shows programmes at
  their times, with the row now lines in line with the ruler's.
- **Build:** `assembleDebug` OK; suite 449/0; lint 0 errors.
- **TV:** not measured yet: the owner was watching (a new stream had just started). To be measured with
  `perf.sh` at the first chance (the journey scrolls six guide rows); see "Pending measurements".
- **Rejected:** a timeline drawn entirely in a `drawBehind` with `TextMeasurer` (no child per programme). It's
  faster still, but loses Text's ellipsis and the reminder bell layout for a gain the TV hasn't shown is
  needed.

### 5. Film page: the watched button lines up and is labelled on focus (1277bc9)

- **Review:** Robolectric screenshots of the screens (film page, Settings, Search, pause screen, playback error). On the
  film page the round watched button (44 dp) sat top-aligned beside 37 dp pills, so it hung lower than its
  row. It also showed only a tick: its label was for TalkBack, so a remote user had to guess what it does.
- **Change:** the action row centres its buttons vertically. `JbosIconButton` gains `labelOnFocus`: focused, it
  widens into a pill with the icon and its label ("Mark as watched" or "Watched: OK to unmark"); unfocused it
  stays round, so the row still fits with Resume, Play from start, 👍 👎 and Retry. The switch is instant (no
  animation).
- **Test:** new `HomeFocusTest.movieDetail_watchedButton_saysWhatItDoes_whenFocused` (no label until focused; D-pad
  to it; OK marks the film and the label changes). Screenshot `06b_movie_detail_watched_focused` checked: the
  focused pill is the row's height and in line with its neighbours.
- **Build:** `assembleDebug` OK; suite 450/0; lint 0 errors.
- **TV:** skipped. adb reports the Stick offline (asleep), and the rules say not to wake it.
- **Rejected:** (a) a permanently labelled "Mark as watched" pill: with Resume, Trakt thumbs and an error, the
  unbounded row runs off screen (about 1030 dp of 960). (b) Search channel cards showing the same initials
  ("N1") for News 1, 10 and 11: real channels have logos, so this only shows in test data.

### 6. Films marked watched reach Trakt (4ecc464)

- **Review:** the film page and its view model (bugs). The new "Mark as watched" for films (film page, grid and
  Search menus, Continue watching) only wrote the local tick. Episodes marked by hand go to Trakt, so a film
  marked in JBOS stayed unwatched on Trakt. That skews For you (Trakt leaves out what you've watched) and every
  other app.
- **Change:** `TraktClient.setMoviesWatched` (`/sync/history` or `/history/remove` with a `movies` list) and
  `TraktRepository.setMovieWatched` (queued after earlier events, every watcher on Household, never throws). A
  shared app helper `FilmWatched(catalog, library, trakt)` writes the local tick, then Trakt. It is used by the
  film page, the Movies grid menu, the Search menu and Continue watching's "Mark as watched". A film the player
  sees to the end is left alone: the scrobble already records it.
- **Test:** new `TraktTest.tickingAFilmByHand_isSentToTrakt` (one add with `watched_at`, then one remove without).
- **Build:** `assembleDebug` OK; suite 451/0; lint 0 errors.
- **TV:** skipped (Stick offline). JBOS Test mustn't write to the owner's Trakt history anyway.
- **Rejected:** removing the film from Trakt's paused list on Mark as watched. Trakt drops a paused entry once
  the title is in history, so the extra call adds nothing.

### 7. The category panel: the 5 / 7 column design, smooth (23cdc01)

- **Asked for by the owner.** The UX review (74df2d8) had replaced the side panel, which shrank the grid from 7
  to 5 columns, with a panel fading over a fixed 7-column grid to stop the jank. The owner found the overlay
  ugly and preferred the old design. First try: a fixed panel beside a fixed 5-column grid, dimmed in the
  posters. The owner then asked for the 5/7 swap itself, without jank, and that is what shipped.
- **Why the old design was janky:** (1) the panel's width was an `animateDpAsState`, so the whole screen was
  remeasured and relaid out on every frame of the transition (about 15 frames); (2) going from 5 to 7 columns
  changed every poster's size, so Coil (which sizes requests from layout) decoded each visible image again.
- **Change:** the panel width and the column count switch in one layout pass. After it, a `graphicsLayer`
  slide (from `panelShown`, read only while drawing) draws the grid from where it was to where it is, and
  fades and slides the panel, as before. `panelSpaceFor(width)` gives the panel exactly the room that makes a
  poster as wide in 5 columns beside it as in 7 without (about 228 dp on the TV). The swap then moves posters
  and never resizes or reloads one. The header spans the full width again.
- **Tests:** new `PanelSpaceTest` (equal poster widths at three widths). Every grid test class passes. The
  screenshots `43_genres_movies` (categories and 5 columns) and `27_sorted_grid` (7 columns) both show 188 px
  posters and full header titles.
- **Build:** `assembleDebug` OK; suite 452/0; lint 0 errors.
- **TV:** pending. The owner is watching on the real JBOS. The `perf.sh` journey enters and leaves the Movies
  and Series grids, so it covers this; compare with the baseline when the TV is free.
- **Rejected:** (a) the overlay as it was: the owner found it ugly. (b) A fixed panel with a fixed 5-column
  grid: steady, but the owner prefers 7 columns once in the posters.

### 8. Grid header: category and position (d37d029)

- **Review:** the grid after cycle 7. In the posters (7 columns) the categories are hidden, so nothing said which
  one was open; and in a category of hundreds there was no sense of where you were.
- **Change:** with a poster focused, the header's facts line ends with `placeLabel`: the category and "N of M".
  Posters in the For you Watchlist row show only the category. One `indexOfFirst` per focus change, inside
  the header's own recompose scope.
- **Test:** new `PlaceLabelTest`. Screenshot `27_sorted_grid` reads "2022 · ★ 6.5 · Action · 1 of 12".
- **Build:** `assembleDebug` OK (the first try hit a transient Gradle analytics-service error and passed on
  rerun); suite 455/0; lint 0 errors.
- **TV:** pending (owner watching).

### 9. Watchlist row posters the grid's size (ed6fb21)

- **Review:** the For you screenshot after cycle 7. The Watchlist poster was tiny, and its placeholder title
  broke mid-word. A debug print showed the row computing `(maxWidth - gaps) / columns` with the new column
  count (7) and the old width (548 dp), giving 61 dp. That is a pass with the wrong size and a needless
  image decode each time focus enters or leaves the posters, and in the test it was still the size on screen.
- **Change:** `gridPosterWidth(width)` (the poster width, the same in 5 and 7 columns by cycle 7's design) is
  worked out once in the screen and passed to `WatchlistRow`. The row drops its `BoxWithConstraints`, one
  subcomposition fewer. `panelSpaceFor` uses the same function.
- **Test:** `WatchlistTest.forYou_showsTheWatchlistRow` now checks that the focused Watchlist poster is over
  88 dp wide. The screenshot `60_for_you_watchlist` shows it at full size.
- **Build:** `assembleDebug` OK; suite 455/0; lint 0 errors.
- **TV:** pending (owner watching).

### 10. Player time bar drawn, not laid out (92d349d)

- **Review:** the player controls (performance). `Progress` polls the position every 500 ms; each update
  recomposed `SeekLine`, a `BoxWithConstraints` (subcomposition) of four boxes with offsets, which were measured
  and laid out again over the playing video. `ScrubBar` did the same on every skip or scan step.
- **Change:** both are one `Spacer` with `drawBehind`. The film bar draws the track, played part, skip origin
  tick and handle (ring when focused), with the handle kept inside the ends as before. A position change now
  only redraws. The time texts still recompose, as they must to change.
- **Test:** new `SeekLineTest` renders the bar at 0, 40 %, 60 % (focused, with origin) and 100 %. Screenshot
  `70_seek_lines` checked: handles inside at both ends, ring and thicker track when focused, origin tick placed.
  Playback tests can't show the controls (the test host can't play).
- **Build:** `assembleDebug` OK; suite 456/0; lint 0 errors.
- **TV:** pending (owner watching). The `perf.sh` journey doesn't play video (Trakt), so this can only be judged
  by reasoning; it removes work and adds none.
- **Rejected:** polling the position only every second. The 500 ms tick keeps the clock text from skipping
  a second now and then, and it's cheap now the bar is drawn.

### 11. Choice pills: the chosen one has a tick (25e8c6d)

- **Review:** Settings and the series page (UI polish). The series page screenshots looked right. In Settings,
  a choice's set option (`JbosButton(selected = true)`) differed from the others only by a 24 % white fill and a
  light border: in `tour_6c_settings_playback` "On" and "Off" were hard to tell apart unless one was focused.
  The same pill is used by 26 choices (Settings, subtitle size in the player, thumbs).
- **Change:** a selected `JbosButton` with no icon of its own shows the existing `JbosIcons.Check` before its
  text. It reads without relying on colour, and costs one vector icon.
- **Test:** screenshot `tour_6c_settings_playback` checked: ticks on "On", "On" and "Plays by itself", both
  focused and not.
- **Build:** `assembleDebug` OK; suite 456/0; lint 0 errors.
- **TV:** pending (owner watching).
- **Rejected:** an amber fill for the set option (amber already marks a set toggle among the player icons,
  and colour alone is weaker than a tick); reserving tick space on every pill so widths never change (wider pills
  everywhere for a small shift only when the choice changes).

### 12. Reminders know the channel you zapped to (8ac2818)

- **Review:** programme reminders (`ReminderPopup.kt`, `dueReminders`), bugs. The pop-up never shows for the
  live channel being watched, but it took that channel from the player's route. Up/Down, the channel list and
  Left (previous channel) tune inside the player without changing the route. So after a zap, a reminder for the
  channel now on screen popped up over it (Watch restarted it), and one for the channel left was held back.
- **Change:** `PlayerScreen(onLiveChannel)` reports the channel it shows; the nav graph keeps it by player
  entry, and `liveChannelOnScreen(route, entryId, zapped)` picks it (the route's channel until a zap in that
  entry). `ReminderHost` takes the channel as a lambda read at each check, so a zap recomposes nothing: the
  first version read it in the graph's body, which recomposed the NavHost on every zap.
- **Test:** new `LiveChannelOnScreenTest` (4 cases); `ReminderTest` 13/13. `HomeLayoutTest`'s pin waits went
  from 3 s to 10 s: it failed once under a loaded full suite and passes alone (unrelated to this change).
- **Build:** `assembleDebug` OK; suite 460/0; lint 0 errors (the clean run after both fixes).
- **TV:** pending (Stick asleep; not woken).
- **Rejected:** a shared "now watching" flow in `AppContainer` (global state for one reader); also marking a
  reminder used up when its channel is on screen (switching away within five minutes still deserves it).

### 13. Reminder banner bar drawn, not resized (518da70)

- **Review:** what runs over playing video (performance). The reminder banner shown over the player has a bar
  that runs down for 15 s: `Box(Modifier.fillMaxWidth(left.value)...)`, reading the `Animatable` in composition.
  So the whole banner (logo, three texts, Watch button) recomposed and was measured and laid out again on every
  frame for 15 s, on top of video decoding.
- **Change:** the bar is one `Spacer(fillMaxWidth().height(3.dp).drawBehind { drawRect(width * left.value) })`;
  the animation is read only while drawing, so a frame is a redraw of one rectangle.
- **Test:** new `ReminderBannerTest` pauses the test clock 7.5 s into the banner and saves
  `71_reminder_banner_half`: bar at half width (545 to 1185 px of 545 to 1823), clipped by the panel's
  rounded corner as before. (A screenshot through the dialog shows nothing: the helper draws the activity window
  only, so `ReminderBanner` is now `internal` and drawn directly.) `ReminderTest` 13/13.
- **Build:** `assembleDebug` OK; lint 0 errors; suite 461/0. The first suite run had one failure,
  `FocusReturnTest.searchSection_backFromAResult_focusesThatResult`, a `FileNotFoundException` in Robolectric's
  temp DataStore folder (Windows file race, nothing to do with this); the rerun was clean.
- **TV:** pending (Stick asleep). The `perf.sh` journey doesn't show reminders, so the gain is by reasoning:
  15 s x 60 frames of composition and layout removed.
- **Rejected:** dropping the bar (it says how long until the banner goes, useful over a match); a `scaleX`
  graphicsLayer (draws the same but needs a transform origin and a layer for a 3 dp line).

### 14. Channel list: what's next (2e66548)

- **Review:** live TV in the player (feature). The channel list over the picture (OK) shows each channel's
  programme now and its progress, but not what follows; the guide does, but opening it leaves the picture.
  Choosing a channel is often about what starts next (the match at 20:00).
- **Change:** `LiveChannelPanel` gains a line under the list: `NEXT  ·  20:30  Weather Watch` for the focused
  row, from the now/next map it already loads (no new query). The line is always laid out (blank for a channel
  without a guide), so the list never changes height as focus moves. The focused channel is a state read only
  inside the small `NextLine` composable, so a focus move recomposes that one text, not the panel.
- **Test:** `PlayerLiveTest.ok_opensTheChannelList_andTunesFromIt` now checks the next line on News 1 and that
  it's blank on News 3 (no guide). Screenshot `20b_live_channel_list_next` checked. PlayerLiveTest 8/8.
- **Build:** `assembleDebug` OK; suite 461/0; lint 0 errors.
- **TV:** pending (owner watching).
- **Seen for later:** on the focused (white) row the programme title is light grey on white and the progress
  track vanishes: the row sets explicit light colours. Taken as cycle 15.
- **Rejected:** "Watch from the start" for the programme on now, on catch-up channels: whether this provider
  serves a programme still airing from its archive can't be checked (the owner's one stream is in use, and
  JBOS Test mustn't play), and a button that stalls at the live point isn't clearly useful. Also the next
  programme inside every row (truncates in 420 dp) and only in the focused row (rows would jump).

### 15. Readable second lines on focused rows (f5f8885)

- **Review:** list rows (UI polish), from cycle 14's screenshot. `ListItem` switches its content colour to dark
  on the white focused row, but six texts inside rows set `JbosPalette.Secondary` (light grey) explicitly: the
  Settings page blurbs ("Login, status and servers" in `tour_6_settings`), what's on in the live channel list,
  guide ids and list counts in the channel menus, and the Sort and Search items above the grid. Focused, each was
  light grey on white. The channel list's progress track (white at 25 %) also vanished on the focused row.
- **Change:** `rowSecondary` and `rowTrack` in `Rows.kt` follow the row's `LocalContentColor`: unchanged at rest,
  `OnFocus` at 70 % (text) or 15 % (track) when focused. Sort and Search drop the explicit grey (the row's own
  colour at rest is already that grey). No extra state or recomposition: the colour local already changes.
- **Test:** screenshots `tour_6_settings` and `20b_live_channel_list_next` checked: dark grey second lines and a
  visible track on the focused row; unfocused rows identical. UiTourTest 10/10, PlayerLiveTest 8/8.
- **Build:** `assembleDebug` OK; suite 461/0; lint 0 errors.
- **TV:** pending (owner watching).
- **Rejected:** making `ListItem` take a `subtitle` parameter (a wider API change across nine callers for the same
  result); a grey focus fill instead of white (the white focus is the app's clear, consistent focus state).

### 16. Ticked episodes leave Continue watching (ed74bfe)

- **Review:** `LibraryRepository` (bugs): watched state, resume points and each series' place. Ticking an
  episode by hand, alone or with its season (`setEpisodeWatched`, `setEpisodesWatched`), deleted the episode's
  own resume point but not the series' place (`series_progress`). Half-way through S1 E3, then marking it
  watched: the series page still said "Resume S1 E3 · 25 min left", and Home's Continue watching showed E3 with
  its bar and resumed it at 20:00.
- **Change:** after ticking, `finishPlaceOn` looks at each series' place: if it is part-way into a ticked
  episode, its position is set to its length (1 ms of 1 ms when the length is unknown), so both the series page
  and Home offer the next episode ("Next episode after S1 E3"). The place's time is kept, so marking doesn't
  reorder Continue watching. Unticking leaves the place alone. Trakt imports (`tickEpisodes`) are unchanged: they
  deliberately don't move Continue.
- **Test:** `WatchedEpisodesTest.tickingTheEpisodeContinueIsPartWay_makesContinueOfferTheNextOne` (made-up
  episodes): ticked place is finished and keeps its time; ticking another episode leaves a place alone.
- **Build:** `assembleDebug` OK; suite 462/0; lint 0 errors.
- **TV:** pending (owner watching).
- **Rejected:** deleting the series' place on a tick (it would drop the show from Continue watching altogether,
  losing "next episode"); doing the place update inside the tick's Room transaction (a Flow read inside
  `withTransaction` risks blocking; the two writes needn't be atomic).

### 17. Skeletons and countdown animate in the draw phase (ae1aaf3)

- **Review:** animations read during composition (performance; the pattern behind cycles 10 and 13).
  `Modifier.skeleton()` (`JbosMotion.ambient` is on for the Stick) read its infinite sweep in the `composed`
  block, so every placeholder block recomposed on every frame while a page loaded: a loading grid has dozens,
  at the moment the page is busiest (first open of Movies or Series, a category change, Home). The Next episode
  card's countdown bar was `fillMaxWidth(left)`, recomposing and relaying out the card (picture, texts, hints)
  every frame for its countdown over a playing episode.
- **Change:** the skeleton keeps the animation's `State` and reads `.value` inside `drawBehind`; the countdown
  is one `Spacer` drawing its accent rectangle at `width * left.value`. Same look, redraw only.
- **Test:** screenshot `tour_7_next_episode` checked (bar at 7 s of the countdown, clipped by the picture's
  corner as before). Tests run with ambient motion off, so the sweep isn't drawn there; the skeleton screenshots
  are unchanged. NextUpCardTest 2/2, UiTourTest 10/10.
- **Build:** `assembleDebug` OK; suite 462/0; lint 0 errors.
- **TV:** pending (owner watching). The `perf.sh` journey opens Movies and Series, where skeletons show briefly,
  so this one should show in its frame numbers when measured.
- **Seen for later:** the card's "Keep watching  Back" hint is cut to "Bac" (the text column is too narrow).
- **Rejected:** dropping the sweep on the Stick (it's the only sign a slow page is still working).

### 18. Hide watched films (e47e530)

- **Review:** Movies browsing (feature). Sort and the watched tick exist, but with a watch history (Trakt fills
  it) browsing a genre for something new means scrolling past every film already seen. Nothing filtered them.
- **Change:** the Sort menu (films only, not Sport) ends with "Hide watched films" / "Show watched films",
  stored per account in DataStore (`hide_watched_films:<account>`, absent when off). The grid's list is the
  category's posters filtered by the watched ids it already collects (no new query; the list isn't paged).
  So it's never a mystery: the Sort button reads "Sort: Popular  ·  unwatched" while on, a toast confirms each
  change, and a category where every film is watched says "You've watched every film here" with how to show
  them. A film marked watched from the grid's menu stays in place until the category changes, so focus never
  loses its poster.
- **Test:** `PosterSortTest.hideWatchedFilms_fromTheSortMenu_andBackAgain`: a made-up watched film leaves the
  grid and the button changes; Show brings it back. Screenshot `27b_hide_watched` checked (11 films, button
  and toast). PosterSortTest 3/3.
- **Build:** `assembleDebug` OK; suite 463/0; lint 0 errors.
- **TV:** pending (owner watching).
- **Rejected:** the same for TV shows (a show is never "watched" as a whole; episodes are); a per-profile
  setting (per account matches Sort, and each profile's own watched list is what gets hidden); a separate
  Filter button (another stop in the header row for one switch).

### 19. Next episode card: the Back hint fits (e27f83b)

- **Review:** the Next episode card (UI polish), seen in cycle 17's screenshot: the second key hint read
  "Keep watching  Bac". The text column was 306 dp (560 dp card, 208 dp picture, gap and padding) and the two
  hints need about 305 dp at the test fonts, so any font difference cut the last word.
- **Change:** the card is 600 dp wide and its picture 192 dp (still 16:9): the text column is 362 dp, about
  55 dp spare. The card still sits in the bottom-right corner, over less than two thirds of the width.
- **Test:** `NextUpCardTest.autoplay_countsDown` now checks, from each hint's text layout, that none of
  "Play now", "OK", "Keep watching", "Back" overflows. Run against the old layout it fails ("Back" is cut
  off); with the change it passes. Screenshot `tour_7_next_episode` checked.
- **Build:** `assembleDebug` OK; suite 463/0; lint 0 errors.
- **TV:** skipped. The Stick was awake with no player wake lock, but the real JBOS was the resumed activity:
  the owner had just stopped watching and was using it, so launching JBOS Test would have taken their screen.
- **Rejected:** smaller hint text (it's read from across the room); dropping the key names (they say which
  remote button does what, as the card isn't focusable).

### 20. Films watched elsewhere get their tick (ffb8dab)

- **Review:** the Trakt import (`TraktPlaybackImport`, bugs), after cycle 18. Episodes watched in any app are
  ticked from Trakt (`tickEpisodes`, `tickFromTrakt`), but a film in recent Trakt history only had its older
  resume point cleared: nothing ever wrote it to `watched_movies`. Its poster had no tick, its page offered
  "Mark as watched", and cycle 18's Hide watched films couldn't hide it. (Cycle 18's note that Trakt fills the
  watched list was wrong until this.)
- **Change:** new `LibraryRepository.tickMovies(ids, at)` (like `tickEpisodes`: ticks only, no Watchlist or
  Continue change). `finishedMovie` ticks every copy of the film, so whichever copy's poster shows has it,
  unless a copy has a place saved here since (being watched again here: a ticked film has no resume point).
  Recent history is the last 30 days, up to 100 watches, read as before.
- **Test:** `TraktTest.watchedElsewhere_movesContinueWatchingOn_andTicksTheShowPage` now checks the made-up
  film finished elsewhere is ticked and the one re-watched here since isn't. TraktTest 16/16.
- **Build:** `assembleDebug` OK; suite 463/0; lint 0 errors.
- **TV:** pending (owner watching).
- **Rejected:** importing the whole Trakt film history (a bigger, slower sync; recent history covers films
  watched from now on); taking ticked films off the Watchlist here (Trakt does that itself, and a silent
  removal from an import would surprise).

## Rejected ideas (not to be revisited)

- Search row headers saying "Hold OK for options" (cycle 1): clutter; the grid teaches the gesture.
- A try/catch around the series page's single-episode tick (cycle 2): no realistic failure.
- A separate "New" virtual category for provider-category users (cycle 3): duplicates Recently added; heavy query.
- Guide timeline drawn by hand with TextMeasurer (cycle 4): complexity for an unproven gain.
- A permanently labelled watched pill on the film page (cycle 5): overflows the row in the worst case.
- Search channel-card initials collisions (cycle 5): only visible with logo-less test data.
- Number-key channel entry in the guide (cycle 6 review): Fire TV remotes have no number keys.
- Clearing Trakt's paused entry when marking a film watched (cycle 6): Trakt does it itself.
- The category overlay over a 7-column grid, and a fixed panel with 5 columns (cycle 7): the owner prefers the 5/7 swap.
- A 1 s position poll in the player (cycle 10): the clock would skip seconds; the bar is cheap now.
- An amber fill, or fixed tick space, for set choice pills (cycle 11): a tick alone is clearer and lighter.
- A global "now watching" flow, or using up a reminder whose channel is on screen (cycle 12).
- Dropping the reminder banner's countdown bar, or scaling it with a graphicsLayer (cycle 13).
- A subtitle timing control (cycle 14 review): already there for downloaded subtitles (`moveSubtitles`).
- "Watch from the start" for the live programme on catch-up channels (cycle 14): can't verify the provider serves an airing programme.
- The next programme inside every channel row, or only the focused one (cycle 14): truncation, or rows jumping.
- A `subtitle` parameter on ListItem, or a grey focus fill, for focused-row contrast (cycle 15).
- Deleting a series' Continue place when its episode is ticked (cycle 16): loses "next episode".
- Turning off the skeleton sweep on the Stick (cycle 17): it shows a slow page is still working.
- Hide watched for TV shows, a per-profile setting, or a separate Filter button (cycle 18).
- Smaller key-hint text, or no key names, on the Next episode card (cycle 19).
- Importing all Trakt film history, or Watchlist removal on import (cycle 20).

## Blocked / skipped

- Cycle 1 TV step: the owner was watching on the real JBOS.
- Cycle 2 TV step: owner watching; and the change only affects Trakt traffic.
- Cycle 3 TV step: owner watching. Cycle 3 took the feature slot ahead of performance for that reason.
- Cycle 4 TV step: owner watching.
- Cycle 5 TV step: Stick offline (asleep); not woken.
- Cycle 6 TV step: Stick offline.
- Cycle 7 TV step: owner watching.
- Cycles 8 to 11 TV step: owner watching.
- Cycle 12 TV step: Stick offline (asleep).
- Cycle 13 TV step: Stick offline (asleep).
- Cycle 14 TV step: owner watching.
- Cycle 15 TV step: owner watching.
- Cycle 16 TV step: owner watching.
- Cycle 17 TV step: owner watching.
- Cycle 18 TV step: owner watching.
- Cycle 19 TV step: the real JBOS was in use (resumed, just stopped playing); not taken over.
- Cycle 20 TV step: owner watching.

## Pending measurements

- Cycles 1–7 were not measured on the TV (cycle 7, the grid, matters most). When it is free: install HEAD as JBOS Test and run `perf.sh 4`
  (first run is a warm-up), compare with the baseline, and look at the guide, Search and Home See all on screen.
