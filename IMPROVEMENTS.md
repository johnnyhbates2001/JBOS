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

## Cycle details

## Rejected ideas (not to be revisited)

## Blocked / skipped
