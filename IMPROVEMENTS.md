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

## Rejected ideas (not to be revisited)

- Search row headers saying "Hold OK for options" (cycle 1): clutter; the grid teaches the gesture.
- A try/catch around the series page's single-episode tick (cycle 2): no realistic failure.
- A separate "New" virtual category for provider-category users (cycle 3): duplicates Recently added; heavy query.
- Guide timeline drawn by hand with TextMeasurer (cycle 4): complexity for an unproven gain.

## Blocked / skipped

- Cycle 1 TV step: the owner was watching on the real JBOS.
- Cycle 2 TV step: owner watching; and the change only affects Trakt traffic.
- Cycle 3 TV step: owner watching. Cycle 3 took the feature slot ahead of performance for that reason.
- Cycle 4 TV step: owner watching.

## Pending measurements

- Cycles 1–4 were not measured on the TV. When it is free: install HEAD as JBOS Test and run `perf.sh 4`
  (first run is a warm-up), compare with the baseline, and look at the guide, Search and Home See all on screen.
