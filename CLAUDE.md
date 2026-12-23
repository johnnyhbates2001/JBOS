# JBOS: working rules

JBOS is a Fire TV IPTV app (Xtream provider). The Android project is in `android/`.

## Auto-improve run (started 2026-12-23; stopped by the owner after cycle 20. Do not resume unless asked)

Goal: `IMPROVEMENTS.md` logs 50 completed improvement cycles, each with its own commit hash and a
passing build.

- Work only on branch `auto-improve`. Never push, and never touch `main`.
- Each cycle:
  1. Review one area of the code or one screen. Rotate UI polish → bugs → performance → small
     features, UI first.
  2. Pick the single most valuable change. Log rejected ideas and why in `IMPROVEMENTS.md`; don't
     revisit them.
  3. Implement it, then build and run the tests and lint.
  4. If the Fire Stick is connected (adb 192.168.1.240:5555), install as JBOS Test, navigate with
     D-pad key events, take screenshots and look at them, check logcat for crashes, and compare
     `dumpsys gfxinfo` and `meminfo` with the baseline.
  5. Revert if it breaks anything or measurably hurts frame times, memory or startup. Otherwise
     commit, and log what changed, why, and the before/after numbers.
- The target is a low-powered Fire TV Stick: smoothness beats visual flair.
- Everything must work by remote, with obvious focus states and no focus traps.
- Features must be clearly useful and justified. No filler changes to reach 50; if ideas run low,
  review a different area in more depth.
- Don't ask the owner questions: make the sensible choice and log it. If blocked, log it and move on.

## Always

- Never log, print or commit Xtream credentials, stream URLs (they contain credentials), API keys
  (`android/local.properties`), the keystore or `keystore.properties`. Redact logcat with
  `sed -E 's#https?://[^ ]+#<url>#g'`. Screenshots of Settings/Account show the provider host:
  keep them in the scratchpad, never commit them.
- Never uninstall the app or clear its data. Don't clear the TV's log (`logcat -c`).
- On the TV, only drive JBOS Test (`dev.jbos.tv.debug`). Never press keys into the real JBOS
  (`dev.jbos.tv`). If the real JBOS is playing (an `ExoPlayer:WakeLockManager` wake lock for its
  pid), the owner is watching: skip the TV step for that cycle and log it (the account allows one
  stream). Don't wake a sleeping TV. In JBOS Test, don't play films or episodes (Trakt scrobbles),
  and never press OK on Trakt "Disconnect" or on Continue watching cards.
- Tests: Robolectric (JUnit4) in `app`, JUnit5 in the core modules. Tests use made-up data only.
- Many files are CRLF: keep each file's line endings consistent.
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
