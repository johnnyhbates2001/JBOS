# JBOS

A personal TV home app for the **Amazon Fire TV Stick**, controlled entirely with the
remote's D-pad. Phase 1 is a generic **Xtream Codes IPTV player**: you enter your own
provider's server, username and password, and JBOS syncs the live channels and movies and
plays them.

JBOS ships with **no content and no credentials**. Everything comes from the account you enter.

| Home page | TV guide |
|---|---|
| ![Home page with Continue watching](docs/screenshots/home.png) | ![TV guide](docs/screenshots/guide.png) |
| **Movies** | **Live TV: More info** |
| ![Movies poster grid](docs/screenshots/movies.png) | ![Programme details while watching live TV](docs/screenshots/live_more_info.png) |

*(The screenshots come from the automated UI tests and use fake data.)*

## Repository layout

```
android/   The Fire TV app (Kotlin, Jetpack Compose for TV). Built in Phase 1.
server/    Future Raspberry Pi companion server (placeholder).
pwa/       Future web/PWA client (placeholder).
docs/      Architecture notes, Xtream API reference, signing guide, screenshots.
```

Inside `android/`:

| Module | Kind | What it does |
|---|---|---|
| `core:xtream` | Plain Kotlin/JVM | Xtream Codes HTTP client and defensive JSON/XMLTV parsing. Knows nothing about Android. |
| `core:domain` | Plain Kotlin/JVM | App models (Channel, Movie…) and catalog rules (rename, hide, dedupe, sort). |
| `core:data` | Android library | Room database cache, encrypted credential storage, settings, sync. |
| `app` | Android app | All screens (Compose for TV), the player (Media3/ExoPlayer) and wiring. |

More detail is in [docs/architecture.md](docs/architecture.md).

## Features

- **Onboarding.** Enter server URL, username and password. JBOS checks them with the
  provider (`player_api.php`) and shows account status, expiry date and max connections.
- **Sync.** Live, movie and series categories and streams are downloaded into a local
  database, with progress. If a sync fails, the previous catalog is kept. (If only the
  series step fails, Live TV and Movies still update.)
- **Navigation.** A side rail on the left: **Home**, **Live**, **Movies**, **Series**,
  **Search** and **Settings**, with the clock. Moving along the rail switches section
  straight away; Right goes into it. Back inside a section returns to the rail, and Back on
  the rail leaves the app. Dark "glass" look: the focused item turns white or gains a white
  outline, and the focused artwork fades in, blurred, behind the page. Moving and pressing
  OK make soft clicks, like the Fire TV's own menus (never in the player, and silent while a
  button is held). Turn them off in **Settings → Navigation sounds**, or with the TV's own
  sound setting. Screens fade quickly into each other; the player cuts straight in.
