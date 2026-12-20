# JBOS architecture

## Layers

```
app (Compose for TV screens, ViewModels, Media3 player, AppContainer DI)
  └── core:data (Room, Keystore-encrypted credentials, DataStore settings, SyncManager)
        ├── core:domain (models + catalog rules; pure Kotlin)
        └── core:xtream (HTTP client + parsers; pure Kotlin)
```

- **`core:xtream`** talks to the provider. It returns its own `Xtream*` types and throws a
  sealed `XtreamException` (InvalidCredentials, Http, Network, Parse, NotFound, InvalidUrl).
  Big lists (tens of thousands of streams) are parsed **as a stream** with
  `Json.decodeToSequence`, so they are never held in memory as one string. Each element
  is parsed leniently: one malformed channel is skipped, not fatal. See
  [xtream-api.md](xtream-api.md) for provider quirks.
- **`core:domain`** is what the UI works with: `Category`, `Channel`, `Movie`,
  `MovieDetails`, `AccountStatus`, plus `CatalogRules`, a configurable pipeline
  (`NameCleaner` regex renames → `CategoryFilter` hide/allow → `QualityDedupe` →
  `Sorting`). `SettingsStore.catalogRules(accountId, type)` builds the rules from the
  user's choices: hidden category ids, hidden groups, "show only" groups, and the optional
  `COUNTRY_PREFIX` rename. `CategoryGroups.groupOf` reads a `XX|` or `XX - ` tag, and puts
  untagged names in Arabic script or with a Nordic language word under `AR` / `NORDIC`.
  `CategoryGroups.isCountry` (ISO 3166 codes plus common IPTV tags) separates countries
  from themes such as `4K|` or `CS| CHRISTMAS`. With "show only", every country outside
  the list is hidden and themes stay; the toggle logic is in `withGroupToggled`.
- **`core:data`** owns persistence. The UI never calls `core:xtream` directly; it goes
  through `AccountRepository` and `CatalogRepository`.
- **`app`** holds the screens. Each screen has a `ViewModel` that exposes Compose state or
  `StateFlow`s.

**Dependency injection is manual.** `AppContainer` is created in `JbosApp` and exposed via
`LocalAppContainer`. With about ten singletons, Hilt/Dagger would add build complexity
and annotation-processing time without real benefit. `jbosViewModel { container -> … }` builds
ViewModels with a factory.

## Credentials

`CredentialStore` stores `{serverUrl, username, password}` as one JSON blob, encrypted with
AES-256-GCM. The key is held in the **Android Keystore** (`KeystoreCipher`). Hardware
keeps that key; the app can use it but never read it. The encrypted blob lives in
DataStore. `XtreamCredentials.toString()` hides the password. The debug HTTP logger
redacts `password=` from URLs, and release builds don't log HTTP at all.

`accountId` = `host:port/username`, lowercased. Every cached row carries it, so a second
account (or switching accounts) needs no schema change.

## Sync and "sync generations"

`SyncManager.sync()` runs in an app-wide scope, so leaving the sync screen doesn't cancel
it. It exposes `StateFlow<SyncState>`. For each content type:

1. Fetch categories, then stream the item list and upsert it in batches of 500. Every row
   is tagged with a new `syncGen` number.
2. Only after **everything** succeeds, delete rows whose `syncGen` is older.

So if the network drops halfway, the old catalog remains complete and usable. Next time,
the half-written new generation is simply overwritten.

Series are the last step and are optional: if the provider fails there, the sync still
succeeds with Live TV and Movies, and the previous series list is kept. Catalogs synced
before series support have no series; Home then fetches them quietly in the background
(`SyncManager.syncSeriesIfMissing()`).

## TV guide (EPG)

`EpgRepository` downloads `xmltv.php` and streams it through `XmltvParser`. Full provider
guides are large (tens of thousands of channels), so it keeps only:

- channels whose guide id belongs to a channel in a **visible** live category, or to a
  favourite channel;
- programmes from an hour ago to about 30 hours ahead.

The kept rows are buffered in memory and swapped in with one transaction (clear, then
insert in chunks of 500), so the guide is never half-written. On the Fire TV Stick with
a real provider that is about 11,000 programmes for 660 channels, in under 30 s.

