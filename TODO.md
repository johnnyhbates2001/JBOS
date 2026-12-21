# JBOS to-do list

This is the shared to-do list for JBOS, the Fire TV IPTV app in `android/`. The owner and
Claude Code both use it. It records what has been agreed to build, enough context to start
each item cold, and the decisions made along the way.

## How to use this file

**If you are Claude Code starting a session:**

1. Read this file, then `README.md` (features) and `docs/architecture.md` (modules, focus
   rules, testing). Most items touch focus handling on a TV remote, and the rules there
   matter.
2. Work on an item only when the owner asks for it (by number or name). This list says what
   has been agreed, not what to do next on your own.
3. When you start an item, change its box to `[~]`. When it's finished (built, tested and
   committed), change it to `[x]` and add the date and commit hash under the item. Update
   this file in the same commit as the work.
4. If you find something worth doing that isn't asked for, add it under **Ideas** rather than
   doing it. When the owner decides something, write it down under the item's **Decisions**
   so the next session doesn't ask again.
5. Keep each item self-contained: why it's wanted, what to build, how to tell it's done, and
   open questions. Remove context that has gone stale.

**Status:** `[ ]` to do · `[~]` in progress · `[x]` done · `[-]` dropped (say why)

## Working rules

These come from the owner and apply to every item.

- **Never install on the TV, push, merge or release without asking first.** Installing
  restarts the app and interrupts whoever is watching, so ask even if the owner said yes for
  an earlier build.
- Work on a feature branch. Commit when the work is done and tested. Commit messages end
  with the `Co-Authored-By` line Claude Code is given.
- **Never log or print stream URLs**: Xtream URLs contain the username and password. Use
  `JbosLog` with labels like "channel 123". Never commit or print `android/keystore/` or
  `android/keystore.properties`.
- Provider data copied off the TV for debugging stays on this machine.
- Run the full suite before committing (from `android/`):
  `./gradlew :core:xtream:test :core:domain:test :core:data:testDebugUnitTest :app:testDebugUnitTest assembleDebug`
- Pure rules go in `core:domain` with JUnit 5 tests (see `EpisodeMarkers`, `TitleDedupe`).
  Remote-control behaviour gets a Robolectric test in `app/src/test` (see `TestSupport.kt`).
- The device is a Fire TV Stick 4K (2018): Android 7.1 (API 25), 1.5 GB RAM. Keep work off the
  main thread and memory modest. Blur isn't available.

---

## 1. Catch-up TV `[x]`

**Done:** 2026-12-21. Commit "Catch-up TV: play past programmes from the guide". Step 1 checked against the owner's provider with a temporary probe on JBOS Test (not committed, nothing but HTTP results logged): both URL forms work, and the provider reads the start time in its own zone, Europe/Amsterdam (`serverTimezone`). "10 minutes ago" written in Amsterdam time plays, while written in Helsinki time it is 50 minutes in the future and gets 404 (in UTC it would have failed too if the server used UTC). JBOS uses the path form, with `AccountRepository.serverZone()` (from the account check, cached for the run). Step 2: the guide import keeps past programmes for catch-up channels' guide ids, up to their archive days, at most 7 (`EpgRepository.CATCHUP_MAX_DAYS`); other channels still keep an hour. On a catch-up row, Left and Rewind go back into the archive; finished programmes show ↺, and the panel says "OK plays it from the start". Moving to a row without catch-up brings the guide back to now. Step 3: `PlayerKind.CATCHUP` plays `CatalogRepository.catchupUrl` (programme start to end) and seeks like a film. It saves no resume point. Checked on the TV after a sync: past programmes show on TVC News, CNN 4K, CNBC, Bloomberg and others. OK on "Journalists' Hangout" (00:00–00:30) played it from its start: the channel's own clock showed 00:59 WAT, a minute before 01:00 WAT, which is 00:00 UK. Skipping worked (29:01 long). Also fixed: the ruler's day label ("Yesterday 21:30") ran into the next label, and Left on a row with no listings sometimes needed two presses. Tests: CatchupTest. **Not done:** step 4 ("Start over" in the live player), and a "Live" button in the catch-up player (Back returns to the guide).

**Why:** start a programme from the beginning, or watch one that already aired, on channels
whose provider keeps recordings.

**What we know:**
- Xtream marks catch-up channels with `tv_archive` (0/1) and `tv_archive_duration` (days).
  The parser reads both (`XtreamParser`, `archiveDurationDays`), but `LiveStreamEntity`
  only stores `hasArchive`. The duration needs a new column, which means a Room migration
  (see `DatabaseMigrationTest`).
- The owner's provider flags 982 of about 58,000 channels (checked December 2026).
- The usual timeshift URL is
  `{base}/timeshift/{user}/{pass}/{durationMinutes}/{YYYY-MM-DD:HH-MM}/{streamId}.ts`
  (some panels use `streaming/timeshift.php?...`). Times are usually in the server's
  timezone (`serverTimezone` in `AccountStatus`). Check this against the real provider
  before building the UI. Never log the URL.
- The guide currently keeps programmes from an hour ago to about 30 hours ahead
  (`EpgRepository`). Catch-up channels need their past days kept, up to their archive
  duration.

**Plan:**
1. Store the archive duration. Write a `timeshiftUrl(...)` builder in `core:xtream` with unit
   tests. Try one real catch-up programme on the TV.
2. Guide: on catch-up channels, Left can move into past programmes (marked with a ↺ badge),
   and OK on a past programme plays it from its start.
3. Player: a new `PlayerKind.CATCHUP` that can seek within the programme (skipping and
   scanning as for movies). It shows the programme title and time, and a "Live" button that
   jumps to the channel's live stream.
4. Optional: "Start over" in the live player when the current programme is on a catch-up
   channel.

**Done when:** a past programme on a catch-up channel plays from its start on the TV and can
be skipped through. Channels without catch-up behave as today.

**Open questions:** how far back the guide should show (archive duration vs. guide storage
on a 1.5 GB device).

## 2. Auto-reconnect when a stream drops `[x]`

**Done:** 2026-12-20. Commit "Reconnect quietly when a stream drops". `ReconnectPolicy` (in `PlaybackErrors.kt`) decides; network/IO errors, 5xx/429 and (live only) malformed TS are retried after 1, 2 and 4 s with a "Reconnecting…" label. Not yet tried on the TV with a real dropout.

**Why:** IPTV streams often stall briefly. At the moment that shows an error panel with Retry
(`PlayerViewModel.onPlayerError` → `PlaybackErrors`).