- **Home page.** The app opens on Home. At the top is the newest film with **Play** and
  **Details**. Below are rows, each shown only when it has something in it:
  - **Continue watching**: unfinished movies (with "47 min left") and series in progress.
    OK starts playing straight away; for a finished episode it starts the next one. Hold
    OK (or press ☰) to remove an item. **▶** anywhere on the home page resumes the first item.
  - **Live now**: the last channel you watched, with a muted live preview when it is
    focused (if **Settings → Live previews** is on), then your favourite channels with
    what's on and a progress bar. OK tunes in; from a favourite, Up/Down in the player zaps
    through your favourites.
  - **Coming up for you**: programmes in the next day matching the words in **Settings →
    Things I follow** ("Arsenal", "Formula 1"), on now first. OK watches one that's on now,
    and says when and where for a later one.
  - **New episodes**: series you're watching (or have in Favourites) that gained episodes at
    the last sync. Their posters in TV Shows carry a **NEW** pill until you open them.
  - **Recent channels**: the other channels you watched lately, newest first. Hold OK (or
    press ☰) to remove one.
  - **Recently added movies**, **Recently updated TV shows** and **Apps** (the TV's other apps).

  **Settings → Home page** hides, shows and reorders the rows. To add a Movies or TV Shows
  category as a row of its own, hold OK (or press ☰) on the category and pick **Show on home
  page**.

  A banner warns when the subscription ends within 7 days, has expired or isn't active.
- **Live (TV guide).** Categories on the left; channels against a 2-hour timeline on the
  right, with logos. Above the grid, the focused channel shows a muted live preview (when
  Live previews are on) and the programme under the cursor. Up/Down changes channel, Left/Right
  steps through programmes (the timeline slides along), **Fast-forward**/**Rewind** jump
  2 hours ahead or back (the ruler shows the day when it isn't today, e.g. "Tomorrow 00:00"),
  **Play/Pause** comes back to now, and OK plays the channel full screen (if its preview is already playing, it simply carries on full size, with no restart).
  **Catch-up:** on channels whose provider keeps recordings, Left and Rewind go back up to 7 days;
  finished programmes are marked ↺, and OK plays one from its start, with skipping as for films. While watching, **Up/Down** (or CH+/CH−) changes channel within the category,
  **Left** jumps back to the previous channel (press again to return, even across
  categories), and the channel banner shows what's on now and next. **OK** opens a channel
  list over the picture (the category's channels with what's on now; Up/Down, OK to switch,
  Left for other categories, Back to close). **Right** shows the banner and the controls, where
  **More info** shows the full description, times and progress of the programme on now, and
  the next one, and **Stream info** shows resolution, codecs and dropped frames. The guide
  downloads after each sync and when it is more than 12 hours old. Channels the provider
  didn't link to the guide are matched to it by name during each update (only when exactly
  one guide channel fits), so more channels show programmes. It only keeps the channels in the categories you show, plus
  your favourites, from an hour ago to about 30 hours ahead. **Settings → TV guide**
  shows when it last updated and can update it now.
- **Channels that don't work.** A channel that still fails after the player's retries is
  greyed out (✕) in the guide and Live now for a week, or until it plays again, and Up/Down
  skip it while watching. **Settings → Hide channels that don't work** hides them instead.
- **Series.** Poster grid per category, like Movies. A series opens on its seasons and
  episodes. **Continue** picks up the episode you stopped in, or the next one when you
  finished it. The player has a **Next episode** button. Episodes watched to the end get a
  **✓**, each season shows "3 of 10 watched", and holding OK (or ☰) on an episode marks it
  watched or not.
- **Next episode pop-up.** Near the end of an episode a card counts down from 10 s, then
  plays the next one. **OK** plays it now, **Back** keeps watching (it still moves on at the
  end). It appears 45 s before the end until JBOS learns the show's credits: pressing
  Next episode during the credits records their length for that show, and dismissing the
  pop-up while the episode is still going moves it later.
- **Skip intro.** Providers don't mark intros, so JBOS learns them per show: the first time
  you skip an intro with Left/Right (a 30 s to 3 min jump in the first 10 minutes), later
  episodes show **Skip intro** around that point, and OK jumps past it. The ☰ menu can
  set the intro's end by hand (**Intro ends here**) or clear it (**Forget intro**). Series you're watching appear under "Continue watching".
- **Search.** Press OK on the search box to open JBOS's QWERTY keyboard (moving onto a
  box never opens it; Back closes it, **Search** jumps to the results). Matching channels,
  movies and series appear as you type, in one row each. Movies and Series have their own
  **Search movies** / **Search series** button beside Sort. Recent searches are kept. Hidden categories aren't searched.
  An **On TV** row lists guide programmes whose title matches, on now or in the next 30
  hours, with the channel and time. OK on one that's on now plays it; on a later one, it says
  when it starts.
- **Movies.** Poster grid per category, with one poster per film even when the provider lists
  it once per language, country or quality ("IN - …", "IN-CAM - …", "… 4K"). JBOS picks the
  copy: English or untagged first, then other languages you show, never a cinema recording
  (CAM/TS) when there's another, a format you haven't hidden, and one with a poster. Copies
  in languages you hide don't appear at all. The detail screen loads plot, cast and so on
  when opened (if that fails, you can still press Play); **Other versions** lists the other
  copies in your languages. Picking one opens it, and the grid shows that copy from then on.
  Search, Favourites and Continue watching show each film once too.
- **TV Shows.** The same: each show appears once (Rick and Morty, not nine Rick and Mortys),
  with the other copies under **Other versions** on its page.
- **Missing episodes.** A show's page compares each season with TVmaze's episode list (only
  the show's title and year are sent). A season missing aired episodes says "5 of 10 episodes
  here · missing E6–E10", lists the missing ones greyed out, and offers another copy that
  has them ("E6–E10 are in the EN copy"). Specials and episodes not aired yet are ignored.
- **Sort.** Above the poster grid in Movies and TV Shows, **⇅ Sort** cycles Provider order,
  A–Z, Recently added, Rating and Year. Each section remembers its own choice, and it applies
  to Favourites too (Continue watching keeps most recent first).
- **Offline.** Without an internet connection, a red strip along the bottom says so. You
  can still browse the downloaded catalog and guide; the guide update and account check
  wait for the connection, and a stream that stopped for it starts again by itself.
- **Pause screen.** After 5 minutes paused, the picture dims slowly behind the title, the
  time left and the clock. Any key wakes it; ▶ also carries on playing.
- **Player.** If a stream drops, the player reconnects quietly (up to 3 times, showing
  "Reconnecting…") before showing an error. Errors become readable messages with a Retry
  button, so a bad stream never crashes the app. **Menu** (☰) opens audio and subtitles: pick a subtitle track (or
  Off) and a text size; the choice carries over to the next movie or episode. The audio
  language you pick is remembered too, for files with several dubs.
  **⛶ Picture** in the controls cycles Fit / Zoom / Stretch for letterboxed or 4:3
  channels; it is remembered per channel, and once for all movies and episodes.
- **Skipping** (movies and episodes). **Left/Right** skip 10 s; quick repeated presses
  (within 1.5 s) grow to 30 s, 1 min and then 5 min steps, and changing direction starts
  again at 10 s. A bar shows where you'll land; the video jumps once, 1.5 s after the last
  press, which also ends the run. **Rewind/Fast-forward** pause the picture and move a marker at ×10, press
  again for ×30 and ×120; the other key slows down, then reverses. **OK** or **Play**
  jumps there, **Back** cancels.
- **Back** always goes one step back. Focus returns to the channel or movie you came from.
- **Favourites.** Hold OK, or press **Menu** (☰), on a channel in the guide or a movie to
  add or remove it; favourite channels show a ★. In the player, live TV has a ★ button.
  Favourites appear as the first category in the guide and Movies, and favourite channels
  in the home page's Live now row. If you start a channel from Favourites, Up/Down in the player zaps
  through your favourites.
  Favourites stay in the order you add them. Inside Favourites, hold OK (or press ☰) for
  **Move**, then use the arrows and press OK to place it, or **Remove**. The order applies to
  the guide, Live now and zapping.
- **Profiles.** Each person can have their own favourites, channel lists, Continue watching,
  watched ticks, recent channels and recent searches. The chip at the top of the side rail
  shows who is watching: Up from Home, then OK, opens **Who's watching?**. **Household** is
  always there and has everything saved before profiles existed. Add, rename, recolour or
  delete people in **Settings → Profiles** (no PINs). The catalog, hidden categories, the
  guide and picture and subtitle settings are shared. The app opens on the profile used last.
- **Continue watching.** Movies remember where you stopped, from 1 minute in until 95 %
  watched. They appear on the home page and in a "Continue watching" category, with a
  progress bar and the time left. The detail screen offers **Resume** and **Play from
  start**.
- **Genres.** Live TV, Movies and TV Shows list JBOS's own genres instead of the provider's
  categories: Entertainment, Movies, Sport, News, Kids, Music, Documentaries, Lifestyle and
  Religion for live channels (by the channel's name, else its category; in channel-number
  order), and Recently added plus Action & Adventure, Comedy, Drama, Thriller & Mystery,
  Horror, Sci-Fi & Fantasy, Romance, Crime, Documentaries, Animation & Anime, Kids & Family and
  Reality & Talk for films and shows (for shows by their genre). Films go by their own
  genres from TMDB when a TMDB key is set (below), looked up in the background (title and
  year only); until then, and for films TMDB doesn't know, by their category's name. Each
  title appears once. Hidden countries and formats still decide what's included.
  **Settings → Provider's categories** brings the provider's own categories back.
- **TMDB key (optional).** Put your own key in `android/local.properties` (git-ignored) as
  `tmdb.apiKey=…` (a v3 API key or a v4 read token) and rebuild. JBOS then looks films up
  after startup and after each sync, a few thousand per run.
- **Category manager.** **Settings → Categories** hides whole countries (for example every
  `AR|` or `DE - ` category at once, and categories named by country, such as `GERMANY KINDER` or
  `TURKISH SERIES`) or single categories, separately for Live and Movies.
  Hold OK (or press ☰) on a country to **show only that country**: other countries are
  hidden, including ones the provider adds later, while themes (`4K|`, Christmas,
  Tennis…) and untagged categories (NETFLIX, DISNEY+…) stay. **Show all** undoes
  everything. Settings can also remove country tags from names, so `UK| SPORTS ᴴᴰ` shows
  as `SPORTS ᴴᴰ` and `UK: Sky News` as `Sky News`.
- **Duplicate categories.** Many providers repeat categories in other formats
  (`GENERAL ʰᵉᵛᶜ`, `SPORT SD`). **Settings → Categories** can hide all HEVC copies or all
  SD copies at once. Copies are hidden rather than merged, because they often carry
  different channels. Heading rows such as `##### NEWS #####` are hidden by default
  (also a setting). In the category manager, hold OK (or press ☰) on a category to
  **pin** it to the top of the list.

## Building

You need:
- **JDK 17 or newer.** Android Studio's bundled JDK is fine.
- **The Android SDK** with platform 35. The easiest route is to install
  [Android Studio](https://developer.android.com/studio), which installs the SDK for you.

Build the debug APK:

```bash
cd android
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

If Gradle reports `SDK location not found`, create `android/local.properties`, which is
git-ignored, with a line such as `sdk.dir=/home/you/Android/Sdk`. Android Studio
creates this file automatically when you open the `android/` folder.

Run the tests:

```bash
cd android
./gradlew :core:xtream:test :core:domain:test :core:data:testDebugUnitTest :app:testDebugUnitTest
```

- `core:xtream`: API parsing against fake fixture files in `src/test/resources/fixtures/`.
  This covers odd provider responses: numbers as strings, `null`s, objects instead of
  lists, a UTF-8 BOM, and error objects.
- `core:domain`: category and title filtering, deduplication and sorting rules.
- `app`: D-pad UI tests. They run on your computer with
  [Robolectric](https://robolectric.org), which simulates Android, so no device is needed.
  They press real D-pad keys on a simulated 1080p TV and check which element has focus.
  They also save screenshots to `android/app/build/screenshots/`.

The **debug** build installs as "JBOS Test" (`dev.jbos.tv.debug`), with an orange banner
marked TEST so it is easy to tell apart. It keeps its own data and sits next to the
**release** build ("JBOS", `dev.jbos.tv`), so try new versions on it first
(`./gradlew installDebug`) before installing them on the real one. To build a signed release APK, see
[docs/signing.md](docs/signing.md). Without a keystore, `assembleRelease` produces an
unsigned APK, which Android will refuse to install.

Once signing is set up, one command builds the release, installs it on the connected
device and pre-compiles it, so it's smooth from the first launch:

```bash
cd android
adb connect <tv-ip>:5555
./gradlew deployRelease
```

**Version numbers.** `versionCode` is the number of git commits (`git rev-list --count HEAD`),
so every committed build is newer than the last and installs over the top. `versionName`
is set by hand in `app/build.gradle.kts`. **Settings → About** shows both.

## Installing on a Fire TV Stick (sideloading)

"Sideloading" means installing an app that doesn't come from the Amazon Appstore.

### 1. Turn on Developer Options

1. On the Fire TV, open **Settings → My Fire TV → About**.
2. Select your device name (for example, "Fire TV Stick 4K") **seven times**, until it
   says you're a developer. Older Fire OS versions show Developer Options without this step.
3. Go back to **My Fire TV → Developer Options** and turn on:
   - **ADB debugging**, which lets your computer install apps over the network.
   - **Apps from Unknown Sources**, or on newer Fire OS **Install unknown apps**,
     allowed for the app you'll install from. This is needed for the Downloader route.
4. Find the stick's IP address: **Settings → My Fire TV → About → Network**.

### 2a. Install from a computer with ADB

ADB, the Android Debug Bridge, comes with the SDK's **platform-tools**.

```bash
adb connect 192.168.1.50:5555          # use your stick's IP
# The TV shows "Allow USB debugging?" – choose "Always allow from this computer" → OK
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

`-r` means "replace": it updates an installed copy and keeps its data. If `adb connect`
fails, check that the computer and stick are on the same network and ADB debugging is on.
Running `adb kill-server` and then trying again often helps.

### 2b. Install with the Downloader app (no ADB)

1. On the Fire TV, install **Downloader** (by AFTVnews) from the Appstore.
2. Allow Downloader to install apps: **Developer Options → Install unknown apps →
   Downloader → On**.
3. Make the APK reachable by URL. The simplest way is from your computer on the same Wi-Fi:
   ```bash
   cd android/app/build/outputs/apk/debug
   python3 -m http.server 8000
   ```
   You can also attach the APK to a GitHub release and use that link.
4. In Downloader, enter `http://<your-computer-ip>:8000/app-debug.apk`, then choose
   **Install** when it finishes. Afterwards, Downloader can delete the APK file.

### 3. Open it

JBOS appears under **Your Apps & Channels**. On Fire OS you may have to choose **See All**
first. Open it, then hold the Menu button and choose *Move* to put it on the front row.

## Android notes for newcomers

- **Fire TV is Android.** Fire OS 7/8 is Android 9/11. The app targets API 25+
  (Android 7.1), so older sticks work too.
- **The launcher entry.** TVs list apps that declare a `LEANBACK_LAUNCHER` intent
  filter, and they show the 320×180dp `banner` image rather than the icon. Both are in
  `app/src/main/AndroidManifest.xml`. The placeholder art is generated by
  `android/tools/generate_branding.py`.
- **D-pad focus.** On a TV nothing is tapped; one element at a time has *focus*, and the
  arrows move it. Every screen sets a sensible initial focus. Back returns focus to where
  you were. Details are in [docs/architecture.md](docs/architecture.md#focus-model).
- **Credentials.** Your password is encrypted with a key held in the Android Keystore,
  which never leaves the device. It is never written to logs, and nothing is committed to git.
  Backups are disabled (`allowBackup=false`), so the data stays on the stick.
- **Cleartext HTTP.** Many IPTV providers only offer `http://`. Android blocks that by
  default, so `network_security_config.xml` allows it.
- **Logs.** The app logs app start, each sync step with timings, catalog loads, and
  playback events (stream opened, time to ready, rebuffering, video format, errors). Debug
  builds also log each provider API call. Read them while the TV is connected over ADB:
  ```bash
  adb logcat -s JBOS-App JBOS-Sync JBOS-Catalog JBOS-Player JBOS-HTTP
  ```
  Fire OS drops log messages below INFO level, so the app logs at INFO. Logs never
  contain URLs, usernames or passwords: stream URLs carry the credentials, so they are
  never logged, and error messages pass through `JbosLog.redact`.

## Known limitations (Phase 1)

- Tested with automated, simulated-TV tests, and run on one real device: a Fire TV Stick 4K
  (2018, Fire OS on Android 7.1). Please report anything odd about focus or playback.
- On that stick, debug builds drop frames on the first screens after a cold start while
  Compose builds them. Release builds include a Baseline Profile that pre-compiles the
  app (see [docs/architecture.md](docs/architecture.md#startup-performance-baseline-profile)),
  so **use a release build to judge smoothness**.
- Text boxes use JBOS's own QWERTY keyboard (`ui/components/Keyboard.kt`), drawn in the app's
  window, not the Fire TV keyboard, so there is no voice typing.
- One active account at a time. The database is already keyed per account.
- Providers often give several server addresses for the same login. **Settings → Servers** keeps
  them: **Add server…** checks an address before saving it, **Use this one** switches, and **Test all**
  shows how fast each answers. Switching keeps favourites, Continue watching and the catalog, and
  when a stream fails the player offers **Try another server**.
- While something plays, JBOS switches the TV to the video's refresh rate: 50 Hz for UK channels
  (measured from the stream, which doesn't say), 24 Hz for most films. Leaving the player switches back.
  **Settings → Match frame rate** turns it off.
- Live streams default to MPEG-TS (`.ts`). If a provider's live streams fail, switch to
  HLS (`.m3u8`) in **Settings → Live stream format**.
- Code shrinking (R8) is off. The APK is about 16 MB.
- Some providers block unknown players. JBOS identifies itself as `JBOS/<version>`
  (see `AppContainer.USER_AGENT`).

## Roadmap

- **Next:** more category rules (custom regex renames, sort), catch-up TV for channels
  with an archive, a home "OS" layer, and sync with the Pi server and PWA.
- The database and rules engine already have hooks for these; see the architecture doc.
