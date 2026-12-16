
# Changelog

All notable changes to Ephyra will be documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.0.0/).

---

## [Unreleased]
### 📖 Reader — page totals track smart merges in real time (2026-12-16)
- **The page indicator and the seek bar now update as merges happen, not on the next page turn.** Every visible-page mutation in the pager — a smart-merge absorb, a smart-merge reset, a page filter, a two-page-spread split — drives the view model's new `onVisiblePagesChanged()`, which bumps `State.visiblePageEpoch` so the computed `State.totalPages` re-evaluates immediately. Previously the total was recomputed only when a page selection emitted a new State, so while the pre-scan merged pages the count stayed stale until the user turned the page (owner report, 2026-12-16).
- **Changing the stub bounds now applies to the open chapter.** `ReaderPreferences.smartMergeBoundsChanges(mangaId)` observes the per-series keys *and* the default keys they fall back to; `PagerViewer` re-runs the merge pass over the current chapter from a clean slate on every change — loosening merges more, and (because the reset clears the previous pass's output first) tightening actually un-merges. The key shape has a single owner (private Preference accessors), and each absorb post refuses to fold away a page that is no longer merged, so a reset that lands mid-scan cannot make a visible page vanish. The re-scan is silent by owner direction: the updated page count itself is the feedback. Scope note: merges the downloader already baked into downloaded chapter files are physical and are not recomputed; bounds changes apply to the reading path and to future downloads.
- Gates: `SmartMergeLiveTotalsContractTest` (every visible-set mutation drives the totals; the bounds re-scan resets before re-merging; `totalPages` stays computed from visible pages), behavioural tests in `ViewerNavigationTest` (absorb drive, stale-post refusal, bounds re-scan), and a `ReaderViewModelTest` epoch test.

### 🚦 CI — stable releases are gated by tagging plus a strict build, not by polling for greens (2026-12-14)
- **A `v*` tag no longer fails on a "wait for greens" gate that can never be satisfied.** `release.yml`'s `gates` job ran `.github/actions/require-green-checks`, which polled the GitHub check-runs API for the tagged SHA and demanded `Quality Checks`, `Build & Test`, and `Package` be green. Those check runs are produced by `build.yml`, which triggers on `pull_request` and `push` to `main` but never on a `v*` tag — so a freshly pushed tag had zero check runs for its SHA and the gate failed closed on all three ("has no check run"). The `gates` job and the `require-green-checks` composite action are removed; the release `build` job now depends only on `get_tag` and is itself the strict gate: it re-runs the unit suite (`./gradlew testDebugUnitTest --continue`) and verifies the signed artifact (apksigner signature, `versionName` matched against the tag, R8 mapping present) before anything is published. The tree is compile-safe and already gated on `main` by `build.yml`; the tag path is the strict rebuild. `ReleaseGateTest` is updated to hold the new invariant (the build job runs the suite and is not skippable behind another job) instead of the removed verdict read.
### 🎨 Theme — the Ephyra glass theme is the default (on-brand identity) (2026-12-13)
- **The app now opens in the Ephyra brand theme on every device.** The default `appTheme` was `MONET` (dynamic color) on Android 12+ and the generic Material `DEFAULT` otherwise, so the first impression was not the Ephyra identity. It now defaults to `AppTheme.EPHYRA` (glassmorphic electric-indigo → cyan → violet, 20dp cards, 32dp sheets, SemiBold headings); `MONET`, `DEFAULT`, the full palette (Catppuccin, Nord, Lavender, …) and the other branded identities (Nagare, Atolla) remain selectable in the theme picker.

### 🧱 Manga — the manga presentation surface is domain-model-free (P2 UI-model layer) (2026-12-13)
- **Manga UI composables exchange domain-free values, never domain models.** `SourceHealthBanner`/`MangaInfoHeader` take a `SourceHealth` enum (not the domain `SourceStatus`); the chapter list and download indicator take `ChapterDownloadState` (mapped from `Download.State` at the `MangaViewModel`/`UpdatesViewModel` boundary and propagated through `feature:updates`, which shares the indicator); `MangaInfoHeader` takes `MangaUiItem`. The only remaining `ephyra.domain` imports in manga UI are the `LockedField`/`CanonicalId` utility objects (bit constants + pure functions), which are not models. Behavior-preserving (type-level).

### 📖 Reader — a merged stub now repaints in place (combiner) (2026-12-13)
- **An absorbed stub's merge is visible immediately, without navigating away and back.** `PageResource.mergedBitmap` was a plain `@Volatile var` read directly in composition, so the background merge scan's write never invalidated the page. `PageResource` now exposes a Compose-observable `renderVersion` bumped on every payload mutation (both `PagerViewer` merge write sites and the clear paths) and read in the pager and webtoon render paths; the identity-only item key is preserved. Falsifying test `PageResourceRenderVersionTest`.

### 📖 Reader — smart-merge stub bounds are one editable range slider (combiner) (2026-12-13)
- **The per-series stub floor/ceiling are configurable, and the slider actually responds.** The two old sliders wrote the preference but never updated state, so they snapped back and could not be dragged. They are replaced by one `RangeSliderItem` (0–100%, default 0% floor / 35% ceiling; the lower thumb is no minimum until set), backed by a single `SetSmartMergeBounds` event with an optimistic state update. `SmartMergePolicy.DEFAULT_MAX_HEIGHT_FRACTION` 0.30 → 0.35 (exclusive).

### 📖 Reader — speculative prefetch moves onto WorkManager; battery-optimization exemption dropped (combiner) (2026-12-13)
- **The reader's adjacent-chapter prefetch is now a constraint-gated background job, and the app no longer requests `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.** A new `ChapterPrefetchWorker` warms the shared `ChapterCache` (first-N pages, `CONNECTED` + `requiresBatteryNotLow`) via a `ChapterPrefetchScheduler` domain seam and is cancelled on reader close; the manifest permission and its `ManifestPrivilegeTest` declaration are removed, and the settings/onboarding surfaces no longer offer the exemption.
### ⚙️ Settings — library & updates filter dialogs are state-down, event-up (UDF part 2, slice C) (2026-12-13)
- **The library and updates settings dialogs no longer read or write preferences directly.** `LibrarySettingsViewModel` exposes an immutable `LibrarySettingsState` (filters, badges, columns, display mode, per-tracker filters) as a `StateFlow`; `UpdatesSettingsViewModel` exposes an `UpdatesSettingsState`. The dialogs render state and dispatch typed events — the old lambda events (`ToggleFilter(LibraryPreferences::filterX)`) that handed a writable preference accessor to the ViewModel are replaced by sealed `LibraryFilter`/`LibraryBadge`/`UpdatesFilter` enums. `StatsViewModel` was already compliant. Completes the UDF part 2 sweep (slices A, A.2, B, C).
### ⚙️ Settings — in-reader settings sheet is state-down, event-up (UDF part 2, slice A.2) (2026-12-13)
- **The reader's settings sheet no longer exposes writable preferences to its pages.** `ReaderSettingsViewModel` now exposes an immutable `ReaderSettingsState` (38 preferences) as a `StateFlow` plus a `ReaderSettingsEvent` set; `ReadingModePage`, `GeneralPage`, and `ColorFilterPage` render state and dispatch events, and the ViewModel persists every write. The sheet's `ReaderSettingsViewModel` is `remember`ed so its per-preference collectors launch once per sheet (not per recomposition). Per-series reading mode/orientation stay on the existing callbacks (manga state, not preferences). Completes the reader-settings UDF sweep (slice A + A.2).

### ⚙️ Settings — reader settings are state-down, event-up (UDF part 2, slice A) (2026-12-13)
- **The reader settings screen no longer hands writable `Preference` handles to the UI.** `SettingsReaderViewModel` now exposes an immutable `ReaderSettingsState` (all 41 reader preferences) as a `StateFlow` and a `ReaderSettingsEvent` set; the screen renders state and dispatches events, and every write is persisted in the ViewModel. Two additive, state-down item types (`BasicSwitchPreference`, and a generic `BasicListPreference<T>`) carry the value down and the write up without a `PreferenceData`, so the shared `settings-ui` DSL is otherwise untouched. The in-reader `ReaderSettingsViewModel` sheet (its own pages + per-series reading-mode flow) is the remaining slice A.2.

### 🔎 Search — search-result snapshots now flow through state instead of composable accessors (2026-12-13)
- **Global and migrate search render live library snapshots with no composable members on the ViewModel.** The `getManga` `@Composable` accessor on `SearchViewModel` is gone: stored snapshots for the current result set are collected into `State.resultMangaUpdates` (keyed by source id and url) and flow down through state, while the screens resolve display copies via `mangaUpdateKey`. An ArchUnit rule (`ARC-004`) now forbids `@Composable` members on ViewModels.

### 🧪 Testing: manga interactor logic covered by unit tests (2026-12-13)
- **The manga info and track interactors now have direct unit coverage.** `MangaInfoInteractorTest` pins the authority-refresh gate, favorite and fetch-interval persistence results, the Jellyfin push of the stored manga, update-strategy mapping, and scanlator and category delegation. `MangaTrackInteractorTest` pins legacy-gateway binding, auto-track state mirroring, chapter tracking, track listing and refresh, and matcher delegation.


### 📖 Reader — pages no longer rebuild mid-drag when their bitmap merges (2026-12-01)
- **Dragging between pages stays smooth while a page image resolves.** The pager item key
  included the merged-bitmap flag, so the moment a page bitmap finished merging Compose
  treated the page as a brand-new item: its composition was torn down and rebuilt from
  scratch, which could land mid-drag as a blink or a blank page on the page being dragged
  toward (owner report: the slide between pages is not always smooth and should cover all
  pages). Keys are identity-only now (chapter, index); the page composable recomposes in
  place when the bitmap merges, and a structural gate keeps state out of the key.


### 🧭 Navigation — the series return no longer leaves the page frozen under the flying cover (2026-12-01)
- **Back from a series now fades the page while the cover flies to its slot.** The
  shared-cover pair declared the container motion NONE ("the cover carries the
  transition"), so the cover flew to the correct grid position while the rest of the page
  sat static and disappeared all at once when the flight ended (owner report). The pair
  now runs the policy crossfade on the shared-element timeline in both directions:
  shared elements stay, changed content crossfades, moved elements move.


### 🧭 Navigation — the series page's "visit origin" action is back (2026-12-01)
- **The WebView action on a series page renders again.** The screen decided its source was
  online with an identity check against the legacy `HttpSource` type, but the state has
  carried a `SourceGateway` since the SourceGateway migration, so the check was always false
  and the action never rendered on any series page (owner report: the option to visit the
  origin of a series is absent). The decision now goes through the same `asHttpSource()`
  unwrap the screen's other online-only paths use, and a structural gate pins it.

### 🖼️ Covers — a refreshed cover URL can no longer serve a stale bitmap (2026-12-01)
- **Favorite covers now key on the cover URL as well as the revision.** The favorite
  key was `id;lastModified`, so any path that swapped a cover's address without bumping
  `coverLastModified` kept the old cache key, and Coil served the previous bitmap
  straight from the memory cache without the fetcher ever seeing the new address. The
  URL is now part of the key by construction, so a changed address rekeys even where a
  revision bump was missed. Two favorites sharing a cover URL still key apart (the id
  is in the key), and browse entries still share one cached cover per URL.
### 📖 Reader — opening an unread chapter no longer marks it read (2026-12-01)
- **Opening a new unread chapter no longer completes it instantly.** The smart-merge
  pre-scan runs while a chapter is still opening, and every page it absorbed fired an
  unconditional completion check in the pager: when the scan absorbed a chapter's
  trailing stubs, the merged anchor became the effective last visible page and the
  chapter was marked read the moment it was opened, with zero pages seen (owner
  report). The completion check now runs only when the absorbed content landed on the
  page the user is actually viewing.
### 📚 Library — the grid fast-scroll thumb tracks the content again (2026-12-01)
- **The scroll indicator no longer pins to the bottom of its track after any scroll.** The
  grid fast scroller divided the scroll offset by the scrollable range clamped to at most
  1px, so the proportion collapsed to 1 the moment the grid scrolled and the thumb sat at
  the bottom regardless of position (owner report: inaccurate on the Library grid; the
  series page was unaffected because the list scroller's math is separate). The divisor now
  has a 1px floor instead of a 1px ceiling, and the proportion is clamped to the track.
### 🔔 Notifications — the library-refresh notification can be cancelled again (2026-12-01)
- **Tapping Cancel on the library-update notification now actually stops the update.** The
  action called `LibraryUpdateJob.stop`, which cancelled unique work named after a mere tag —
  a chain that is never enqueued — so the call matched nothing, the update kept running, and
  the ongoing progress notification could not be dismissed while it did. Stop now finds the
  RUNNING work by tag and cancels it by id (the pattern `MetadataUpdateJob.stop` already
  uses), which leaves the periodic auto-update schedule intact; the manual run now carries
  the shared tag so it is findable too.
### 🧭 Navigation — the back gesture no longer scales the page mid-swipe (2026-12-01)
- **Swiping back inside the app no longer shrinks the page over the screen behind it.** The
  NavHost registers its own predictive back handler, and because the root handler was composed
  before it, the navigation library's handler won every in-app gesture and played its built-in
  preview: the page scaled down centred with rounded corners as the finger moved — even on a
  quick flick — over the tab content underneath (BrowseSource over Discover, About over More).
  The root handler now composes after the NavHost, so the app owns the gesture: pops render the
  declared crossfade only, and the true root exit keeps the system's own predictive animation.
### 🔁 Migration — heart-migrating to an alternative source now actually migrates (2026-11-30)
- **Picking a duplicate after hearting an alternative source now adds the new manga.** The
  series screen built its migrate dialog with current and target swapped, so the migration
  unfavourited the manga being hearted (never in the library, so a no-op) and re-favourited
  the existing library entry (already favourited, so a no-op): the prompt closed and
  nothing changed. The pair now matches the browse screen's mapping — the duplicate is the
  entry migrated FROM, the hearted manga is the one migrated TO — and a view-model test
  pins the mapping so it cannot silently invert again.
### 🧪 Tests — Robolectric's runtime jar fetch and one more relaxed-mock erasure (2026-11-30)
- **Robolectric's android-all jars now fetch through the mirror Gradle already uses.** The
  settings.gradle block only routes GRADLE's resolution of org.robolectric; Robolectric
  downloads its framework jars again at TEST-RUNTIME through its own HTTP client, straight
  at repo.maven.apache.org, which rate-limits GitHub runner IPs — the same flare that once
  killed the nativeruntime jar now failed twelve :core:data suites at initialization with
  "failed to fetch maven artifact". The shared test convention points the runtime fetcher
  at the Google mirror.
- **The reconciliation test's relaxed preferences mock answered a Set read with Object.**
  A relaxed mock's chained `enabledLanguages()` preference lost its type argument, so
  `defaultValue()` returned `java.lang.Object` and production died casting it to Set. The
  preference is now an explicitly typed mock with real answers, and `isSet() = true` parks
  the first-run sub-language enablement the tests don't exercise.
### 🔁 Migration — a failed migration no longer fails silently (2026-11-30)
- **Mid-flight migration failures are now visible in the log.** The migration use case's
  final catch swallowed every non-cancellation throwable with no log, so any step failure
  (chapter sync, categories, trackers, covers, the final favorite/flag writes) made
  migration quietly do nothing while the progress dialog completed and the screen
  navigated back. The never-throw contract stands; the failure is now an ERROR log naming
  both titles, so a device report names the exact step.
### 🧭 Navigation — back at a tab root returns to Library before exiting (2026-11-30)
- **Back from Updates, History, Browse or More now goes to the Library tab first; back again
  exits.** Exiting straight out of the app from any tab lost the place the gesture was
  supposed to return to (owner report). The walk is deliberately NOT the tab-visit history
  removed on 2026-11-08 — that one ping-ponged between the two most recent tabs because its
  target moved with every press. This walk has a fixed target, so it terminates, and it
  reuses the tab-switch navigate, so each tab's state survives and the arrival renders as
  the peer slide. The structural gate pinning the old exit behaviour was amended to pin the
  new contract and keep the history-walk machinery banned.
### 🧭 Navigation — the system's back preview shrank in-app surfaces (2026-11-30)
- **Back gestures inside the app no longer scale the whole page.** The manifest opts into
  predictive back, but only the series screen registered a gesture handler, so on every other
  screen the gesture fell through to the system's drawn preview: the current surface scaled
  and rounded as if leaving the app while returning to the screen behind it (visible when
  returning from a source's browse results to the global search screen). One root handler
  now commits a plain in-app pop, so the NavHost's crossfade stays the only motion; screens
  that own back (chapter selection, the series page's gesture scale, dialogs) are composed
  deeper and keep dispatcher priority.
### 🧪 Tests — first-execution repairs across the gateway-migration suites (2026-11-30)
- **Migration search and the migration list were silently empty.** Both view models
  filtered migration sources with `sourceManager.get(id) as? CatalogueSource` — always null
  on a gateway — so no migration candidate ever reached either screen. They now unwrap
  through `asCatalogueSource()`.
- **The extension reconciliation test ran under the wrong JUnit generation.** It paired
  Robolectric's JUnit4 runner with JUnit5 annotations: the class reported "no runnable
  methods", and the platform fallback that did run it had no Robolectric instrumentation.
  Converted to the repo's JUnit4 + Robolectric house style.
- **The source reconciler test's mocks had no name answer** (the gateway descriptor reads
  the delegate's name), **the manga-from-source fixture never set `SManga.url`** (lateinit;
  production extensions always set it), and **the browse view model fixture mocked the
  gateway type itself** instead of a real gateway wrapping a mocked delegate, so every
  adapter unwrap returned null and the reset-filters path became a silent no-op. All fixed;
  the reset-filters test now asserts the state value, since resetting an empty filter list
  to the same empty list is deduped by the state flow.
- **DownloadCache held CP1252-mangled UTF-8** in two comment/log strings; recovered to the
  intended em dashes (the encoding gate's first run caught it).
- **The converted reconciliation test itself had to compile.** The JUnit4 conversion left a
  duplicated `RunWith` import and JUnit5's message-last assert order, which JUnit4 reads as
  `(message, condition)` — the asserts now pass the message first.
- **The reconciliation test's Robolectric sandbox sat below the app's floor.** It pinned
  `sdk = [34]`, but the app's minimum is 36, so once the test first actually ran, the
  merged test APK could not even be parsed ("requires newer sdk version #36"). It now pins
  the repo's standard `sdk = [36]` like every other Robolectric test — running the
  manifest's target (37) instead spun up a brand-new sandbox whose framework jar is not
  pre-fetched, which alone pushed the app test task past its 10-minute hung-suite stop.
  Both of the test's waits are bounded now, so a silent init failure fails in seconds
  with a name instead of hanging the suite.
- **The source reconciler test's catalogue mock answered only id and name** — the gateway
  descriptor also reads `supportsLatest` (and more), and the strict mock died on the first
  un-stubbed read. The delegate is relaxed with the identity answers kept explicit.
### 🌐 Webview & share — two more always-null gateway safe-casts (same fallout, 2026-11-30)
- **Opening a source's page in the webview sends the source's headers.** `WebViewActivity`
  safe-cast the gateway to `HttpSource` — always null — so the webview opened without the
  source's own headers, which Cloudflare-challenged and login-walled sites need. It now
  unwraps through `asHttpSource()`, the same fix the webview view model got.
- **The share-recommendation dialog carries a link again.** `MangaViewModel` built the share
  url through the same always-null cast, so the dialog shipped without one. Same adapter
  unwrap.
- **The UI gate bans the safe-cast form.** `SourceGatewayUiContractTest` already failed hard
  casts (they crash) and stub identity checks (dead code); `as? HttpSource` on a gateway is
  equally dead but reads like a null check, so the safe-cast forms join the forbidden
  patterns.
### 🧭 Sources — every source mapped to id -1 and a fake language (SourceGateway migration fallout, 2026-11-30)
- **The Sources tab lists sources again.** The repository mapped gateways onto the domain model
  by parsing the descriptor's stable string id (`legacy:123`) as a number — every legacy source
  collapsed to id `-1` — and put the gateway *kind* in the language field, so every source
  claimed the same fake language no enabled-language set contains, and the language-filtered
  Sources tab came up empty. Legacy identity and language now come from the delegate, the same
  way the sanctioned adapters read them.
- **Online source lists are not empty.** `getOnlineSources()` filtered on the descriptor kind
  `NATIVE`; every shipped source is a `LEGACY_COMPATIBILITY` gateway, so its callers saw no
  online sources at all. A legacy gateway wrapping an `HttpSource` now counts as online.
### 🖼️ Covers — requests left without the source's headers (same fallout)
- **Cover images load again.** `MangaCoverFetcher` (both factories) and `MangaCoverViewModel`
  safe-cast the gateway to `HttpSource` — always null — so cover requests went out through the
  bare OkHttp client without the source's own headers (Referer and friends), which many image
  hosts reject. They now unwrap the legacy delegate. The reader's chapter-URL lookup had the
  same always-null cast and is fixed the same way.
### 🧩 Extensions — updating one extension hid the other pending updates (2026-11-30)
- **Update badges survive a reload.** Every extension reload rescans the disk, and the loader
  cannot know about pending remote updates, so the republished installed list reported
  `hasUpdate = false` for everything. With several updates pending, updating one therefore wiped
  the badges of the rest, and the Extensions screen looked clean until the user backed out and
  re-entered to be offered the next update. `initExtensions` now reconciles the freshly scanned
  extensions against the previous state: a pending-update flag is kept only while the freshly
  loaded version still has a newer available version, so a just-updated extension loses its badge
  and the still-pending ones keep theirs.
### 💥 Browse — hard cast of a SourceGateway crashed the browse screen (SourceGateway migration fallout, 2026-11-30)
- **Browsing or searching within any source no longer crashes.** The browse screen evaluated
  `(source as CatalogueSource).supportsLatest` during composition; since the migration hands out
  `SourceGateway` objects, that cast threw `ClassCastException` on every source browse. The Latest
  chip now asks `asCatalogueSource()`, the WebView action unwraps through `asHttpSource()` (the old
  safe-cast was always null, so the button silently did nothing), and the missing-source branch goes
  through `asStubSource()`, which also makes it reachable again.
- **Stub detection repaired on the manga screens.** `MangaScreen` and `DuplicateMangaDialog`
  checked `source is StubSource` against gateway values, so the info box never showed the
  missing-source state and duplicate suggestions never flagged an uninstalled source. Both now
  unwrap through `asStubSource()`.
### 🌐 WebView — source web views browsed without the source headers (SourceGateway migration fallout, 2026-11-30)
- **Headers restored.** `WebViewViewModel.loadHeaders` cast the `SourceManager` result with
  `as? HttpSource`; since the migration hands out `SourceGateway` objects, the cast was always
  null and every web view opened from a source sent no source headers at all. It now unwraps
  through the sanctioned `asHttpSource()` adapter.
### 🔎 Cover search — silently searched zero sources (SourceGateway migration fallout, 2026-11-30)
- **Cover search finds sources again.** `CoverSearchViewModel` filtered the catalogue with
  `filterIsInstance<HttpSource>()` over a list that no longer contains legacy sources, so it
  always searched nothing and reported no covers. It now filters on the gateway declared
  `SEARCH` capability and searches through the gateway contract.
- **Compilation restored.** The rewrite initially logged failures via the presentation-core
  `name` extension without importing it, which broke `:feature:manga` compilation on main;
  the log now reads the descriptor display name directly.
### 🔀 Migration — source list came up empty (SourceGateway migration fallout, 2026-11-30)
- **Migration source selection shows sources again.** Same dead-filter defect in
  `MigrationConfigViewModel`: the migration config screen offered an empty source list. The
  screen now unwraps online sources through `asHttpSource()`, restoring the previous semantics.
### 🧪 Tests — SourceGateway migration test debt (2026-11-30)
- Seven test fakes still declared the pre-migration `SourceManager` shape (legacy
  `Source`/`CatalogueSource`/`HttpSource` returns), which broke test compilation in
  `:app`, `:feature:browse`, and `:feature:manga`; retyped to the gateway contract, with the
  deep-link test rewritten for the gateway flow.
### 🖼️ Image pipeline — cache-key I/O removal & memory bounds (app health audit P1/P2, 2026-11-13)
- **Cache-key computation no longer touches the filesystem.** `MangaKeyer`/
  `MangaCoverKeyer` ran a synchronous `File.exists()` stat on every key computation —
  including memory-cache lookups served hundreds of times per grid scroll. Keys now
  branch on favorite status (library content by manga identity, browse by URL so
  duplicates share one entry); the custom-cover signal the probe carried is carried by
  `coverLastModified`, which every cover mutation bumps. That closed a latent bug the
  probe had been masking: `MigrateMangaUseCase` copied a custom cover to the migration
  target without bumping the revision, so the stale previous cover kept serving from
  memory cache; migration now bumps it. Disclosed consequence: a favorite series
  without a custom cover re-keys once on upgrade — a one-time re-decode from the
  durable store, never a re-download.
- **The decoded-image memory cache keeps more across a background trip and runs under
  a hard cap.** Background retention rises from 10% to 25% of the cache (the old value
  re-decoded every visible cover on return — the delayed-cover report), and the cache
  is clamped to a 96 MiB hard cap at baseline capture: percent-of-heap sizing under
  `largeHeap` otherwise reaches ~150 MiB on big-heap devices. Both bounds are pinned
  by cap tests (`ImageCacheMemoryPolicyTest`) and a source gate
  (`ImageCacheBoundsGateTest`).
- **Pressure trims can no longer grow the cache.** Below a 32 MiB baseline, the old
  half-with-16-MiB-floor formula *raised* `maxSize` under memory pressure; the trim
  target is now clamped to the baseline. The 16 MiB floor itself is reviewed and kept
  — raising it would neuter the trim on LOW-tier devices whose baseline already sits
  near it.
- **The planned resume-time cover prefetch is recorded, not shipped.** Coil 3.6.3
  validates a cached decode against the request's layout-resolved size at
  `Precision.EXACT` (±1 px), so a data-layer prefetch cannot warm the entries a grid
  will actually read — dead code by construction. Recorded in the audit (P1) with the
  two conditions that would revive it.
### 📚 Reader — next-chapter press feedback (app health audit F1, 2026-11-12)
- **A next-chapter press with no forward chapter now explains itself.** `loadNextChapter()`'s
  silent `?: return` is replaced by a classified event: the view model re-reads the unfiltered
  chapter list at event time and distinguishes the true end of the series ("No further chapters
  in this series") from a chapter hidden by the reader's navigation filters — skip-read,
  duplicate collapse, or downloaded-only ("Next chapter is hidden by reader filters (skip read,
  duplicates, or downloaded-only)"). RDR-002 window semantics are unchanged: the reader stays in
  its navigation universe and explains; it never falls back to the unfiltered list. Feedback
  renders as a toast, the reader's established discrete-result channel (a disclosed deviation
  from the audit's "snackbar" wording).
- **The disabled next/previous controls are visibly disabled.** `ChapterNavigator` no longer pins
  `disabledContainerColor` to the enabled container colour, so Material's default disabled
  treatment (12% onSurface container, 38% content) renders a distinct state; a new source gate
  (`ReaderDisabledControlStateTest`, per the `MotionConsistencyTest` pattern) keeps the pin from
  returning. Covered by four new `ReaderViewModelTest` cases (classification table + no-crash
  wiring).
### 🏛️ Architecture — strict UDF gate (11 ArchUnit rules, 2026-11-11)
- **ViewModels can no longer leak mutability, cross-depend, or touch Compose.** Four new ArchUnit rules in
  `ArchitectureTest.kt` join the seven existing ones: no ViewModel may depend on another concrete ViewModel
  (abstract base classes excluded); no ViewModel may reference the Compose toolkit
  (`androidx.compose.animation`/`foundation`/`material`/`material3` and `androidx.compose.ui` — with a
  documented exemption for `androidx.compose.ui.util`'s allocation-lean `fastAny`/`fastFilter`/`fastMap`
  collection helpers, which are collection utilities, not rendering vocabulary); no public `setX` mutators;
  and no exposed `kotlinx.coroutines.channels.Channel` fields (events cross the boundary as shared flows or
  one-shot functions, never as a mutable pipe anyone can `trySend` into).
- **Browse source display mode is now event-driven UDF.** `BrowseSourceViewModel.displayMode` was a public
  `var` written directly by two screens; it is now a `val` with a private `setDisplayMode` that persists
  through `sourcePreferences.sourceDisplayMode()`, and screens route changes through a new
  `BrowseSourceScreenEvent.SetDisplayMode` event (`getColumnsPreference` returns `Int` instead of
  `GridCells`, keeping the event payload free of Compose types; `0` = `Adaptive(128.dp)` via a file-private
  `browseGridColumns` helper). Covered by a new `SetDisplayMode` event test in `BrowseSourceViewModelTest`.
- **Import hygiene.** `UpcomingViewModel`/`StatsViewModel` switched from Compose `fast*` helpers to stdlib
  equivalents; an unused `fastAny` import removed from `MangaViewModel`.
- **Known remaining UDF debt, documented in the PR body:** `SearchViewModel`'s `@Composable getManga`
  helper (`compose.runtime` is allowed by the gate today — the next step) and settings ViewModels exposing
  `*Preferences` objects read-only.
### 🎞️ Motion — sibling tabs slide again (owner reversal, 2026-11-11)
- **Tab peers slide in bar order.** The 2026-11-09 no-movement lock is reversed for exactly this
  surface by owner decision: sibling bottom-bar tabs slide in bar order — pure translation at the
  policy-owned `TAB_SLIDE_DURATION_MILLIS` (300ms), direction from `MotionPolicy.tabSlideDirection`,
  reduced motion collapses to instant, nested screens keep the fade-through, and every non-peer
  pair keeps the crossfade. `MotionConsistencyTest`'s slide ban is replaced by a scoped
  crossfade-purity assertion plus a directional policy test, and `TabPeerTransitionTest` regains
  its direction tests.
- **Back exits from every tab root; pop transitions slide in bar order.** The owner's
  2026-11-11 second defect report: back from a non-start tab (History, Updates, Browse, More)
  still played the system predictive-back preview and dropped into Library, with the slide
  running backwards on arrival. Root cause: tab switches used
  `popUpTo(start destination)` non-inclusive, so Library sat beneath every other tab and every
  move into it fired as a pop, while the pop slots swapped their `tabIndexOf` arguments before
  asking `MotionPolicy.tabSlideDirection`. All three tab-switch sites now use
  `popUpTo(0) { inclusive = true; saveState = true }` and the pop slots read in bar order.
  Deliberate divergence from Mihon, which keeps a back-to-previous-tab walk at non-start tabs.
  Gated by the amended `TabNavControllerLifetimeTest` and a new `TabPeerTransitionTest` rule
  that forbids the swapped pop-slot adjacency.
- **The reader→manga open path plays the boundary fade** (#341 residue):
  `NavigatorImpl.openMangaScreen` applies the activity boundary fade pair after `startActivity`;
  non-activity callers keep the platform default. On-device feel remains the owner's call
  (A5/B-050).

### 🧭 Navigation — More → About crash (nav registration fails fast, 2026-11-11)
- **More → About no longer crashes; a broken nav graph fails at startup, not at first tap.** Owner crash report: tapping About in More threw
  `IllegalArgumentException: Navigation destination that matches route about cannot be found in the navigation graph ... startDestination={Destination route=home}`
  from `MoreTabScreen` via the root `NavController`. The static registration contract was verified complete route-by-route —
  SettingsFeatureApi registers settings/about and its sub-screens, all 11 FeatureApis checked, no collisions — so the shipped graph is
  correct and no recent change touched the registration path; the crash mechanism requires a registration failure, which MainActivity's
  `forEach { try { featureApi.register(...) } catch { logcat } }` swallowed silently, leaving a half-built graph that crashes on first tap.
  MainActivity now throws `IllegalStateException` naming the failed feature, so a broken graph fails loudly at startup. A new
  `NavGraphRegistrationTest` gates both invariants structurally: every route the app navigates to has a matching `composable(`
  registration, and the registration loop never swallows a failure. Honesty note: if the crash reproduced on a current nightly, a stale
  install is the remaining suspect — a clean reinstall of the next nightly is recommended.

### 📚 Reader — user Retry forces a re-download past the cached entry (page-retrieval error reduction vs Mihon, 2026-11-11)
- **Retry after a decode failure now recovers instead of repeating the failure verbatim.** A page can
  fail *after* its bytes were cached — a source that answered 200 with an HTML error page, or a
  truncated entry written by an older build — and the viewer showed its error view with a Retry
  button. Before this change the retry re-queued the page, the reload found the bad entry still in
  the cache, skipped the download, handed out the identical bytes, and the page failed identically —
  forever, because the recovery ladder only runs for a page that is not `Ready`. The user's Retry was
  a verbatim repeat of a failure they cannot get out of — the reader-side twin of `DEF-023`'s
  "even after retry".
- **Mihon parity, with the counterweight kept:** upstream's `retryPage` passes `force = true` to
  `internalLoadPage`, so a user retry re-downloads past the cache. Ephyra's `retryPage` now enqueues
  `PriorityPage(forceDownload = true)`, the worker carries it into `internalLoadPage`, and the cache
  check becomes `forceDownload || !isImageInCache(...)`. The automatic paths — the preload enqueues
  and the eviction reload — stay unforced: nobody asked them to spend the user's bandwidth
  re-fetching bytes that were never implicated.
- **Gated by `HttpPageLoaderForcedRetryTest`:** the forced retry re-fetches at the source seam (the
  source is counted at the `client` interceptor — the repo's `HttpSource.getImage` is concrete/final,
  so the seam is the open `client` it pipes through) with the URL preserved (a forced retry re-fetches
  bytes, not a new address), and an automatic load of a fully-cached chapter never touches the
  network — without that second assertion, a fix that forced *every* load would pass the first and
  silently double the app's traffic. Honesty: no JDK locally; remote CI is the verification channel;
  no device evidence claimed (A5/B-050).
### 📚 History — expanded series children become keyed top-level lazy items (2026-11-11, PR #358)
- **Expanding a series now lifts its older reads into keyed top-level lazy items instead of nesting them inside the series row.** Follow-up to the #353 stacking pass: with the older reads composed inside the series row's subtree, every expansion re-composed the whole nested column and the expanded children carried no stable identity for lazy-list reuse. `HistoryScreen` now derives the rendered list through a single `withExpandedSeriesChildren` transform — an expanded series contributes its series row followed by its older reads as ordinary `HistoryUiModel.Item`s filed directly after it, never crossing a day header — and the lazy column flattens that list, keying children `history-<id>` with contentType `item`. The Series branch renders only the latest read plus the toggle. `HistoryViewModel` is untouched: expansion state and grouping are unchanged — this is a render-shape change only. Composition and retention drop because an unexpanded series no longer hosts nested item state and each keyed child is reused across recompositions and participates in `animateItemFastScroll` like any other row. Gated by five new `HistoryExpandedChildrenTest` tests (flattening shape, day-header containment, keying, contentType, collapse). Honesty: no JDK locally; remote CI is the verification channel; no device evidence claimed (A5/B-050).
### 🧭 Upstream alignment (plan)
- **Adoption plan for Mihon v0.21.1** added at
  [`doc/UPSTREAM_MIHON_0_21_1_ADOPTION_PLAN.md`](doc/UPSTREAM_MIHON_0_21_1_ADOPTION_PLAN.md). It maps
  each upstream 0.21.1 change (and the open 0.21.0 recap items) to a decision and a workstream. The
  headline: upstream 0.21.1 is the last version to restore Tachiyomi's `.tachibk` backups and to
  support 1.4 extensions. Ephyra already refuses pre-1.6 extensions at load time
  (`ExtensionLoader.SUPPORTED_LIB_VERSIONS = listOf(1.6)`), but still carries the now-unreachable
  1.4/1.5 ABI (RxJava, `fetchImageUrl`/`imageUrlRequest`/`imageUrlParse`). On backups, Ephyra's
  gzip-wrapped `.tachibk` is the **same** container Mihon 0.21.1 writes and reads, so there is no
  interop break today; upstream's replacement format is not yet published, so WS3 is a watch item.
  Planned P0 work: finish the 1.4/1.5 ABI removal, narrow the extension `Injekt` allowlist to
  upstream's set, harden the extension installer's concurrent maps, and survive a WebView renderer
  death. **WS1's ABI removal is a deliberate Ephyra divergence:** upstream `main` still ships the
  `rx.Observable` chain (`fetchImageUrl`/`imageUrlRequest`/`imageUrlParse`), so it is not a mirror of a
  landed upstream change — but the loader refuses anything below 1.6, so no loadable extension can
  reach it. It has since landed; see "Extension API" below.
  Since this plan was written, WS1, WS7 (pager realignment gate), WS8 (locale-safe data
  formatting) and WS10 (obsolete settings) have landed.

### 🧩 Extension API
- **The 1.4/1.5 ABI surface is gone from `source-api` (WS1).** The deprecated RxJava chain that no
  loadable extension can reach — `fetchImageUrl`, `imageUrlRequest`, `imageUrlParse`, the `Observable`
  methods on `Source`/`CatalogueSource`/`HttpSource` and `ParsedHttpSource.imageUrlParse` — was
  removed, together with the `rxjava` dependency (version catalog, `source-api`, `core/common`), the
  `asObservable*` helpers and both `RxCoroutineBridge` files. `HttpSource.getImageUrl` no longer has a
  default: a 1.6 source populates `Page.imageUrl` in `getPageList` or overrides `getImageUrl`, and a
  source that does neither is refused with the diagnostic instead of a fetch of a field that is not an
  address. `SourceCapabilities.customisesImageUrlChain` is now `getImageUrl` alone, and
  `PageImageAddress.of` reads `Page.imageUrl` with no per-builder field selection.
  `HttpSource.getMangaUpdate` became the concrete implementation, so `getMangaDetails`/`getChapterList`
  keep routing an override-only 1.6 source through it. Gated by `SourceApiContractTest` (removed
  members absent from the compiled ABI), `SourceApiBoundaryTest` (no `rx.*`/`Observable` token in
  `source-api/src/main`) and `ExtensionLoaderVersionTest` (`SUPPORTED_LIB_VERSIONS = listOf(1.6)`).

### 🧩 Fixes
- **The library screen no longer crashes on an unrecognised display mode.** A device report surfaced
  `kotlin.NoWhenBranchMatchedException` from
  `ephyra.feature.library.presentation.components.LibraryPagerKt.LibraryPager$lambda$0`
  (`LibraryPager.kt:82`) - the `when (displayMode)` that picks each library page's renderer. Every
  value path in the current tree is provably safe: `LibraryDisplayMode` is a sealed interface whose
  four variants are all matched (and have been in every commit since the pager's creation), its
  `deserialize` maps unknown strings to `default`, and the DataStore-backed preference seeds unset or
  corrupt reads with the default too, so no in-source input can miss a branch. The JVM backend
  nevertheless compiles a sealed `when` without `else` with a defensive fallback throw, and that
  fallback fired on device - the signature of the pager's compiled arms not recognising an instance
  of the same-named hierarchy (the binary-skew case the exception exists for; the skew itself is not
  reproducible from source). The render decision is now total: the `when` names `List` and
  `CompactGrid`/`CoverOnlyGrid` explicitly, and its final arm is an `else` rendering the comfortable
  grid - an unrecognised value degrades to a plain but readable library instead of killing the home
  screen, consistent with the columns gate one branch above, which already treats every non-List
  mode as a grid (the same preference for an imperfect render over a crash as the sort comparator's
  `Random` arm in `LibraryViewModel`). The closed set is pinned by the new `LibraryDisplayModeTest`:
  `values` exposes exactly the four canonical modes (a new variant now fails that test until the
  pager and this entry are consciously updated), `serialize` round-trips every mode, and
  `deserialize` maps corrupt strings to the default - never to nothing.
- **Resuming from another app no longer crashes the reader mid-retry.** The recovery ladder's
  replacement-address fetch — a fresh page list, taken when a page's failure indicted its URL —
  ran unguarded from inside `HttpPageLoader.internalLoadPage`'s `catch` block. Right after the
  app returns from the background, DNS is often not ready again yet, so the image request failed
  with `UnknownHostException` **and so did the replacement fetch** (`Unable to resolve host
  "api.mangadex.org"`), and a throw from a `catch` block escapes the retry loop and its worker
  coroutine (a standalone coroutine with no `CoroutineExceptionHandler`), killing the process —
  `StartupFailureActivity` then presented the crash on the next launch. The fetch now goes
  through `FreshPageAddresses.atOrNull`, the guarded form: a page that cannot get a replacement
  is left address-less and still flagged, and the ladder's own decision still runs — a GIVE_UP
  surfaces the failure that actually stopped the page (the image request, not the replacement
  machinery) and a retry re-asks the source for a fresh list once the network is back.
  `loadPage`'s proactive fetch of the same list was already guarded; the ladder's was the one
  unguarded call site. Guarded by `HttpPageLoaderFreshAddressFailureTest`.
- **Chapters start at the first page again.** The reader addressed content by *item* index — the
  chapter's pages plus a `ChapterTransition.Prev` before them and a `ChapterTransition.Next` after
  them — but derived "start at the beginning" from a fixed offset (`item 1`). That holds only while
  the list is exactly `[Prev, page0, …]`; with a hidden leading page it lands on the second page,
  and before the page list arrives `[Prev, Next]` makes index 1 the *end-of-chapter* card, which is
  how a forward transition could continue straight into the following chapter. Both Compose readers
  now resolve the first displayed page object through `resolveReaderStartIndex` instead. Three
  related leaks are closed: `TargetPage` requests carry their chapter id, so the flow's replayed
  item index can no longer be applied to a different chapter's list (the transition "affecting the
  numbers" when swiping off it); `ChapterTransition` no longer treats `Prev(N, N+1)` and
  `Next(N+1, N)` as equal, which made `items.indexOf` resolve the opposite transition after a
  boundary and broke the equals/hashCode contract; and `ReaderViewModel` only restores a saved page
  index into the chapter that was saved, instead of writing the previous chapter's live progress
  into the next chapter's start position (and clears the page indicator across a chapter boundary so
  a stale "2 / 40" is never shown). Policies and contracts are pinned by
  `ReaderStartPositionTest`, `ChapterStartPolicyTest` and `ChapterTransitionEqualityTest`.
- **Samsung Android 9–11 launch crash guarded** (WS9): `MainActivity.reportFullyDrawn()` now catches
  the `SecurityException` some Samsung builds throw from the platform's fully-drawn broadcast.
  Mirrors upstream `abb126ad`.
- **WebView renderer death no longer kills the app** (WS5): the Compose webview client and the
  Cloudflare interceptor now override `onRenderProcessGone`, log the crash, notify the user and close
  the page; `stopLoading()`/`destroy()` are guarded when the renderer is gone. Mirrors upstream
  `649fc83f`.
- **Extension installs can no longer cancel each other** (WS4): active installs are keyed by package
  name in `ConcurrentHashMap`s and cleaned up by `(key, value)`, so a stale, cancelled or superseded
  install can only remove its own entries. Mirrors upstream `07b9fb69`/`ae749bb4`.
- **“Source not installed” no longer flashes on resume**: `AndroidSourceManager` marked itself
  initialized on the *first* emission of the installed-extension list — the empty list emitted before
  the extension scan finishes — so a screen restored after a process death resolved a placeholder
  stub and rendered it as a missing source. Readiness is now gated on `ExtensionManager.isInitialized`,
  the authoritative extension map is read synchronously at the moment readiness flips, readiness is
  published even if the scan throws, the manager is primed when the app is foregrounded, and the
  browse-source screen stays on its loading state until readiness is known.
- **Locale-safe data formatting** (WS8): chapter-number parsing, `TitleNormalizer`, alternative-title
  dedup, stable-id hex, `dHashToHex`, URL escaping and Kitsu score formatting now pin `Locale.ROOT`,
  so a Turkish or Arabic device locale can no longer change identity keys, dedup results or the ASCII
  of a tracker payload. Guarded by `LocaleIndependenceTest`.
- **Pager realignment locked** (WS7): a structural gate asserts `ComposePagerReader` re-seeks to the
  current item's new index whenever the item list shifts.
- **Obsolete “Custom hardware bitmap threshold” setting retired** (WS10): the preference, its
  advanced-settings row and the option list are removed; the device texture limit is applied directly.- **Source existence and identity have one owner, so an entry stops orphaning the moment a
  URL's spelling changes.** `SRC-011` (`ADR-0012`) closes the mechanism behind `DEF-029`: a new
  `SourceRegistry` is the only reader of the profiled-domains preference, and identity is derived
  once, from the canonical origin (`SourceOriginPolicy`/`SourceIdentityPolicy`) instead of each
  component hashing whatever spelling it happened to see. `DynamicHttpSource`, the Sources list
  and the source map now agree by construction; a spelling change resolves as `SpellingChanged`
  naming the claiming origin instead of an unexplained "source not registered"; health failures
  degrade a registration (`SourceAvailability`) instead of erasing the source from existence; and
  a new ownership gate fails the build if any component opens the preference directly again.

### 🧭 History stacked by series (owner-reported 2026-11-10 — PR #353)
- **The History tab stacks a series' reads behind one row instead of one row per chapter.** The
  tab grouped by day only, so a series with ~100 read chapters cost ~100 scrolled-past rows
  before older activity was reachable. `HistoryViewModel` now groups the repository's
  most-recent-first history by `mangaId`: a group with a single read renders exactly as before
  (a plain row), and a group with several renders its latest read with an expander
  ("N more chapters read") that reveals the older reads in place — repository order is
  most-recent-first, so a group's first member is its latest read and groups are ordered by
  most recent activity. Day headers are derived from each top-level entry's representative read
  (a group's latest read), so a series read across several days is filed under the day of its
  most recent read. Expansion state lives in `State.expandedSeriesIds` (a `PersistentSet`) and
  toggling re-derives the grouped list from the already-collected entries — no repository
  refetch per toggle. Gated by four additive `HistoryViewModelTest` tests (stacking with
  latest first, toggle reveal/collapse, most-recent-activity ordering across interleaved
  series, single-read series stay plain items).

### 🧪 Page-Selection Test Race (owner follow-up 2026-11-10: post-merge main push flake — PR #344)

- **The defect:** PR #343's suite passed all four checks twice on the branch, then main's post-merge push run went red at its Run unit tests step — `compare 57a25a2c...03f0ca5b` reports zero changed files, so the merge tree is byte-identical to the head that passed: a flake, not a merge defect. The racing assertion was `ReaderViewModelTest`'s "page selection records the rendered page identity in state": it read `state.value` immediately after `onEvent(PageSelected)`, while the write it awaited runs in `launchNonCancellable` = `launch(Dispatchers.IO)`. PR runners skip the Build-app step; push runners run `assembleRelease` immediately before the suite, and the extra load flips the race. The nightly workflow correctly refused at its Require-green-checks gate — no artifact was published from a red commit (disclosed on #343: issuecomment-6758335642; root cause and fix: this PR).
- **What landed:** the test awaits the emission (Turbine `awaitItem`) instead of racing the write — deterministic; no production change (`MutableStateFlow.update` is thread-safe, the write itself was correct).
- **The evidence:** a throwaway `diagnose-unit.yml` reproduced the push-like configuration (assembleRelease before the suite) and ran the full unit suite three times: all three runs failed at exactly one testcase — WorkflowRedundancyTest, red only because the throwaway workflow itself was a second suite-invoking workflow (self-inflicted, disclosed) — and the rewritten test passed 3/3. Evidence posted to the PR (issuecomment-6758794012); the workflow was deleted before the gate round, so WorkflowRedundancyTest is green again.
- **Honesty:** no JDK locally; remote CI is the verification channel. Round 1 on the fix branch (7e125294) was red at Build & Test App — the self-inflicted WorkflowRedundancyTest failure just described, disclosed with the diagnose evidence (issuecomment-6758804943); the gate round on the workflow-deletion head (154779c8) was green on all four checks. No red round is merged; every red round is disclosed on the PR and amended into the ledger. No device evidence claimed.

### 📚 Reader Page Payload Handle (R-C: Stage 4 — `ReaderPage` becomes immutable metadata plus a `PageResource` handle; completes `MED-002`, resolves audit F5/F7 — PR #343)

- **The debt (audit F5/F7):** `ReaderPage` was both navigation metadata and a mutable resource
  carrier — a `stream` lambda, `@Volatile cachedBytes`, a decoded-pixel `mergedBitmap`, mutable
  `width`/`height` — so the page object crossed every layer carrying working bytes, and the UI's
  automatic-background decision read a page's raw `cachedBytes` by re-deriving a page from the
  display number. `MED-002` had bounded the bytes; the model shape still made "UI renders immutable
  snapshots" unsatisfiable. Deliberately last of the redesign stages: it touches the loaders,
  smart-merge, the pre-processor and both viewers, and doing it before Stage 3 existed would have
  re-plumbed the same seams twice.
- **What landed:** the payload moves behind a `PageResource` handle
  (`feature/reader/.../model/PageResource.kt`, new) — the stream lambda, cached bytes, measured
  dimensions and the merged bitmap live on the handle. `ReaderPage`'s own vars reduce to navigation
  metadata (`chapter`, `isAbsorbed`, `isBlockedByFilter`, `needsFreshAddress`) and the page keeps
  its identity for its whole life: the handle is created with the page and never replaced. All five
  loaders, the smart-merge pre-processor, both viewers (pager + webtoon) and the render path read
  and write through `.resource` — behaviour-identical rewiring, no decision moved.
  `InsertPage` shares the parent's whole handle instead of copying the stream lambda (strictly more
  correct: the insert renders exactly what the parent renders, including a recorded merge or cached
  bytes). `ReaderChapter.cacheBytes` retains through the chapter's `PageByteStoreOwner` when one
  exists and falls back to the page's handle exactly as before — the store bounds the array and the
  owner's eviction callback clears the handle, so a bounded store and a retained page cannot
  disagree. Boundary disposal (`unref` → `clearLoadedImage`) clears the handle's payload and
  measured dimensions without changing page identity.
- **F7 fix:** the view model records the selected page's identity (`State.currentReaderPage`,
  cleared on chapter reset) alongside the display index, and `ReaderScreen`'s automatic background
  samples the recorded page's rendered surface instead of indexing
  `pages[getOrNull(currentPage)]` — which, with no pages hidden, read the *next* page's bytes.
- **Gates:** `ReaderPageResourceOwnershipTest` (new, six tests: payload reachable only through the
  handle; handle never replaced; insert-page sharing; boundary disposal clears payload not
  identity; hidden flags are navigation metadata; the write-site allow-list), the
  `PageByteWriteSiteTest` allow-list swap `ReaderPage.kt` → `PageResource.kt`, a rewritten
  `ReaderPageTest` for the handle shape, and `ReaderViewModelTest`'s boundary-disposal and
  page-selection-identity tests.
- **Honesty:** no JDK locally; remote CI is the verification channel; every red round disclosed on
  the PR and in the ledger — round 1 spotless red (a blank-line artifact of the chunked 72KB file
  upload, not of the change), test-compile rounds (one test file missed in the sweep still wrote the
  removed `page.stream`; the rewritten `ReaderPageTest` missed a `Page` import), and a unit-test
  round (the new insert-page test never attached its parent to a chapter — a test gap, `InsertPage`
  behaviour unchanged since before this PR; a bare relaxed mock cannot answer the generic `get(): T`
  with a Boolean, so the newly-tested page-progress path needed an explicit `smartCombinePaged` stub
  — a test-environment gap, not a production defect; `WorkflowRedundancyTest` red only on the
  diagnose heads, self-inflicted by the throwaway workflow invoking the suite). All diagnosed via
  throwaway workflows that posted their evidence to the PR and were deleted before the final round;
  all four checks green on the final head `179cb6ea`; never merged red. No device evidence claimed —
  the rendered-surface behaviour is the owner's A5 call.

### 🧭 Component Motion Crossfade Sweep (owner follow-up 2026-11-09: bug-wave item 7 — PR #341's kept-surfaces residue still read as elements flying, fading and zooming into the background, which made the app feel slower rather than faster; directive locked: minimal crossfade, no movement at all)

- **The defect:** PR #341 re-owned the Activity boundary and deliberately kept the component-scale
  motion — the tab slide, the hierarchical shared-axis X, the adaptive pane slide, the calendar
  header's vertical roll, the bottom bar's grow/shrink. Each was defensible in isolation;
  together they were five moving surfaces between the user and a chapter, the exact aesthetic the
  audit rejected, one layer below the boundary.
- **What landed:** every component-scale movement is now a minimal crossfade. Tab peers
  (`HomeScreen`) crossfade between the five roots; peer-ness is a unit-tested boolean
  (`isTabPeerTransition`, new `TabPeerTransitionTest`; `TabSlideDirectionTest` is deleted with the
  slide it pinned). The hierarchical fallback crossfades in both directions: `ContainerMotion`
  loses `SHARED_AXIS`, both `HIERARCHICAL_*_DURATION_MILLIS` constants go (movement was the only
  reason the fallback's timeline was ever asymmetric), and `MotionTokens` loses all four
  `m3SharedAxisX*` renderings, both `m3TabSlide*`, `containerPopEnter`/`containerPopExit` and both
  back-gesture travel fractions. The adaptive detail pane (`ListDetailPaneScaffold`) crossfades in
  both directions; the back gesture previews a drag-proportional dim (`PANE_BACK_GESTURE_FADE`,
  alpha-only `graphicsLayer`) — with the travel gone, a moving preview would promise a transition
  the commit no longer performs. The calendar header fades between months instead of rolling
  (`CalendarHeader`, `movingForward` deleted). The bottom bar fades in/out instead of
  growing/shrinking; `MainActivity`'s pop slots use `containerEnter`/`containerExit`.
- **The gate:** `MotionConsistencyTest` defect 6 — `the hierarchical fallback is the policy
  crossfade and has no slide rendering` fails the build if a slide or shared-axis rendering, a
  `HIERARCHICAL_*` duration constant or a deleted travel fraction returns; the durations-parity
  rule is deleted with the durations it pinned.
- **Disclosed:** the pane's gesture preview changes from a partial travel to a drag-proportional
  dim — the dim hands over to the committed crossfade in one frame. Kept deliberately (the owner's
  call, recorded in the contract): the Library↔Series cover pair, the sheets' predictive-back drag,
  the fade-through for a nested screen reached inside a tab, and interaction-feedback show/hide.
  Reduced motion still collapses all of these to instant state changes.
- **Honesty:** no JDK locally; remote CI is the verification channel. Round 1 was red at
  `spotlessCheck` — a blank line left before the `ContainerMotion` enum's closing brace
  (`SHARED_AXIS`-removal residue) that the check-run annotations do not name; triaged with a
  throwaway diagnose workflow that runs `spotlessApply` and posts the canonical diff to the PR
  (that workflow's own first run had a bash quoting bug — backticks inside double quotes are live
  command substitution — disclosed and fixed before re-run; the workflow was deleted before
  merge). Fixed in one line (`3230c454`); all four checks green on the fix head. Every red round
  is disclosed with a PR comment and a ledger row amendment; no red round is ever merged. No
  device evidence claimed — the crossfade feel is the owner's A5 call.

### 🧭 Activity Boundary Crossfade (owner follow-up 2026-11-09: bug-wave item 2 is "consistent now but still not desirable or elegant" — the platform's answer was the motion the audit rejected; directive: a minimal crossfade with no movement, app-owned on every path)

- **The defect:** PR #339 fixed the one-boundary-three-motions inconsistency by leaving the
  reader/WebView boundary to the platform — every exit path moved the same way, but *what* they
  moved was the Android 14+ predictive cross-activity reveal: a scale-and-slide that reads as
  elements flying and zooming into the background, the exact aesthetic the owner rejected. The
  open path played no preview at all (the system previews out, not in), so the boundary's halves
  were not even one motion pair. A window cannot reveal the activity beneath itself, so the
  system's "peek" at the parent was always a mockup of a screen that was not there.
- **What landed:** `Theme.Tachiyomi.ActivityBoundary` (declared on `ReaderActivity` +
  `WebViewActivity` in the manifest) installs `ActivityBoundaryWindowAnimations`, which points all
  four activity transition slots at the new pure-alpha `activity_boundary_fade_in/out` pair —
  200ms, matching `MotionPolicy.CROSSFADE_DURATION_MILLIS`, fast-out-slow-in (the easing the
  `MotionTokens` crossfades use). New `ActivityBoundaryCrossfadeHost` in presentation-core wraps
  both activities' content: `PredictiveBackProgress` previews the back gesture with a
  drag-proportional dim (max 0.25, resolved to zero on cancellation, skipped under reduced motion)
  and commits through `finish()`, so the *theme's* close crossfade plays instead of the system's
  scale reveal. Both activities provide `LocalMotionPreference` (OS scale + in-app preference
  merged, mirroring `MainActivity`).
- **The gate:** `MotionConsistencyTest`'s boundary rule is rewritten again — `the activity boundary