**Plan:**
- For network and IO errors (not "not found" or "forbidden", which won't recover), retry
  quietly up to 3 times with growing delays (about 1 s, 2 s, 4 s). Show the spinner and a
  small "Reconnecting…" label, then the error panel if every retry fails.
- Live TV reconnects at the live edge; movies and episodes resume where they stopped.
- Reset the retry count once playback has run smoothly for a while (e.g. 30 s), so a stream
  that drops once an hour always gets its retries.
- Log each attempt with the error code name. Never log the URL.

**Done when:** pulling the network briefly during live TV recovers by itself. A dead channel
still shows the error panel after the retries. Unit-test the retry and backoff decision as a
pure function.

## 3. Previous channel `[x]`

**Done:** 2026-12-20. Commit "Left jumps back to the previous channel". Decision: Right on live TV still does nothing. The previous channel is the one actually tuned (not ones skipped past while zapping), and at start it's the last channel from history, so going guide → channel → guide → channel works.

**Why:** flipping between two channels (e.g. two matches) currently means zapping through
the list. Left and Right do nothing on live TV (`PlayerScreen` key handling).

**Plan:**
- The player remembers the previous channel during the session, including across a channel
  picked from the guide and back.
- **Left** on live TV jumps to the previous channel, and Left again jumps back. The channel
  banner shows it (e.g. "◀ Previous: Sky Sports Main Event").
- It can reach outside the current zapping category. If the previous channel is in another
  category, Up/Down then zap through that channel's category.

**Open questions:** what Right does on live TV (nothing for now, or maybe open the guide).

**Done when:** a Robolectric test shows Left toggling between two channels and the banner
naming the previous one.

## 4. Picture size: Fit / Fill / Zoom `[x]`

**Done:** 2026-12-20. Commit "Picture size: Fit, Zoom or Stretch". The ⛶ button sits in the player controls; the controls row now scrolls sideways if it overflows. Fit is the default and isn't stored.

**Why:** many IPTV channels are letterboxed or 4:3, which leaves black bars.

**Plan:**
- Add a button in the player controls that cycles **Fit** (today's default) → **Zoom**
  (crop to fill) → **Stretch**. The `PlayerView` setting is `resizeMode`
  (`AspectRatioFrameLayout.RESIZE_MODE_*`).
- Remember the choice per live channel, and globally for movies and episodes, in
  `SettingsStore`. A toast confirms the mode.

**Done when:** the mode survives leaving and reopening the channel or the app.

## 5. Remember the audio language `[x]`

**Done:** 2026-12-20. Commit "Remember the audio language". Key `audio_language` in `SettingsStore`, applied with `setPreferredAudioLanguage` in `setMedia`, for live TV too. Tracks without a language (or "und") don't change it.

**Why:** subtitles already carry over between movies and episodes (`SubtitlePrefs`); audio
should too, for files with several dubs.

**Plan:**
- When the user picks an audio track, store its language (key `audio_language`, as with
  `subtitles`). In `PlayerViewModel.setMedia`, call `setPreferredAudioLanguage(...)`.
- Many IPTV files don't label languages. When the picked track has no language, store
  nothing and keep the default.
- Live TV uses the same preference.

**Done when:** after picking e.g. English audio in one movie, the next movie with an English
track starts in English. Write a unit test like `SubtitlePrefsTest`.

## 8. Watched ticks in episode lists `[x]`

**Done:** 2026-12-20. New table watched_episodes (Room v4, MIGRATION_3_4, checked against the exported 4.json). saveEpisodePosition ticks an episode at 95% or more, which covers markEpisodeWatched from the Next episode pop-up and Next during the credits. LibraryRepository.watchedEpisodeIds / setEpisodeWatched; ticking or unticking by hand also clears the resume point. SeriesDetailScreen: ✓ column, "Watched" in the subtitle, "N of M watched · Hold OK (or press ☰) to mark watched" above the list, and hold OK / ☰ toggles with a toast. Tests: WatchedEpisodesTest (repository) and DatabaseMigrationTest (v1-3 to 4). Not screenshot-tested: the series screen needs get_series_info from a real server. Still to do: check on the TV. Item 27's Hide watched could now use watchedEpisodeIds for series, but movies have no watched record yet.

**Why:** in a series, it's hard to see which episodes you've watched.

**What we know:** `LibraryRepository.saveEpisodePosition` keeps a position only while it can
be resumed, and deletes it when the episode is nearly finished. So the app currently doesn't
remember which episodes were watched, only the series' latest episode (`series_progress`).
Check what `SeriesDetailScreen` shows today before designing.

**Plan:**
- Record watched episodes, e.g. a `watched` flag on `playback_positions` instead of deleting,
  or a small `watched_episodes` table. Either needs a Room migration.
- Show a ✓ on watched episodes, a progress bar on a part-watched one, and maybe "3 of 10
  watched" per season.
- Hold OK (or ☰) on an episode toggles watched or unwatched.

**Done when:** watching an episode to the end (or moving on from the Next episode pop-up)
ticks it, and the tick survives a restart.

## 10. Profiles (people + a household profile) `[x]`

**Done:** 2026-12-21. Commit "Profiles: separate favourites and Continue watching per person". **Storage:** no Room migration. A profile's own rows (`favorites`, `playback_positions`, `series_progress`, `watched_episodes`, `channel_lists`, `channel_list_items`) are stored under a *library id* in the existing `accountId` column: the plain account id for Household, `"<account>#p<n>"` for anyone else (`Profiles.libraryId`). So an upgrade leaves everything with Household. The joins take `(accountId, libraryId)`, and the guide still fetches every profile's favourite and listed channels (`epgIdsOfAnyProfile`, `epgIdsInLists`). The last and recent channels and recent searches are also kept per profile. Shared: the catalog, hidden categories and other catalog rules, the guide, picture, subtitle and audio defaults, `ShowMarkers`, dead channels, the home layout and Follows. **Profiles** live in DataStore (`profiles:<account>`, `active_profile:<account>`). `ProfileRepository` handles add, rename, colour, delete (its rows and settings go too) and `switchTo`, and the app opens on the last one used. **UI:** a chip at the top of the side rail (where the J was) shows who is watching. From the rail's Home item, Up then OK opens "Who's watching?", then pick (3–4 presses from Home; reaching the rail from Home's content takes one more). Settings → Profiles has Use / In use, Rename, Colour (6), Delete and Add profile…. Tests: ProfilesTest in core:domain (ids, saving, names, limits) and in app (separate favourites, Continue watching and last channel; Household keeps the old data; delete clears a profile and puts Household back in use; the guide keeps every profile's favourites; switching from the rail). Checked on the TV with JBOS Test: the existing Continue watching stayed on Household, a new profile started empty, the app reopened on it, and switching back and deleting it worked. **Not done:** emoji avatars (colours only), and an optional "Who's watching?" on every launch.

**Why:** several people use the TV, and their favourites and Continue watching get mixed up.

**Design:**
- **Profiles:** each person gets their own favourites, Continue watching, resume points,
  series progress and watched ticks (item 8).
- **Household profile:** a built-in profile for shared viewing (family movie night, guests).
  It's the default, so the app works as today until someone makes a personal profile, and
  watching in it doesn't clutter anyone's personal Continue watching.
- **Shared by everyone:** the catalog, hidden categories, the account, the TV guide, picture
  and subtitle defaults, and learned intros and credits (`ShowMarkers`), because a show's
  intro is the same for everyone.
- **Switching:** the app opens on the last-used profile (no picker on every launch). A profile chip at the top of the
  side rail (where the J is) opens a picker, and Settings has profile
  management (add, rename, pick a colour or emoji, delete). A setting could ask "Who's
  watching?" on launch, for households that want it.
- **Storage:** library tables (`favorites`, `playback_positions`, `series_progress`) are
  keyed by `accountId`. Either add a `profileId` column (Room migration), or scope them by a
  combined key such as `"$accountId#$profileId"`, which avoids touching the catalog tables.
  Decide when starting. Existing data moves into the household profile.

**Decisions (owner, December 2026):**
- Profiles are **completely separate**: a personal profile never shows the household
  profile's favourites or Continue watching, and vice versa.
- **No PINs** on profiles (and no PIN lock anywhere; see Ideas).

**Done when:** two profiles keep separate favourites and Continue watching, switching takes
two presses from the home page, and an upgrade keeps all existing favourites (in the
household profile).

---

## 13. One poster per movie, versions on the detail page `[x]`

**Done:** 2026-12-20. Movies categories group copies by TitleDedupe.key (TitleDedupe.group). The copy shown is the one picked on a detail page (SettingsStore movie_version_picks), else one with a poster, else the first. Favourites and Continue watching are not grouped (they are per stream). The detail page has a Versions row (CatalogRepository.movieVersions: LIKE on normalizedName, then an exact key check, in visible categories only, ordered by category order). Labels come from TitleDedupe.versionLabel ("IN-CAM", "IN · FHD", "UHD", or "Standard") plus the category name. Picking a version replaces the detail page with that copy's. Decisions: group within a category only, as the open question allowed; series are not grouped. Tests: TitleDedupeTest (labels, group) and MovieVersionsTest.

**Why:** providers list a film once per language, country or quality ("IN - Udta Teer",
"AR-IN-S - Udta Teer", "IN-CAM - Udta Teer", "... 4K"), so the Movies grid repeats posters.

**What we know:** `TitleDedupe.key(name)` (core:domain) already groups copies. It drops
provider tags and quality tags and keeps the year. The home page's recent rows use it. The
Movies section still lists every copy. Copies may sit in different categories.

**Plan:**
- The Movies grid shows one poster per title within a category. Pick a representative copy
  (e.g. one with a poster, newest otherwise).
- The detail page lists the versions, labelled by their tag ("IN", "IN-CAM", "4K"…) and
  category, with Play/Resume per version. Remember the last version picked for a title.
- Resume points and favourites stay per stream id. Continue watching shows the copy that was
  actually watched.
- Do the same for series if their copies turn out to be a problem.

**Open questions:** whether to group across categories too (e.g. in Search).

**Done when:** a category with three copies of a film shows one poster, and its detail page
plays any of the three.

## 14. Mark dead channels `[x]`

**Done:** 2026-12-20. New table channel_failures (Room v5, MIGRATION_4_5, checked against 5.json). PlayerViewModel records a failure when a live error is finally shown (after item 2's retries; offline errors don't count) and clears it on READY. LibraryRepository.failedChannelIds() covers the last 7 days (DEAD_CHANNEL_MS); older rows are pruned on the next failure. The guide fades the row and adds a red ✕; On now fades the card and says "Didn't play last time". Zapping skips failed channels unless every other channel in the list failed. Setting: Settings → Hide channels that don't work (SettingsStore hide_dead_channels, off by default) filters them out of the guide. Decision: one 7-day window for both greying and hiding. Tests: DeadChannelsTest and DatabaseMigrationTest.

**Why:** IPTV lists contain many channels that never play.

**Plan:**
- When a live channel fails to play (after the retries in item 2), record the failure time
  per account and channel. When it plays, clear the record.
- The guide and On now grey out channels that failed in the last few days, with a "Hide
  channels that don't work" option in Settings. Hidden ones come back after a week, or when
  the user shows them again.
- Zapping skips greyed-out channels by default.

**Done when:** a channel that fails is shown greyed out the next time, and one that works
again goes back to normal.

## 15. Reorder favourites `[x]`

**Done:** 2026-12-20. favorites.sortIndex (Room v6; MIGRATION_5_6 adds the column and numbers existing favourites newest first, so the order doesn't change on upgrade). All favourite queries order by sortIndex; new favourites go to the end. LibraryRepository.moveFavorite(type, shownOrder, id, delta) rewrites the order in a transaction. In the guide's and in Movies/TV Shows' Favourites, hold OK or ☰ opens FavouriteMenu (Move / Remove / Cancel). Move shows ↕ and the hint; Up/Down (guide) or the arrows with Up/Down a row (posters) move it, and OK or Back places it. Focus follows the moved item and the guide scrolls to keep it visible. Also fixed an item 27 regression: Right from the top category went to the Sort button; it now always enters the posters. Tests: FavouriteOrderTest (repository, guide, movies), plus updated LibraryFocusTest and FocusRestoreCrashTest.

**Why:** favourites are ordered by when they were added (newest first), which decides the
order in On now, the guide's Favourites and zapping.

**Plan:** in the guide's Favourites (and Movies' Favourites), hold OK or ☰ opens a small menu:
**Move**, which enters a mode where Up/Down moves the item and OK places it, or **Remove**.
Store an explicit position, which needs a `sortIndex` on `favorites` and a Room migration.
New favourites go to the end.

**Done when:** a moved favourite keeps its place in the guide, On now and the player's zap
order, also after a restart.

## 16. Nightly background sync `[x]`

**Done:** 2026-12-20. Commit "Nightly background sync". WorkManager (work-runtime-ktx 2.9.1) runs NightlySyncWorker every 24 h, first at the next 4 am (NightlySync.delayUntilNext), with a 3-hour flex window, only when connected and the device is idle. It runs SyncManager.syncAndWait() (the same code as Sync now), then waits for the guide update (EpgRepository.awaitRefresh; if the catalog sync failed it still updates the guide). A failed sync keeps the old catalog, as before. SettingsStore: nightly_sync (on by default) and background_sync ("<time>:ok|failed"). Settings → Catalog has Nightly sync on / Off and "Last nightly sync: …". JbosApp schedules or cancels it at launch (KEEP, so restarts don't move it) and implements Configuration.Provider. Tests: NightlySyncTest (timing, scheduling once, cancelling). **Still to do on the TV:** check that Fire OS lets the job run in standby (the log shows "Nightly sync started"). If the "device idle" constraint never holds on Fire TV, drop it and rely on the 4 am window.

**Why:** new movies and an up-to-date guide should be there without opening Settings.

**Plan:** schedule a nightly WorkManager job (e.g. around 4 am, only when the device is
idle) that runs the catalog sync and the guide refresh, using the same code as "Sync now".
If the sync fails, keep the old catalog, as today. Settings shows the last background sync,
with an on/off switch. Check that Fire OS lets the job run while the TV is in standby.

**Done when:** the log shows a nightly sync, and new content appears without user action.

## 17. Stream info overlay `[x]`

**Done:** 2026-12-20. Commit "Stream info panel in the player". A "Stream info" button in the player controls (live and on demand; it reads "Hide stream info" while shown) toggles a panel on the right, between the top and bottom bars: resolution with SD/HD/Full HD/4K, frame rate, video codec, audio codec and channels, the stream's declared bitrate, the player's download speed estimate (AnalyticsListener.onBandwidthEstimate) and dropped of total frames (videoDecoderCounters). PlayerViewModel.toggleStreamInfo refreshes it every second while shown. Formatting is the pure StreamInfo.rows(). Tests: StreamInfoTest and PlayerLiveTest.streamInfo_togglesTheCornerPanel. **Still to do:** check the values on the TV for a live channel and a movie (in tests nothing plays, so every value reads Unknown).

**Why:** to tell which copy of a channel (HD, FHD, 4K, HEVC) actually looks best, and to help
diagnose stuttering.

**Plan:** an "Info" button in the player controls toggles a small corner panel: resolution,
frame rate, video codec, audio codec and channels, bitrate if known, and dropped frames.
The source is ExoPlayer's `videoFormat`/`audioFormat` and `DecoderCounters`.
`logVideoFormat` already reads some of this. Update it every second while shown.

**Done when:** the panel shows correct values for a live channel and a movie on the TV.

## 18. Recently watched channels `[x]`

**Done:** 2026-12-20. SettingsStore recent_channels:<account> keeps the last 5 channel ids, newest first; setLastChannel prepends to it. CatalogRepository.recentChannels() drops the one on Continue watching. forgetLastChannel also removes it from the recents, so removing it from Continue watching doesn't just move it into the row. Home: a "Recent channels" row below Continue watching (OnNowCard with now/next and progress); OK plays the channel in its own category; hold OK or ☰ removes it. Item 3's previous-channel jump still uses the last channel only (enough for toggling). Per-profile history waits for item 10. Tests: RecentChannelsTest.

**Why:** the home page and the previous-channel jump (item 3) remember only one channel.

**Plan:** keep the last 5 live channels per account, and per profile once item 10 exists.
Today it's the `last_channel` key in `SettingsStore`. On the home page, Continue watching
keeps the latest channel, and a "Recent channels" row shows the others. Hold OK removes one.
Item 3 can use the same history.

**Done when:** watching three channels shows them, newest first, on the home page.

## 19. Measure and trim startup time `[x]`

**Done:** 2026-12-21. Commit "Startup: time Home, decrypt the login once". Home now logs when each part is ready, counted from process start ("Continue watching ready at", "Recent films ready at", "Home ready at … ms after the app started", tag Home). Measured on JBOS Test, AOT-compiled with `cmd package compile -m speed` to stand in for the release build (which needs the owner's OK to install), cold start with `am start -W`. First frame (TotalTime): about 0.9–1.5 s, so nothing blocks it. Home ready: before 2.06 / 2.74 / 5.52 s (median 2.74 s); after, median 2.02 s over 5 runs (1.91–2.38 s). Found with temporary timing logs: the saved login was decrypted about 20 times at startup (15–70 ms each, all at once), because every collector of the credentials flow decoded it. `CredentialStore` now keeps the last decoded value. The rest is Room queries for Continue watching and recent films (about 1 s after the first frame), which fill in after the page is drawn. Possible next step: cache the last Home page and show it at once.

**Why:** the app now opens on the home page, which loads several things at once: Continue
watching, On now with guide data, recent movies and shows, and the account status check.
On the Stick, cold start and the first scroll should feel instant.

**What we know:** the baseline profile (`app/src/main/baseline-prof.txt`) is hand-written
with wildcards covering all of `dev.jbos.*`, so new screens are already included. There's
nothing to regenerate (see `docs/architecture.md`, "Startup performance"). Debug builds
are never precompiled, so measure on a **release** build (`./gradlew deployRelease` installs
and compiles it; ask the owner first).

**Plan:**
1. Measure cold start on the TV: `ActivityManager: Displayed` in logcat, and the time
   until the home rows appear (add a JbosLog line when the first row is ready).
2. Look for main-thread work and slow queries at launch (`continueWatching`,
   `recentMovies` overfetch, guide lookups). Fix the slow parts: e.g. show the tiles at
   once and fill the rows as they load, or cache the last home page state.
3. Record before and after timings here.

**Done when:** timings are recorded and nothing at launch blocks the first frame.

## 20. Channel list over live TV `[x]`

**Done:** 2026-12-20. Commit "Channel list over live TV". OK during live TV opens LiveChannelPanel on the left (420 dp): the zap list's category name, its channels with logo, number, what's on now and progress (epg.nowNext), ▶ on the playing one. Focus starts on the playing channel; Up/Down move, OK tunes (PlayerViewModel.tuneFromPanel, which makes that list the zap list and keeps the previous channel), Left opens a categories column (Favourites and the user's lists included; OK or Right loads one), Back closes, and it closes by itself after 15 s without a key press. The root key handler stands aside while it is open, so focus moves within it. **Decision:** the controls (More info, Audio, Picture, Stream info, Favourite) moved from OK to **Right**, which did nothing on live TV; ☰ still opens audio and subtitles. Key map updated in the PlayerScreen doc comment and the README. Tests: PlayerLiveTest.ok_opensTheChannelList_andTunesFromIt, channelList_leftPicksAnotherCategory; the More info and Stream info tests now open the controls with Right.

**Why:** to change channel without leaving the picture and going back to the guide.

**Plan:**
- During live TV, **OK** opens a slim panel on the left over the video, listing the current
  zapping category's channels: logo, number, name, what's on and progress (`epg.nowNext`).
  Focus starts on the playing channel. Up/Down moves, OK tunes and closes, Back closes,
  Left switches category (a second column).
- OK today opens the controls (Audio, Subtitles, Favourite). Move those to Down, or to a
  row at the bottom of the panel. Decide when building and update the key map in the
  `PlayerScreen` doc comment and the README.
- Use `FocusMemory`/`restoreFocus` for the list (never `focusRestorer` on lazy lists; see
  `docs/architecture.md`).

**Done when:** a Robolectric test opens the panel, moves down two channels, tunes one, and
the panel closes with the new channel playing.

## 21. New episodes badge `[x]`

**Why:** to notice when a series you're watching gets new episodes.

**Plan:**
- Series details (episodes) are fetched on demand, not during sync. For series in
  `series_progress` (and favourite series), store the known episode count when details are
  loaded. After each sync (and in the nightly sync, item 16), refetch details for those
  series only and compare. Keep the number of requests small; there may be dozens.
- Mark series with new episodes with a "New episodes" badge on their poster, and show a
  "New episodes" row on the home page. Opening the series clears the badge.
- The series list's `lastModifiedEpochSec` can decide which series need refetching.

**Done when:** a series whose episode count grows after a sync shows the badge and the home
row, and opening it clears both.

**Done:** 2026-12-20, "New episodes badge and home row". A new table `series_episode_counts`
(Room v9, MIGRATION_8_9) keeps, for each series being watched or in Favourites, the episode
count when the user last opened it and at the last check. After each successful sync
(including the nightly one), `CatalogRepository.checkNewEpisodes` fetches episodes only for
series whose provider `lastModifiedEpochSec` changed, at most 25 per run. The first check is
a baseline. The rules are in `core:domain` `NewEpisodes`. A series with more episodes gets a
white "NEW" pill on its poster in TV Shows and appears in a "New episodes" row on Home,
below Coming up for you. Opening the series (its details loading) clears both. Tests:
`NewEpisodesTest` in core:domain and app, plus DatabaseMigrationTest at v9.
Still to do: check on the TV how long the after-sync check takes with a real provider, and
whether its `lastModified` actually changes when episodes are added. If it doesn't, every
watched series is fetched on each sync (still capped at 25).

## 22. Guide paging `[x]`

**Done:** 2026-12-20. In the guide grid, Fast-forward/Rewind page the window 2 hours (GuideViewModel.pageAhead/pageBack, PAGE_MS); Rewind stops at now and Play/Pause calls resetToNow. Paging is capped at the guide's ~28 hours ahead. The ruler's first label (and midnight) shows the day when it isn't today: Format.relativeDay gives Tomorrow / Yesterday / "Tue 22 Dec". Going back before now waits for item 1 (catch-up). Tests: GuidePagingTest.

**Why:** in the guide, Left/Right step one programme at a time, which is slow for looking
ahead to tonight.

**Plan:** in the guide grid, **Fast-forward** jumps the time window 2 hours ahead, and
**Rewind** 2 hours back (not before now, unless catch-up from item 1 applies).
**Play/Pause** jumps back to now. The focused channel stays the same. Show the window's day
when it isn't today ("Tomorrow 20:00"). `GuideViewModel` already has the window
(`windowStart`) and the cursor logic.

**Done when:** a Robolectric test pages ahead and back and returns to now with Play.

## 23. Switch between the provider's server URLs `[x]`

**Done:** 2026-12-21. Commit "Switch between the provider's server URLs". `XtreamCredentials` has an optional `fixedAccountId`; `onServer(url)` gives the same account on another URL, keeping its id (so every table and setting keyed by it stays). `CredentialStore` saves the server list (`"servers"`) and the fixed id (`"id"`) in the same encrypted JSON, and reads the old form (one server, no id) unchanged, so no migration step is needed: the id is fixed the first time the user switches. `AccountRepository`: `servers`, `addServer` (checks the address with `player_api.php` using the same login first), `useServer`, `removeServer` (not the one in use), `nextServer`, `timeServers`. Settings → Servers lists them with **Use this one**, **Remove**, **Add server…** (URL keyboard) and **Test all** (answer times). The player's error panel shows **Try another server** when there is more than one: it switches and reopens the channel, or the film or episode at the same point. "Change account" still starts a new account. Tests: ServerSwitchTest (old saved form, switch keeps the id and catalog, stream URLs use the new server, the active one can't be removed, Settings lists them). **Still to do:** the owner adds their other two URLs, and checks they are mirrors (same stream ids). Adding one needs a working address, so this was checked on the TV only up to the panel.

**Why:** the owner's provider gave three server URLs that accept the same username and
password. When one is slow or down, switching should take a couple of presses, without
re-syncing or losing anything.

**What we know (important):** `XtreamCredentials.accountId` is
`"host:port/username"`, and every table and setting is keyed by it. Changing the URL through
"Change account" today creates a **new** account: a full sync, with favourites, resume
points, series progress and learned markers left behind under the old id.

**Plan:**
- Store an account's id separately from its URL. When an account is first saved, its id is
  fixed (the current formula, so existing data keeps working). The account then holds a list
  of server URLs and which one is active. Requests use the active URL, and the id never
  changes. This touches `CredentialStore`/`AccountRepository` (encrypted storage) and
  needs a careful migration of the saved credentials.
- Settings → Account: list the URLs with the active one marked. **Add URL** checks it with
  `player_api.php` before saving. **Use this one** switches. **Remove** removes it. A
  **Test all** button shows each URL's response time.
- In the player's error panel (and after item 2's retries fail), offer **Try another
  server**, which switches to the next URL and retries.
- Check first that the URLs really are mirrors of the same panel: the same stream ids, so
  the cached catalog stays valid. If they aren't, switching needs a sync and this plan
  changes.

**Done when:** switching URL keeps favourites, Continue watching and the catalog without a
sync, and playback uses the new URL. Unit-test the credential migration.

## 24. Pause screen `[x]`

**Done:** 2026-12-20. After PAUSE_SCREEN_AFTER_MS (5 min) with playWhenReady false (new PlayerUiState.playWhenReady, from onPlayWhenReadyChanged) and no error, PlayerScreen shows PauseScreen: the picture dimmed to 80 % black with a 1.5 s fade-in, "Paused", the title, the time left (not on live), the clock (updated every 10 s) and "Press ▶ to continue". Any key wakes it and is swallowed, key-up included, so Back doesn't also leave; ▶ wakes it and plays. Every key press restarts the 5-minute timer. Tests: PauseScreenTest (the screen only: test streams never play, so the timer and waking need checking on the TV).

**Why:** a frozen frame for a long time is ugly and harder on the screen.

**Plan:** after 5 minutes paused (movies and episodes; live too if paused), dim the picture
and show the title, the episode, the time left ("47 min left"), the clock and "Press ▶ to
continue". Any key wakes it. Fade in slowly.

**Done when:** pausing for 5 minutes shows the screen, and any key brings back the normal
paused player.

## 25. Programme details in the live player `[x]`

**Done:** 2026-12-20. OK on live shows the controls; the first button is now ⓘ More info (Audio moved second). It opens ProgrammeInfoPanel at the bottom: channel, now title, time range, progress bar, time left, description (5 lines), then Next with its time and 2 lines of description. Back or OK closes it; Up/Down still zap and the panel follows the new channel. Data is the player's existing nowNext (it already carries descriptions). Decision: a button in the controls, not Down, since Down zaps on live. Tests: PlayerLiveTest.moreInfo_showsTheProgrammeDescription.

**Why:** the channel banner shows only the titles of what's on now and next.

**Plan:** add **More info** to the live controls (or Down while the banner is showing). It
opens a panel with the full description, times and progress of the programme on now, and
the next one. The data comes from `EpgRepository`, as in the guide's `InfoPanel`. Back
closes it.

**Done when:** the panel shows the guide's description for the current programme.

## 26. Trakt sync `[ ]`

**Why:** track watched movies and episodes with Trakt (trakt.tv), a free service many TV apps
use. It brings in history from other apps, makes watched ticks (item 8) and Continue
watching smarter, and keeps history if the app is reinstalled.

**Privacy:** this sends the owner's viewing history to Trakt. The owner agreed to the idea;
confirm again before sending anything, and make it opt-in in Settings.

**Plan:**
- Sign in with Trakt's device-code flow (show a code, enter it on a phone). That needs a
  Trakt API app (client id and secret). Ask the owner to create one, and keep the secret
  out of the repo, like the signing key.
- Matching: IPTV titles need mapping to Trakt items. Use TMDB/IMDb ids when the provider
  supplies them (`get_vod_info`/`get_series_info` often include `tmdb_id`), else a title
  and year search. Keep unmatched items local.
- Scrobble start, pause and stop for movies and episodes. Optionally import watched history
  and Trakt progress into watched ticks and Continue watching.
- Per profile (item 10): each profile connects its own Trakt account, or none.

**Open questions:** whether to import Trakt progress for things watched elsewhere into
Continue watching (it only helps if the provider has the same title).

**Done when:** watching a movie to the end marks it watched on Trakt, and an episode watched
elsewhere shows as watched in JBOS.

**Decisions (owner, 21 December 2026):**
- **Both directions:** send what's watched in JBOS to Trakt, and read Trakt back in (watched
  ticks, and things part-watched in other apps go into Continue watching when the provider has
  the title).
- **One Trakt account per profile, Household included.** Household's account records only what
  is really watched on Household (watching together), with its own Continue watching, so its
  Trakt recommendations learn shared taste.
- **Personal watches are not copied into Household's account.** Copying would make its
  recommendations suggest what *either* person likes, would hide films one person saw alone
  (Trakt leaves watched titles out of recommendations), and would mean writing fake history.
- **Recommendations:** a "Recommended for you" row on Home from each person's Trakt
  recommendations, keeping only titles the provider has and nobody has watched.
- **Household gets "For both of you"** (Trakt has no joint recommendations), a blend of the
  following, keeping only titles the provider has and Household hasn't watched:
  1. Titles on more than one person's recommendation list, first.
  2. Household's own Trakt recommendations.
  3. Trakt's related titles for things everyone rated 👍.
  4. Titles one person rated 👍 that the others haven't seen, with a note ("Sam loved this").
- **👍 / 👎 ratings**, sent to the watching profile's Trakt (Household's on Household). They
  improve recommendations and feed point 3 above. Skipping means "not now", never 👎.
  - **Films:** the prompt shows after leaving the player (Back), never over the picture, when
    the film is nearly done: the last 10 minutes or past 90%, whichever comes first. The owner
    usually stops at the credits, so finishing isn't required. (JBOS's own rule; adjustable.)
  - **Shows:** no prompt after each episode. A 👍 / 👎 button on the series page rates the whole
    show and can be changed any time. One prompt after the last episode of a season, only while
    the show isn't rated yet.
  - **Watched on Trakt** is separate and is Trakt's rule: JBOS reports the real progress when
    playback stops; Trakt marks it watched at 80% or more, and saves it as paused below that.
    Check this against Trakt's current API docs (scrobble) before building.
