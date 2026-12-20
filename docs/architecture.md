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

`EpgImporter` (XMLTV → `epg_programmes`) exists already but is not wired into the UI yet.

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
- **Database migrations.** The database now holds data the user can't re-download, so a
  schema change needs a real Room `Migration`. `fallbackToDestructiveMigrationOnDowngrade()`
  only wipes the database when an older APK is installed over a newer one.

## Focus model

Focus is the most important part of a TV UI. These are the rules every screen follows:

1. **Initial focus is explicit.** `InitialFocus(requester)` requests focus one frame after
   the target is laid out. Onboarding focuses the Server URL field, movie detail focuses
   Play, and so on.
2. **Each list remembers its own position.** `Modifier.focusRestorer` is applied to *each*
   `LazyColumn` or grid individually. When focus re-enters a list, it lands on the last
   focused item, or on the selected or first item. **Never put a `focusRestorer` on a
   container that holds *two* lists side by side.** It captures Left/Right and you can't
   move between them; a UI test caught this bug.
3. **Tab bar → content.** Each tab sets `focusProperties { down = contentEntry }`.
   `EntryFocus` is a `FocusRequester` that a screen attaches to its "front door": the
   selected category on Live, the selected category on Movies, or Refresh on Settings. If
   nothing is attached yet (for example, still loading), it falls back to the default
   geometric search.
4. **Back is predictable.** In content, Back moves focus to the tab bar. On the tab bar,
   Back exits the app. In the player, Back is handled in `onPreviewKeyEvent`, so no child
   view can swallow it.
5. **Returning restores focus.** Before navigating to the player or detail screen, Home asks
   its ViewModel to restore focus on return. When the Home screen is *resumed again*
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
| Series | `XtreamClient.series/seriesInfo` + parser exist; add entities, then fill the Series tab. |
| EPG grid | `XmltvParser` + `EpgImporter` + `epg_programmes` table exist. |
| Custom regex renames, dedupe, sort | `SettingsStore.catalogRules` already feeds `CatalogRules` into every list; store more fields there. |
| Multiple accounts | Everything is keyed by `accountId`; add an account picker. |
| Pi server / PWA | `core:xtream` and `core:domain` are pure Kotlin and could be shared via Kotlin Multiplatform, or the server can mirror `docs/xtream-api.md`. |