It refreshes after every successful sync (`SyncManager`'s `onFinished` callback) and
when Home opens if the last download is more than 12 hours old. `nowNext()` drives the
Live rows and the player banner and recomputes every minute. `programmes()` feeds the
Guide grid. Guide ids are queried in chunks of 900 to stay under SQLite's parameter limit.

## User data: favourites, resume points and category choices

- **`LibraryRepository`** owns favourites (`favorites` table) and movie resume points
  (`playback_positions`). Both are keyed by `accountId` and the provider's stream id, and
  sync never touches them. They are read with a JOIN against the current catalog, so
  a channel the provider removes simply drops out of Favourites, and comes back if it
  returns with the same id.
- A position is only kept when it is worth resuming: at least 1 minute in and under 95 %
  watched. The player saves every 15 s while playing, on pause, and when it closes
  (on the app scope, so leaving the screen doesn't cancel the write). Reaching the end
  clears it.
- **Virtual categories.** `CatalogRepository.categories()` puts "★ Favourites" (and, for
  movies, "Continue watching" when it has entries) in front of the provider's categories.
  Their ids start with `jbos:` (`Category.FAVORITES_ID`, `CONTINUE_WATCHING_ID`), and
  `channels()`/`movies()` resolve them. An empty Favourites is never the default
  selection, so a first launch opens on real channels.
- **Category choices** (hidden ids, hidden groups, "remove country tags") live in
  DataStore, per account and content type. `CatalogRepository.allCategories()` returns
  the unfiltered list for the category manager.
- **Series progress.** Episode positions live in `playback_positions` with content type
  `EPISODE`. A `series_progress` row per series remembers the last episode played, which
  drives "Continue watching" for series and the **Continue** button. An episode that
  reached the end moves it on to the next episode.
- **Category rules.** Besides hidden ids and groups, `CatalogRules` carries hidden formats
  (`CategoryFormat.HEVC`/`SD`, detected from names by `CategoryFormats`), pinned category
  ids (moved to the front by `CategoryFilter`) and whether heading rows
  (`SeparatorRows`, such as `##### NEWS #####`) are hidden. All are pure functions in
  `core:domain`, with unit tests.
- **Search** (`CatalogRepository.search`) runs `LIKE` queries on the normalised names
  (prefix and word-start matches first), then drops results from hidden categories and
  heading rows.
- **Database migrations.** The database now holds data the user can't re-download, so a
  schema change needs a real Room `Migration`. `fallbackToDestructiveMigrationOnDowngrade()`
  only wipes the database when an older APK is installed over a newer one. Version 2
  added `series` and `series_progress` (`MIGRATION_1_2`, SQL copied from the exported
  schema). `DatabaseMigrationTest` builds a version 1 database from
  `core/data/schemas/…/1.json` and checks that favourites survive the upgrade.

## Focus model

Focus is the most important part of a TV UI. These are the rules every screen follows:

1. **Initial focus is explicit.** `InitialFocus(requester)` requests focus one frame after
   the target is laid out. Onboarding focuses the Server URL field, movie detail focuses
   Play, and so on.
2. **Each list remembers its own position.** `Modifier.restoreFocus(memory) { fallback }`
   goes on *each* `LazyColumn` or grid, and `Modifier.rememberedFocus(memory, id)` on its
   items (`ui/common/FocusMemory.kt`). When focus re-enters a list, it lands on the last
   focused item, or on the fallback (the selected or first item). The memory is kept in
   saved state, so it survives a trip to the player, and lists that change with the
   category get one memory per category. **Never put it on a container that holds *two*
   lists side by side.** It captures Left/Right and you can't move between them; a UI test
   caught this bug.

   Don't use Compose's `focusRestorer` on lazy lists. In Compose 1.7 it "pins" the item
   focus left from, and if the list then drops that item (category change, favourite
   removed), the pin is released twice and the app crashes with "Release should only be
   called once". This happened on the Fire TV; `FocusRestoreCrashTest` reproduces it.
   (The tab bar still uses `focusRestorer`: it isn't a lazy list, so nothing is pinned.)
3. **Tab bar → content.** Each tab sets `focusProperties { down = contentEntry }`.
   `EntryFocus` is a `FocusRequester` that a screen attaches to its "front door": the
   selected category in the guide or Movies, or the first result in Search. If nothing is
   attached yet (for example, still loading), it falls back to the default geometric
   search. Opening a section from the home page focuses its tab at once, then moves into
   the content through the same entry when it has loaded (within 3 s), unless the user
   has already moved.
4. **Back is predictable.** In a section's content, Back moves focus to the tab bar; on the
   tab bar, Back returns to the home page. On the home page Back does nothing, so the app
   is never closed by accident. In the player, Back is handled in `onPreviewKeyEvent`, so
   no child view can swallow it.
5. **Returning restores focus.** Before navigating to the player or detail screen, a
   section asks its ViewModel to restore focus on return. The home page saves the key of
   the last focused tile or card and focuses it again. When a screen is *resumed again*
   (`repeatOnLifecycle(RESUMED)` increments `resumeCount`), the screen scrolls to the last
   channel or movie and focuses it. If that fails within a few frames, focus falls back
   to the category, then to the tab bar. Nothing is ever left without focus.
6. **Never point a move at nothing.** If Compose finds no target, Android's own View
   focus search takes over and jumps somewhere unexpected, usually the tab bar. So a
   category row sets `focusProperties { right = Cancel }` while its channel list or poster
   grid is loading or empty. Removing a favourite from inside Favourites moves focus to a
   neighbouring row *before* the row disappears.

### Testing focus

`app/src/test` contains Robolectric tests that run on the JVM with a simulated TV
(`w960dp-h540dp-land-television-xhdpi`, which is 1920×1080 at xhdpi). Some notes, as
there are traps:

- Key events are real `android.view.KeyEvent`s with `InputDevice.SOURCE_DPAD`, sent
  through `activity.dispatchKeyEvent`. Compose's `performKeyInput` doesn't mark events as
  D-pad, so focus search ignores them.
- Robolectric's main clock doesn't move by itself. `waitFor` advances both the Looper
  and the Compose clock, so debounces and `delay`s actually fire.
- `performClick` is a touch tap, which TV `Button`s ignore. Use the semantics `OnClick`
  action instead.
- Screenshots are drawn from the `decorView` into a bitmap. `captureToImage` hangs under
  Robolectric.

## Player

`PlayerViewModel` owns an ExoPlayer that uses an OkHttp data source with the app's
User-Agent. Live channel zapping is debounced by 350 ms, so holding Up doesn't start
twenty streams. `BEHIND_LIVE_WINDOW` restarts at the live edge. `PlaybackErrors` maps
Media3 error codes to short, human messages. The player pauses on
`ON_PAUSE` and resumes on `ON_RESUME`.

Stream URLs are built by `StreamUrlBuilder`:
- `/live/{user}/{pass}/{id}.ts|m3u8`
- `/movie/{user}/{pass}/{id}.{ext}`
- `/series/...`

## Startup performance (Baseline Profile)

Android first runs app code in an interpreter and compiles only the parts it sees used
often. On a slow Fire TV Stick, that makes the first screens after install or a cold start
stutter. A **Baseline Profile** lists code to compile ahead of time instead.

- `app/src/main/baseline-prof.txt` is **hand-written** with wildcards. It covers all of
  `dev.jbos.*` and ExoPlayer. AndroidX libraries and Coil ship their own profiles, which
  the build merges in. The usual way to make a profile is a Macrobenchmark generator, but
  that needs Android 9+ with root or Android 13+, which rules out older Fire TV Sticks.
  The app is small enough that compiling all of its code costs little, and the rules
  never go stale.
- `androidx.profileinstaller` writes the profile on first launch, so sideloaded APKs
  benefit without the Play Store. Android then compiles in the background when the device
  is idle. `./gradlew deployRelease` installs the release build and compiles it right
  away: it sends profileinstaller's `INSTALL_PROFILE` broadcast, then runs
  `cmd package compile -f -m speed-profile dev.jbos.tv`.
- **Debug builds never use it.** Android doesn't pre-compile debuggable apps, so measure
  performance on a release build.
- To check the rules still match after a refactor, compare the uncompressed size in the
  header of `app/build/intermediates/binary_art_profile/release/compileReleaseArtProfile/baseline.prof`
  with and without `baseline-prof.txt`. Adding the rules raised it from about 180 KB to 232 KB.

## Hooks for later phases

| Feature | Where it plugs in |
|---|---|
| Catch-up TV | `LiveStreamEntity.hasArchive` is synced; the guide grid could offer past programmes. |
| Custom regex renames, sort | `SettingsStore.catalogRules` already feeds `CatalogRules` into every list; store more fields there. |
| Multiple accounts | Everything is keyed by `accountId`; add an account picker. |
| Pi server / PWA | `core:xtream` and `core:domain` are pure Kotlin and could be shared via Kotlin Multiplatform, or the server can mirror `docs/xtream-api.md`. |