- **Watching on Household counts for everyone (owner, 21 December 2026):** no "Mark as watched
  for" prompt. What's watched on Household goes to Household's Trakt and to every person's own
  Trakt that is signed in, as they all watched it. Ratings stay with the profile that gives them.
- **Popularity:** sort genres by TMDB's popularity score, saved during the genre lookup that
  already runs (TODO 43), so every film gets one. Trakt's popular lists only cover the top
  few hundred titles; use Trakt's trending list for a "Trending this week" row instead.

**Built on `feature/trakt` (21 December 2026), not yet released:** sign-in per profile,
scrobbling, paused items into Continue watching, removing from Continue watching clears every
paused episode of that show on Trakt (owner agreed: clearing only the last one would let the
next import bring the show back), watched history both ways (ticks on a show's page, recent
watches move Continue watching on, ticking by hand updates Trakt), 👍 / 👎 (Trakt ratings 8 and
3) with the prompt rules above, "For you" and Household's "For both of you" (all four sources)
as lists and Home rows, and Household watches counting for everyone. Still open: the
production client id, and testing on the TV.

## 27. Sort and filter in Movies and TV Shows `[x]`

**Done:** 2026-12-20. ⇅ Sort button above the poster grid (Up from the top row) cycles Provider order · A–Z · Recently added · Rating · Year; stored per section in SettingsStore (sort_order:<type>:<account>) through CatalogRules.sortOrder, so the existing applyItemRules sorting does the work. Favourites follow the chosen sort; Continue watching does not. Focus stays on the button and the grid scrolls back to the top. Decision: the button sits above the grid, not in the category list, because moving up through categories selects them. Still to do: Hide watched, after item 8. Tests: PosterSortTest.

**Why:** categories show in the provider's order only.

**What we know:** `Sorting.sort(items, SortOrder)` in `core:domain` (`CatalogFilters.kt`)
already sorts by provider order, name (ignoring "The"), newest added, rating and year.
Nothing in the app uses it yet. Check how `PosterBrowserScreen` loads a category: if large
categories are paged from Room, sorting belongs in the DAO query (`ORDER BY`), not in memory.

**Plan:**
- A **Sort** button at the top of the poster grid (or ☰ on a category) cycles or picks
  Provider order · A–Z · Recently added · Rating · Year. Remember it per section (Movies,
  TV Shows) in `SettingsStore`.
- A **Hide watched** toggle once item 8 (watched ticks) exists.
- Keep focus sensible after re-sorting: back to the first item, not lost.

**Done when:** each order sorts correctly (unit-test the DAO ordering or `Sorting`), and the
choice survives a restart.

## 28. Search the TV guide `[x]`

**Done:** 2026-12-20. Search has an "On TV" row: EpgDao.searchTitles (LIKE on title, ignoring ASCII case, on now or within 30 h, soonest first) and CatalogRepository.searchProgrammes. Each airing gets one channel: a favourite if there is one, else the first in a visible category; copies are collapsed. The card shows "● Now, until 21:30" or the day and time, the title and the channel. OK plays it when it's on now; for a later programme it shows a toast with when and where. Not measured on the Stick yet (LIKE, no index). Still to do: OK on a future programme should open the guide at it. Tests: ProgrammeSearchTest.

**Why:** to find a programme ("Arsenal", "F1", a film's title) on any channel in the next day
or so. Search today covers channel, movie and series names only.

**Plan:**
- Add a **Programmes** row to Search: upcoming and on-now programmes whose title (and maybe
  description) matches, with channel, day and time. OK on one that's on now plays the
  channel. OK on a future one opens the guide at it, and can offer a reminder later (idea 7
  in Ideas).
- Query `epg_programmes` by title within the stored window, limited to visible channels
  plus favourites. Add a normalized-title column or index if a LIKE query is too slow on the
  Stick (about 10,000 programmes today; measure first).

**Done when:** searching a programme title lists its airings, and OK on a current one plays
it. Write a DAO/repository test with the seeded guide.

## 29. "Coming up for you" on the home page `[x]`

**Why:** to see at a glance when your teams or shows are on, without searching.

**Plan:**
- Settings → **Things I follow**: add and remove keywords (e.g. "Arsenal", "Formula 1").
  Adding one could also be offered from a guide search result (item 28).
- The home page gets a "Coming up for you" row: matching programmes in the next 24 hours,
  soonest first, live ones first with a "Live" badge. OK plays if it's on now, otherwise it
  opens the guide at it. Hidden when there are none.
- Reuse item 28's search. Keywords are stored per profile once item 10 exists.

**Done when:** a keyword matching a programme in the seeded guide shows it on the home page.

**Done:** 2026-12-20, "Coming up for you on the home page". Settings → **Things I follow**
adds and removes keywords. They are stored per account and matched without regard to case.
Home shows a "Coming up for you" row below Live now with matching programmes in the next 24
hours: on now first, marked "● Now", then soonest first, with each airing listed once.
The row is checked again every five minutes and after each guide import, and is hidden when
nothing matches. OK on a programme that's on now plays its channel. On a later one it shows
a toast saying when and on which channel, as Search does. The programme card is now shared
with Search (`ui/common/ProgrammeCard.kt`). Tests: `ComingUpTest` in core:data (ordering)
and in app (the row, OK and unfollowing).
Still to do: opening the guide at a later programme (the guide has no way in at a given
channel and time yet), a "Follow" button on Search results, and per-profile keywords once
item 10 exists.

## 30. Your own channel lists `[x]`

**Done:** 2026-12-20. Commit "Your own channel lists". Room v8 (MIGRATION_7_8): channel_lists (autogenerated listId, accountId, name, sortIndex) and channel_list_items (listId, streamId, sortIndex). Lists are virtual live categories with id "jbos:list:<id>" (Category.channelListId / channelListOf), placed right under ★ Favourites, so the guide shows them and the player's Up/Down zap within them (channelsInCategory). Their channels' guide ids are added to the guide download, like favourites. Guide channel menu (item 42's): Add to list… opens ListPickerDialog (✓ lists holding the channel, OK toggles; a box to make a new list with it); inside a list, ↕ Move (as in Favourites, same keys) and Remove from this list. Settings → Your channel lists: ▲ ▼ to reorder, Rename (dialog), Delete. LibraryRepository: channelLists, create/rename/delete/moveChannelList, setInChannelList, moveInChannelList, listsContaining. GuideViewModel's own ChannelList class was renamed GuideChannels to avoid a clash with the new domain class. Per-profile lists wait for item 10. Tests: ChannelListsTest (repository, guide, player), DatabaseMigrationTest (v1–7 to 8).

**Why:** group channels your way ("Football", "Kids", "News") beyond the single Favourites
list.

**Plan:**
- In the guide, hold OK or ☰ on a channel opens a small menu: ★ Favourites, then
  **Add to list…** (pick or create a list), alongside the reorder option from item 15.
- Lists show as categories at the top of the guide (under ★ Favourites), and work as zap
  lists in the player. Manage them in Settings: rename, delete, reorder.
- Storage: new `channel_lists` and `channel_list_items` tables (Room migration), per
  account, and per profile once item 10 exists. Share the ordering code with item 15.

**Done when:** a channel added to a new list appears in that list in the guide, and Up/Down
in the player zap within the list.

## 31. Customise the home page `[x]`

**Why:** different households want different rows on the home page.

**Plan:**
- Settings → **Home page**: turn rows on or off and reorder them (Continue watching, On now,
  Recent channels, Coming up for you, Recently added movies, Recently updated TV shows, New
  episodes…).
- **Pin a category as a row:** from a category in Movies or TV Shows, hold OK or ☰ →
  "Show on home page". It appears as a poster row using that category's sort order (item 27).
- Stored in `SettingsStore`, per profile once item 10 exists. `HomeScreen` builds its
  `LazyColumn` from that configuration.

**Done when:** hiding a row and pinning a category both show on the home page and survive a
restart.

**Done:** 2026-12-20, "Customise the home page". `core:domain` `HomeLayout` (HomeRow,
HomeSlot) holds the order, hidden rows and pinned categories. It is stored per account in
`SettingsStore` as "continue,-live,cat:MOVIE:10". Built-in rows added in later versions slot in
after their default neighbour. Settings → **Home page** lists the rows with ▲ ▼ and
Hide/Show (Remove for a pinned category). In Movies or TV Shows, holding OK or ☰ on a
category offers "Show on home page" / "Remove from home page". A pinned category becomes a
poster row (up to 30) in that category's sort order, and OK opens the item's page.
`HomeScreen` builds its rows from the layout. The featured film stays on top, and default
focus is still Continue watching when it's shown. Tests: `HomeLayoutTest` in core:domain and
app. `seededContainer` now resets the layout and followed keywords, which DataStore keeps
between tests.
Still to do: per-profile layouts once item 10 exists.

## 32. Quick resume `[x]`

**Done:** 2026-12-20. Commit "Quick resume: ▶ on the home page". The key is caught at the home page root, so it works wherever focus is.

**Why:** the most common action on the home page is carrying on with what you were watching.

**Plan:** on the home page, the remote's **▶/❚❚** key starts the first Continue watching item
(live channel, movie or episode) straight away, using the same `HomeViewModel.target()` as
OK on its card. It does nothing when Continue watching is empty. A small hint near the row
title: "▶ to resume".

**Done when:** a Robolectric test presses Play on the home page and the first item's route is
played.

## 33. Skip recap `[x]`

**Done:** 2026-12-20. Commit "Skip recap, learned like Skip intro". ShowMarkers gains recapStartMs/recapEndMs, appended to the stored string only when known, so old strings decode and old versions still read the first three fields. EpisodeMarkers.learnSkip replaces learnIntro in the player: an early skip (starts in the first 2 min, 20 s to 2 min long) ending by a known intro's start is the recap; with no recap yet, a later intro-like skip that starts after a recap-shaped known intro moves that intro to the recap. "Skip recap" wins over "Skip intro" where both windows overlap (it shows from 10 s before the recap). The ☰ menu has Recap ends here / Forget recap. Tests: EpisodeMarkersTest (encoding, the three learning cases, mark/forget) and PlayerEpisodeTest (menu). Not tried on the TV yet.

**Why:** many shows open with "Previously on…". It's the same idea as Skip intro, and it's
learned the same way.

**Plan:**
- Extend `ShowMarkers` with a recap window (`recapStartMs`, `recapEndMs`). Keep the
  encoding backward-compatible: append fields, so old strings still decode.
- Learning in `EpisodeMarkers`: a forward skip of 20 s to 2 min that starts in the first
  ~2 minutes, before a known intro, is a recap. Without a known intro, treat the first such
  skip as the intro (as now). A second, later skip that matches the intro rules then makes
  the first one the recap. Unit-test these cases.
- The player shows **Skip recap** like Skip intro (OK skips). The ☰ menu gets
  **Recap ends here** and **Forget recap**.

**Done when:** after skipping a recap and then an intro in one episode, the next episode
offers both at the right times.

## 34. Offline mode `[x]`

**Done:** 2026-12-20. NetworkMonitor (app/net) watches the default network (registerDefaultNetworkCallback, INTERNET capability; fails open, and does not require VALIDATED, because some networks block the system check). JbosNavHost shows OfflineBanner along the bottom of every screen. HomeScreen waits for a connection before refreshIfStale/syncSeriesIfMissing, and HomeViewModel before the account check. PlayerViewModel: an error while offline shows PlaybackErrors.OFFLINE instead of the provider's error, skips the reconnect attempts, and retries by itself when the connection returns. Tests: OfflineModeTest. Still to do: check on the TV with the network really off.

**Why:** when the internet is down, the app today shows separate errors for each stream or
request.

**Plan:**
- Watch connectivity (`ConnectivityManager` network callback; API 25 is fine). When
  offline, show one clear banner at the top ("No internet connection. You can still browse;
  playback will work again when it's back"). Hide it when the connection returns.
- Browsing the downloaded catalog and guide keeps working. Opening a stream while offline
  shows a short "no internet" message instead of a provider error. Skip account checks and
  guide refreshes while offline, and run them when the connection returns.
- When the connection returns during playback, item 2's reconnect should take over.

**Done when:** with the network off, the home page and guide work with the banner showing,
and playback works again once the network returns (check on the TV).

## 35. Refresh the README screenshots `[x]`

**Done:** 2026-12-20. The README table is now 2×2: home page with Continue watching (21_home_continue_watching), TV guide (01_guide_opened), movies grid (03_movies_grid) and the live More info panel (25_live_more_info), copied to docs/screenshots/ under plain names (home, guide, movies, live_more_info). The old images are deleted. Movie detail was left out because, in tests, it shows the "Details unavailable" message (the server is fake). All images show only the tests' fake data.

**Why:** the screenshot table at the top of `README.md` still shows the old Live TV page,
which no longer exists.

**Plan:** the UI tests write screenshots to `android/app/build/screenshots`. Copy the
current ones (home page `20_home`, `21_home_continue_watching`, guide
`01_guide_opened`, movies grid `03_movies_grid`, movie detail `06_movie_detail`)
into `docs/screenshots/`. Delete the ones no longer used, and update the table and its
captions. Check that the images contain only the tests' fake data.

**Done when:** the README shows the current app.

## 36. Fill in missing guide data by matching channel names `[x]`

**Done:** 2026-12-20. Commit "Match channels to the TV guide by name" (8c99e27). `GuideMatcher` (core:domain) plus a `guide_matches` table (database version 3, `MIGRATION_2_3`). Matching runs inside the guide import (no extra download) and re-applies stored links after a sync. The manual picker (plan step 4) moved to item 42. **Still to do:** record before/after coverage on the TV (the log line "Guide: matched N of M channels…").

**Why:** many channels show "No guide information" because the provider doesn't link them to
a guide entry. In the owner's catalog, 49,448 of 57,852 channels (85%) have no
`epg_channel_id` (checked December 2026; many sit in hidden categories, so count the visible
ones first). Better coverage helps the guide, On now, the channel banner, guide search
(item 28) and "Coming up for you" (item 29).

**What we know:**
- `EpgRepository.import` streams the provider's XMLTV feed and keeps programmes only for
  `wantedChannelIds`: the guide ids of visible channels and favourites. Channels without
  an id are never considered.
- `XmltvParser` already reads each feed channel's id, first `display-name` and icon
  (`XmltvChannel`).

**Plan:**
1. During import, also collect the feed's channel list (id, display name). It's small next
   to the programmes.
2. Match visible channels that have no guide id (or an id missing from the feed) by name: a
   pure `core:domain` rule that normalises both sides. Drop country tags ("UK:", "UK |"),
   quality tags (HD/FHD/4K/ᴴᴰ, reusing `QualityDedupe`), "RAW" and punctuation, then
   compare exactly, with a token-based fallback. Match only when exactly one feed channel
   fits; never guess between two.
3. Store matches in a new table (`guide_matches`: account, stream id → guide id, source
   auto/manual; Room migration), and treat them like provider ids when importing and in
   `nowNext`/`programmes`.
4. In the guide, hold OK or ☰ on a channel → **Guide data…** shows the current match, lets the
   user pick another feed channel from a search list, or turn it off. Manual choices always
   win and survive syncs.
5. Log the result: "Guide: matched N of M channels without guide ids".

**Done when:** unit tests cover the name normalisation and the ambiguity rules, and on the TV
noticeably more visible channels show programmes. Record the before and after counts here.

## 37. Faster channel changes `[x]`

**Done:** 2026-12-21. Commit "Faster channel changes". Measured on the TV (JBOS Test, 20 zaps through Sport, "Ready to play after N ms"): before, median 868 ms (664–1974); after, median 715 ms (615–1329), with no rebuffering in either run. Two changes: live TV uses `PlayerViewModel.liveLoadControl()` (starts with 1 s buffered instead of 2.5 s, resumes after a stall at 2 s instead of 5 s; films and episodes keep the defaults), and a single Up/Down now tunes at once. Only presses within 350 ms of the last one are debounced, so a single press no longer waits 350 ms before it starts opening (this isn't in the measured figure, which starts when the stream is opened). The guide's preview player uses the same settings, so previews start sooner and a handed-over preview (item 38) behaves the same. A 3-minute watch with the smaller buffer had no stalls. Not tried: `.m3u8` vs `.ts` start times (Settings → live format).

**Why:** how quickly a channel starts is what makes live TV feel good or sluggish.

**What we know:** the player uses ExoPlayer's default `LoadControl` (no custom buffer
settings in `PlayerViewModel`). By default it waits for a few seconds of buffered video
before starting. The log records each start: "Ready to play after N ms" (`JbosLog`, tag
Player).

**Plan:**
1. Measure first: collect "Ready to play" times for 20 or so channel changes on the TV
   (ask before installing a build).
2. For live TV, use a `DefaultLoadControl` that starts sooner, e.g.
   `bufferForPlaybackMs` ≈ 500–1000 ms, and a moderate rebuffer threshold so a stall
   doesn't restart too eagerly. Keep the defaults for movies and episodes, where a larger
   buffer avoids stutter. The player is built once per screen, so either pick the control
   by `route.kind` or use settings that suit both.
3. Look at other delays on the way: the 350 ms zap debounce in `zap()` (fine for rapid
   presses, but a single press could tune at once), and `.ts` vs `.m3u8` (the Settings
   live format) for start time.
4. Measure again, and record the before and after medians here.

**Done when:** the median channel start time is measurably lower on the TV, with no increase
in rebuffering during normal viewing.

## 38. Live preview in the guide `[x]`

**Done:** 2026-12-20. Commit "Guide preview goes full screen without reopening the stream". The preview stays a guide-owned muted player; pressing OK on the channel it is playing hands that ExoPlayer over through `PreviewHandoff` (in AppContainer, keyed by channel, released if nobody takes it within 10 s). `PlayerViewModel` takes it for a live route, unmutes it, lifts the 720p cap, sets audio focus, wake mode and fit scaling, and its first tune carries on (log: "Carrying on from the guide's preview") instead of reopening. Any other OK still stops the preview first, so there's never two streams. Also fixed: after Back from the player, the guide's preview stayed black (also on main). The preview now draws into a TextureView (`res/layout/live_preview_view.xml`), so it shows at once. Checked on JBOS Test: full screen in under a second with no restart, and the preview comes back after Back. Tests: PreviewHandoffTest. Home's preview still stops and reopens; it could use the same hand-over later. Sound in the preview stays off.

**Why:** to see what's on before committing, like a cable box guide.

**Plan:**
- After focus rests on a guide row for about 1 s, play that channel muted (or with sound,
  decide when building) in a small 16:9 window in the guide's top-right, where the info
  panel's empty space is. Moving on cancels it, and a new rest starts the next one.
- The 2018 Stick can only decode one video at a time. Use **one** player, owned somewhere
  that outlives the guide→player navigation (e.g. a shared app-level holder), so OK hands
  the playing stream over to full screen without restarting. Release it when leaving the
  guide without playing.
- Respect the provider's connection limit: the preview counts as a stream. Never run two at
  once.
- A setting can turn previews off. It depends on item 37 to feel quick.

**Open questions:** sound on or off in the preview. How the hand-over works with
`PlayerViewModel` owning its `ExoPlayer` (that needs a refactor).

**Done when:** resting on a channel previews it within about 2 s, and OK goes full screen
without a visible restart.

## 39. Clear "too many devices" message `[x]`

**Done:** 2026-12-20. Commit "Explain a refused stream when the account's connections are full". When a stream finally fails (after item 2's retries) with HTTP 401/403/429/458/509, a failed connection or an unspecified IO error (PlaybackErrors.mightBeConnectionLimit), the player refreshes the account status (AccountRepository.refreshStatus, passed in as a lambda). If active ≥ max (and max > 0), PlaybackErrors.connectionLimit replaces the error with "Too many devices: Your account is already streaming on another device (1 of 1). Stop it there, then press Retry.", and the channel is not marked as not working (item 14). Settings → Account shows "Streams in use 1 of 2". Tests: ConnectionLimitTest. **Still to do:** reproduce on the TV with a second device (with the owner's OK) and record which HTTP code this provider returns.

**Why:** when the account's connection limit is reached, the provider refuses the stream, and
the app shows a generic error.

**What we know:** `AccountStatus` has `activeConnections` and `maxConnections` (from
`player_api.php`). `PlaybackErrors.describe` turns playback errors into messages.

**Plan:**
- When a stream fails with an HTTP error typical of the limit (often 403, 458, 509 or a
  closed connection; check what this provider actually returns), refresh the account
  status. If active ≥ max, show: "Your account is already streaming on another device
  (1 of 1). Stop it there, then press Retry."
- Settings → Account shows "Streams in use: 1 of 2".
- Make the message decision a pure function and unit-test it.

**Done when:** a refused stream with a full connection count shows the clear message.
Reproduce it on the TV by playing on a second device, with the owner's OK.

## 40. Navigation sounds and polish `[x]`

**Why:** small touches make the app feel finished, like the Fire TV's own menus.

**Plan:**
- Soft click sounds when moving focus and selecting, using the system's sound effects
  (`View.playSoundEffect` / `AudioManager.playSoundEffect`, which respect the device's
  own sound setting), or short bundled sounds. Settings has an on/off switch.
- Smoother transitions between screens (fade or slide in the NavHost), and between the
  home page and sections. Keep animations light; check frame rate on the Stick.
- Keep this cheap: no sound while scrolling fast, and no sounds in the player.

**Done when:** moving around makes subtle sounds (switchable off), and screen changes animate
smoothly on the TV.

**Done:** 2026-12-20, "Navigation sounds and quicker screen fades". `ui/common/NavigationSounds.kt`
has `Modifier.navigationSounds`, which sits on the NavHost. It plays the system effects
(`View.playSoundEffect`: NAVIGATION_UP/DOWN/LEFT/RIGHT, CLICK for OK) on the first press of
a key only, so held keys scroll silently. It never plays in the player, and the effects follow
the TV's own sound setting. Settings → **Navigation sounds** turns it on or off (on by
default, `SettingsStore.navigationSounds`). The NavHost's default 700 ms crossfade is now
180 ms, with no animation into or out of the player. Tests: `NavigationSoundsTest`.
Still to do, on the TV: whether the Fire TV plays the system effects (its sound setting may
mute them, in which case short bundled sounds would be the fallback), whether any screen
already clicks on its own (double sounds), and the frame rate of the fades. Sliding between
rail sections was left out: during a crossfade both sections are on screen and focusable,
which the focus code doesn't expect.

## 41. Match the TV's refresh rate to the content `[x]`

**Done:** 2026-12-21. Commit "Match the TV's refresh rate to the video". Spike: the owner's Stick (Fire TV Stick 4K, Android 7.1.2) outputs 3840×2160 at 59.94 Hz and offers 50, 25, 24 and 23.976 Hz at 4K and 1080p (`dumpsys display`). Live TS streams don't state a frame rate, so the player counts the decoder's frames for 2 s after playback settles and snaps to a standard rate (`FrameRateMatch.measured`); films that state one use it. `FrameRateMatch.pick` chooses a mode at the current resolution whose rate suits the video (25/50 → 50 Hz, 23.976/24 → the same, 30/60 → about 60 Hz), and nothing when the current mode already suits it. `MatchDisplayMode` sets the window's `preferredDisplayModeId` while the player is open and puts it back on leaving. Fire OS honours it with no other setting. On the TV: Sky Sports channels measured 50.0 fps, the TV switched 59.94 → 50 Hz ("Display:" log line), two zaps to other 50 fps channels didn't switch again, and Back returned to 59.94 Hz (mode 3). Settings → Match frame rate (on by default). Tests: FrameRateMatchTest. Not checked: a film at 24 Hz (no film was played in this test).

**Why:** UK broadcasts are 50 frames per second (25 fps for some films and dramas), but the
Fire TV usually outputs 60 Hz. Showing 50 fps on a 60 Hz display causes judder, most visible
on sport and slow camera pans. Switching the display to 50 Hz while such content plays
removes it.

**What we know:**
- The device is Android 7.1 (API 25). `Surface.setFrameRate` and Media3's
  `setVideoChangeFrameRateStrategy` need API 30, so they don't apply. On API 23+, an app can
  request a display mode with `WindowManager.LayoutParams.preferredDisplayModeId`, choosing
  from `Display.getSupportedModes()`. Amazon's developer docs describe this for Fire TV.
  Whether this Stick and Fire OS version honour it, and what the owner's TV supports, must be
  tested on the device first.
- Fire OS also has its own "Match original frame rate" display setting. Check how it
  interacts with an app's request.
- The content's frame rate comes from ExoPlayer's `videoFormat.frameRate` (often missing
  for live TS streams; then estimate from decoder output timestamps, or skip switching).
  `logVideoFormat` in `PlayerViewModel` already reads the format.

**Plan:**
1. Spike on the TV: log `getSupportedModes()`, request a 50 Hz mode at the current
   resolution, and confirm the TV switches (the TV's info banner, or `dumpsys display`).
   Record the findings here.
2. In the player, once the frame rate is known, pick the supported mode with the same
   resolution whose refresh rate is an exact multiple (25/50 → 50 Hz, 24/23.976 → 24 Hz if
   offered, 30/60 → 60 Hz). Request it only when it differs from the current mode. A pure
   function chooses the mode; unit-test it.
3. Restore the original mode when leaving the player. Avoid switching back and forth when
   zapping between channels with the same rate, since each switch blanks the TV for a
   second or two.
4. Settings → Playback: **Match frame rate** on/off (default on if the spike works). Log each
   switch ("Display: 60 Hz → 50 Hz for 50 fps").

**Open questions:** whether to switch for live TV at all, if the frame rate is often unknown
for live streams (measure on real channels). How long the TV takes to switch.

**Done when:** a 50 fps channel plays with the TV at 50 Hz and no judder, leaving the player
returns to the previous mode, and zapping between 50 fps channels doesn't re-switch.

## 42. Pick a channel's guide data by hand `[x]`

**Done:** 2026-12-20. Commit "Pick a channel's guide data by hand". Room v7 (MIGRATION_6_7): new table guide_feed_channels (the feed's channel ids and names, replaced on each guide import) and guide_matches.providerGuideId (the provider's id a manual link replaces). In the guide, hold OK or ☰ on any channel now opens a channel menu (ChannelMenu: ★ Add to / Remove from Favourites, ↕ Move inside Favourites, Guide data…, Cancel) instead of toggling the favourite at once; item 30's "Add to list…" belongs here too. Guide data… (GuideDataDialog) says where the data comes from (provider, matched by name, chosen by hand, none), searches the feed's channels (starting from the channel's cleaned name), and offers No guide data and, for a manual link, Back to automatic. The dialog closes at once with a toast; EpgRepository.setGuideByHand / clearGuideByHand (run in the app scope) write the manual row, set the channel's guide id at once, and start a guide update so the programmes appear. Each import re-applies manual links after a sync (noting a changed provider id). Tests: GuideMatchImportTest (by hand, after a sync, No guide data, undo), GuideDataDialogTest, DatabaseMigrationTest (v1–6 to 7), LibraryFocusTest updated for the menu. **Still to do:** try on the TV with the real feed (how many feed channels, how fast the search is).

**Why:** automatic matching (item 36) only links unambiguous names. Some channels need a
person to choose ("BBC One" when the feed has both "BBC One" and "BBC One HD"), and a wrong
link needs a way to switch off.

**What we know:** links live in `guide_matches` with a `manual` flag. Automatic matching
never overrides a manual row (`EpgRepository.importFeed`). The import collects the feed's
channels (`feedChannels`) but doesn't store them.

**Plan:**
- Store the feed's channel list (id and display name) during import: a small table, or a
  file in the app's cache, refreshed with each guide update.
- In the guide, hold OK or ☰ on a channel → **Guide data…**: shows the current link (the
  provider's own, automatic or manual), a search box over the feed's channels, and **No guide
  data**. Picking writes a manual row and sets the channel's guide id at once. "No guide
  data" is stored as a manual row with an empty guide id that blocks matching.
- Repeat the guide import (or load that channel's programmes) so the result shows straight
  away.

**Done when:** a manually linked channel shows the chosen channel's programmes and keeps
them after a sync and a guide update.

---

## 43. Genre categories instead of the provider's `[~]`

**Partly done (commit "Genre categories"):**
- `Genre` (core:domain) maps words in category names, series genre strings and channel names
  (English plus common translations: Komödie, Krimi, documentaire, infantil…) onto the fixed
  lists in the plan, by a word lookup rather than regexes, so tens of thousands of names stay
  quick.
- The lists show the genres that have something in them, with Favourites, Continue watching
  and channel lists still first; Movies and TV Shows start with "Recently added" (every shown
  title), Live ends with "Other channels". Live genres are in channel-number order and channel
  up/down in the player follows them. Each film or show appears once (`CopyPicker`).
- Only categories the user shows are included, so the category manager, "show only" and the
  format settings still decide what goes in. Search and Home keep working from the shown
  provider categories.
- **Settings → Provider's categories** switches back to the provider's own categories (the
  open question): handy for "24/7" or replay channels.
- Speed on the Stick (debug build, December 2026, English only): live genres 0.8 s, film genres
  0.05 s, series genres about 4 s on first build. Home builds them in the background 3 s after
  it opens, and they are kept until the categories change.

**TMDB film genres (commit "Film genres from TMDB"):** the owner wants genres to follow the
film, not the provider's category. `MovieGenreRepository` looks films in shown categories up on
TMDB (title and year only, newest first, one lookup per set of copies, about 12 a second, up
to 3,000 a run) after startup and after each sync, and stores them in `movie_genres`
(database v11). A film's own genres decide its genre lists; films TMDB doesn't know fall back
to their category's name. The key goes in `android/local.properties` as `tmdb.apiKey=…`.

**Left:** the owner's TMDB key (they have an account). The series index could be stored in Room
after a sync instead of built on first use.

**Why:** the provider's categories are groupings by source and country ("UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ",
"HBO MAX (ADULT SWIM)", "ENGLISH KIDS"), which don't help when exploring. The owner wants
Netflix-style categories for Movies and Series, and Sky-box-style genres for Live TV.

**Decisions (owner, 2026-12-20):**
- The genre categories **replace** the provider's categories in Live, Movies and Series.
  Favourites and the owner's own channel lists (item 30) stay at the top.
- Looking titles up on an outside database is fine: only titles (and years) are sent, never
  account details or viewing history.

**What we know (from a copy of the TV's database, December 2026):**
- 929 live, 380 series categories (and similar for movies). Category names mix country, source,
  quality and format tags.
- `SeriesEntity.genre` is filled for about 49,000 of 51,000 series, as a provider string like
  "Animation / Comedy / Sci-Fi & Fantasy / Action & Adventure", sometimes translated
  ("Animation, Komödie, …", Greek). Movies have no genre in `get_vod_streams`; it is only in
  `get_vod_info`, one request per film, which is too slow for the whole catalogue.
- `get_vod_info` and `get_series_info` often include `tmdb_id`.
- The XMLTV guide has `<category>` elements per programme (not stored yet), which can say what a
  live channel mostly shows.

**Plan:**
1. A `core:domain` rule that maps genre strings (English and the common translations) onto a
   fixed list. Movies/Series, Netflix-like: Action, Comedy, Drama, Thriller, Horror, Sci-Fi &
   Fantasy, Romance, Crime, Documentary, Animation, Kids & Family, Reality, plus "New" and
   "Recently added". An item can be in several genres.
2. Movie genres: TMDB (free, needs an API key; TVmaze covers TV only). Look up by `tmdb_id` when
   the provider gives one, else title + year. Cache results in Room so each title is looked up
   once; fetch in the background after a sync, in small batches. The API key is the owner's
   and stays out of the repo (like the Trakt secret in item 26).
3. Live genres, like a Sky guide: Entertainment, Movies, Sport, News, Kids, Music,
   Documentaries, Lifestyle, Religion, International/Other. Classify each channel from its
   provider category and name (keywords: SPORT, NEWS, KIDS, CINEMA/MOVIES, DOCS, MUSIC…), and
   fall back to the XMLTV `<category>` of its programmes.
4. Hidden countries and formats (category manager, Settings) still decide what goes in.
   Within a genre, order: Live by channel number; Movies/Series by the Sort setting.
5. Check the speed on the Stick: genre membership should be a stored table, not computed
   while scrolling.

**Open questions:** whether to keep a way to reach the provider's own categories (e.g. under
Settings) for things like "24/7" or "Soccer replay" channels that no genre fits. Whether the
category manager still makes sense once its categories aren't shown.

**Done when:** Movies, Series and Live list genre categories with sensible contents, built in
the background without slowing browsing, with tests for the genre mapping.

## 44. JBOS logo missing on the Fire TV home screen `[~]`

**Why:** the JBOS tile on the Fire TV home screen is often blank.

**Tried 2026-12-21 (owner's OK):** clearing the launcher's data over ADB (`pm clear com.amazon.tv.launcher`) and force-stopping it are both refused: Fire OS marks the launcher as a protected package. Reinstalling the release build didn't change the tile either: JBOS (first on the apps row) and JBOS Test (in All apps) both still show the placeholder. A restart alone didn't help before (the owner tried). Still to try: Settings → Applications → Manage installed applications → JBOS → Clear cache, then restart. **Later the same night:** the owner cleared both apps' caches and restarted. Shortly after (once JBOS Test had been reinstalled too), the JBOS tile showed its icon, on the home row and in Your Apps & Channels. JBOS Test's tile was still blank. Those tiles use the app icon (as Kodi's do), not the banner: shrinking the banner to 320×180 (the size every other sideloaded app here uses) changed nothing, so it was dropped. Next time a tile goes blank: clear the app's cache, restart, and give the launcher a few minutes.

**What we know (December 2026):**
- The icons are ordinary mipmaps (`mipmap-*/ic_launcher.png`) with an `android:banner`
  (`drawable-xhdpi/banner.png`). Moving them to `drawable` (commit 2d5e3bd) did not help and was
  reverted (92eae59). Installing with `-i com.android.packageinstaller` didn't help either.
- Restarting the TV didn't bring it back.
- What we saw: the Fire OS launcher (Fire OS 6.7, `com.amazon.tv.launcher`) blanks the tile of
  the app installed or updated most recently, and every `deployRelease` makes JBOS that app.
  Not proven.
- Clearing the launcher's data (`pm clear com.amazon.tv.launcher`) would probably fix it but
  resets the home screen's app order. **Don't do it without the owner's OK.**

**Plan:**
1. Reproduce: note which tiles are blank before and after installing another app (or
   reinstalling JBOS Test). Check `adb logcat` for the launcher's image-loading errors
   (read only; never clear the log).
2. Compare with Amazon's sideloading guidance: banner size (320×180 at xhdpi, full-bleed),
   icon on the `<application>` and the launcher `<activity>`, and the
   `com.amazon.device.*` metadata some Fire OS versions read for tiles.
3. Try fixes one at a time on JBOS Test first (it has its own banner and icon).

**Findings, 2026-12-21:** both tiles are blank now: JBOS (first on the home row) and JBOS Test (last in Your Apps & Channels), shown as the launcher's grid placeholder. So it isn't only the most recently installed app. The APK side looks right: banner 640×360 in `drawable-xhdpi` (320×180 dp) on `<application>`, icons in every mipmap density. AFTVnews traces the known Fire OS bug to the launcher not reading icons from `mipmap` ([article](https://www.aftvnews.com/how-to-fix-missing-or-broken-icons-for-sideloaded-apps-on-amazon-fire-tv/)), but moving the icon to `drawable` was already tried here (2d5e3bd, reverted). Its image-loading lines in logcat are rate-limited away ("chatty … expire"). Each install moves the code path (`…-1` → `…-2`), which a launcher caching by path would lose. Next: with the owner's OK, clear the launcher's data once, see whether both tiles come back, then install JBOS Test again and see whether its tile breaks.

**Done when:** after an update and a restart, the JBOS tile shows its picture.

## 45. Live channel logos look squished `[x]`

**Owner (2026-12-20):** most logos look fine now; leave it as is and revisit only if it becomes a bother.

**Partly done (commit "Logos fill their box, uncropped"):**
- Found on the TV (December 2026): the logos are squashed **in the provider's files**. Most
  come from its image host as square images with wide logos squeezed into them ("V sport
  ULTRAHD", Eleven Sports). JBOS draws them at their own shape, so it can't undo that.
- `ChannelLogo` now fills its box (no 4 dp padding), and the grey panel with initials only
  shows while loading or when there is no logo. Live now on Home shows the last channel's
  logo whole in the middle of the card instead of cropping it.

**Left:** a better logo source. Options: the guide feed's `<icon>` (the XMLTV parser already
reads it, but it isn't stored), or a public logo set matched by channel name. Check with the
owner which channels look worst before choosing.

**Also seen:** in the guide, one channel (Eleven Sports, Favourites) drew two overlapping
programmes at once, so the titles printed over each other. Overlapping guide entries should
be trimmed so each slot shows one programme.

**Why:** channel logos look squashed and out of shape across the app.

**What we know:** logos are drawn by `ChannelLogo` (`ui/components/Cards.kt`) with
`ContentScale.Fit` in small boxes (44×28 dp in the guide, 48×30 on tiles, 72×44 in the player
banner) on a grey panel with 4 dp padding. `Fit` keeps the shape, so the cause still has to
be found: look at real logos from the provider (many are wide, some are square with lots of
padding, some are tiny). Coil may be decoding at the box size. Live now's last channel uses
`LandscapeCard` with the logo as artwork and `ContentScale.Crop`, which cuts it off.

**Plan:**
1. Screenshot the guide, Live now and the player banner on the TV with real logos, and note
   which look wrong.
2. Larger logo boxes where there is room, no grey panel behind transparent logos, `Inside`
   rather than `Fit` for small images, and decode at a sensible size (Coil `size`) so small
   logos aren't blurred. Never crop a logo.
3. A real channel's picture (logo centred on a backdrop) for Live now instead of cropping.

**Done when:** logos keep their proportions everywhere, checked on the TV with the owner.

## 46. Search from Movies and Series `[x]`

**Done:** 2026-12-20. Commit "Search from Movies and Series". A "Search movies" / "Search series" button sits beside Sort at the top of the poster grid (Up from the first row, then Right). It opens `SearchRoute(type)`, a full-screen search limited to that kind (`SearchViewModel(scope)`, `SearchResults.only(scope)`); Back returns to the grid where you were. **Not done:** a search entry in the Live guide (the rail's Search still covers channels and programmes), and the remote's search key. Tests: SectionSearchTest.

**Why:** to search, you have to go back to the rail and move down to Search.

**Plan:** a Search button at the top of the Movies and Series screens (beside Sort) that
opens search limited to that type (only Movies or only Series results), and the remote's
search/microphone key if the Fire TV remote sends one to apps. Back from search returns to
where you were. Live gets the same from the guide (channels and programmes).

**Done when:** from a Movies poster, search is two presses away and shows only movies.

## 47. QWERTY keyboard that opens on OK `[x]`

**Done:** 2026-12-20. Commit "QWERTY keyboard that opens on OK". `ui/components/Keyboard.kt`: `JbosInputField` is a focusable box (label and value) that opens nothing when focused; OK opens JBOS's own keyboard, drawn by a `KeyboardHost` in the same window (the app root has one in `JbosTheme`; the two text dialogs have their own). Rows: numbers, QWERTY letters, `'` (`:` for URLs), Shift (`/` for URLs) z–m `.` ⌫; a #+= page of symbols; Space, Clear and Done (labelled Search/Next where it fits). Focus can't leave the keys; Back closes it; focus returns to the box, then Done's action runs (Search → first result, onboarding → next field). The box keeps text-field semantics (setText, insertTextAtCursor), so tests type into it as before. Used in Search, onboarding, the guide-data dialog and the list/follow name dialog. **Decision:** no system keyboard, so no voice typing. Tests: KeyboardTest.

**Why:** moving onto a text box (Search, onboarding) opens the Fire TV keyboard straight
away, which gets in the way when you're only passing through. The owner would also like a
QWERTY layout; the Fire TV keyboard is alphabetical.

**Decisions (owner, 2026-12-20):** the keyboard opens only when you press OK on the box.
The layout should be QWERTY.

**Plan:**
1. Stop the keyboard opening on focus: the text box takes focus without starting input, and
   OK opens the keyboard. Check onboarding (server, username, password) as well as Search.
2. Apps can't change the Fire TV system keyboard's layout, so build JBOS's own on-screen
   QWERTY keyboard in the redesign's look: letters in QWERTY rows, numbers and symbols on a
   second page, space, delete, clear and done. Search results update beside it as you type.
   Keep the system keyboard (and voice) for the password field, or offer both.
3. Robolectric tests for focus: Down from the box skips the keyboard unless it's open, and
   Back closes it before leaving the screen.

**Done when:** passing over a text box doesn't open anything, OK opens a QWERTY keyboard, and
typing a search works with the D-pad alone.

## 48. One entry per film and per show, everywhere `[x]`

**Done (commit "One entry per film and per show"):**
- `CopyPicker` (core:domain) groups copies by `TitleDedupe.key` and picks one: a hand pick
  (`movie_version_picks`) first, then English or untagged copies, then themes (`MAX -`), then
  other shown languages; then no CAM/TS; then a format the user hasn't hidden (HEVC/4K, SD);
  then a poster; then the first listed. Grouping happens before renaming, so stripped
  prefixes don't hide the language.
- Copies whose own tag is a hidden language (`DE - …`, `GR - …`, `AR-SUBS - …`) are dropped
  from grids, search, Home's recent rows and Versions. English tags (EN, UK, US, GB…) count as
  one language, so "show only UK" doesn't hide `EN - …` copies.
- The country rules now read categories named by country or language word ("GERMANY
  KINDER", "GREECE KIDS", "TURKISH …", "ESPAÑA …", "PT/BR SERIE", "NORSK …"), long dash tags
  (`AR-SUBS - `, `AR-IN-S - `) and judge `AR-SUBS` by its `AR`. These were why Rick and Morty
  showed up with English only: their categories had no tag. "ENGLISH …" stays untagged.
- Movies and TV Shows grids, Search, Favourites and Continue watching show each title once.
  The film page has **Other versions** (only when there is more than one copy in the user's
  languages); the series page has the same, via the new `seriesVersions`.
- Tests: `CopyPickerTest` (groups, tags, Rick and Morty, the pick order) and
  `MovieVersionsTest` (grid pick, search and Series grid with the Rick and Morty copies, the
  button).

**Not done:** the series pick doesn't use episode counts (that needs `get_series_info` per
copy); it uses language, poster and order instead. Films still group within a category in
their grids. Grouping across categories comes with genre categories (item 43).

**Why:** searching "Rick and Morty" shows the same show several times, even with only
English categories shown. Films have the same problem: the owner wants one entry per film,
not a choice of copies.

**What we know (from the TV's database, December 2026):** the provider lists Rick and Morty 9
times: "MAX - Rick and Morty (2013) (US)" (HBO MAX (ADULT SWIM)), "EN - …" (ENGLISH KIDS),
"SC - …" (NORDIC SERIES), "DE - …", "GR - …", "IR - …", "AR-SUBS - …", and "Rick and Morty: The
Anime" twice (MAX and AR-SUBS). Prefixes like `MAX -`, `SC -` and `AR-SUBS -` are probably not
recognised as countries by the category manager or the "only English" setting, so they get
through. `TitleDedupe` already collapses films ("Versions" on the movie page).

**Films today (item 13):** copies are grouped by `TitleDedupe` only **within one provider
category**. Search, Favourites and Continue watching still list every copy, and the film's page
has a Versions row listing every copy in every language.

**Decisions (owner, 2026-12-20):**
- Show each show **once**. Opening it uses the best copy: the most episodes, English audio, and
  the owner's allowed languages. The other copies are offered as **Versions** on the series page.
- Do the same for **films**: one entry per film everywhere (Search, genre categories from item
  43, Home, Favourites, Continue watching), and JBOS picks the copy to play rather than offering
  "loads of options".

**Plan (films):**
1. Group across categories, not just within one, everywhere films are listed (Search included).
   Favourites and Continue watching show the film once, using the copy that was favourited or
   watched.
2. Pick the copy automatically: English audio / allowed languages first, then quality the Stick
   plays well (no CAM/TS copies, 4K/HEVC only if the format settings allow), then one with a
   poster. A copy picked by hand on the film page (`movie_version_picks`) still wins.
3. Keep Versions on the film page but only for copies in allowed languages, behind an
   "Other versions" button rather than a full row. Show nothing when there is only one.

**Plan (series):**
1. Extend `TitleDedupe` to series: normalise the title (strip prefixes, "(US)", year,
   translated suffixes) and group by title + year.
2. Treat `SC`, `MAX`, `AR-SUBS` and similar prefixes correctly in the country rules, so the
   English-only setting hides the foreign copies.
3. Pick the best copy (episode count needs `get_series_info`: fetch lazily when the series is
   opened, and remember it).
4. Apply to search, the Series grid, Home's recently updated row and new-episode badges.

**Done when:** searching "Rick and Morty" shows Rick and Morty and Rick and Morty: The Anime,
once each, with the other copies under Versions; and a film with several copies appears once in
search and its category, and Play starts the English copy without asking. Unit tests for the
grouping and the pick.

## 49. Spot missing episodes `[x]`

**Done (commit "Spot missing episodes"):**
- `TvmazeClient` (core:xtream) searches TVmaze by the show's plain title (`TitleDedupe.plainTitle`:
  "EN - Rick and Morty (2013) (US)" → "Rick and Morty") and picks the show that premiered in
  the title's year, then fetches its episodes. Nothing else is sent.
- `MissingEpisodes` (core:domain) compares the seasons the provider has with the list: specials,
  unaired episodes and seasons that don't fit (numbers past the list's end) are ignored.
- `EpisodeGuideRepository` keeps each show's list for the life of the app. The series page
  shows "5 of 10 episodes here · missing E6–E10", greyed rows for the missing episodes, and a
  button to another copy (up to 3 checked) that has them.
- Tests: `MissingEpisodesTest`, `TvmazeClientTest` (stored responses). Tests never reach TVmaze
  (`AppContainer.episodeLookup` is replaced).

**Not done:** the list isn't stored between runs, and it hasn't been checked on the TV yet with
the Rick and Morty season that showed 5 episodes.

**Why:** one Rick and Morty season showed only 5 episodes, though it has more. The app should
say when a season looks incomplete, and ideally offer another copy that has them.

**Decision (owner, 2026-12-20):** checking against an outside episode list is fine (titles
only are sent).

**Plan:**
1. Episode lists from TVmaze (free, no key; `singlesearch/shows?q=` or the `tmdb_id`/IMDb id
   when the provider gives one, then `/shows/{id}/episodes`). TMDB works too if item 43 adds a
   key. Cache per show.
2. On the series page, compare each season's episode numbers with the outside list. Show
   "5 of 10 episodes" on an incomplete season, and list the missing ones as greyed rows.
3. With item 48's Versions: if another copy of the show has the missing episodes, offer it
   ("Episodes 6–10 are in the EN copy").
4. Ignore episodes not aired yet, and specials (season 0).

**Done when:** an incomplete season says so, with the missing episode numbers, and a complete
one says nothing. Tests with a stored TVmaze response.

## Ideas (not agreed yet)

From the December 2026 reviews. Agreed items were moved above, so the gaps in the numbering
are intentional.

- **6. Sleep timer:** stop playback after 30/60/90 minutes or at the end of the episode.
- **7. Programme reminders:** hold OK on a future programme in the guide to get a reminder
  when it starts, with an option to switch to it.
- ~~**9. PIN lock**~~ `[-]`: dropped. The owner doesn't want PINs.
- **11. Self-update for the release app:** check a download location the owner controls and
  offer "Update available" using Android's install prompt, so updates don't need adb.
- **12. Backup and restore:** export and import favourites, hidden categories and learned
  markers, for a reinstall or a new device.
- **Flaky test:** `FavouriteOrderTest.movies_holdOnAFavourite_movesIt` failed once in a full
  run (focus on "Action" instead of "★ Favourites"): the Movies screen can focus the first
  category before the Favourites category appears. It passed on re-runs. Worth making the
  screen's initial focus wait for favourites, or the test wait for the category.
- **Larger text setting:** a text size option for reading from across the room.

## Done

Built on `feature/favourites-categories` and merged into `main` with the redesign (December 2026), newest first:

- Skip intro and a Next episode pop-up, learned per show (bfd9a0b). Not yet installed on the TV.
- Home page recent rows show each title once (4c09321)
- Home page; the TV guide replaces the Live TV tab; "N min left" (7136746)
- Skipping rework: growing Left/Right skips, Rewind/Fast-forward scanning (e937b87, 933f365)
- Subtitles for movies, episodes and live TV (45ef4ea)
- Fix for the "Release should only be called once" crash (95d3baa)
- TV guide, series, search, duplicate-category controls, favourites, category manager
