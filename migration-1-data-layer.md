# Stage 1 — Data layer modernization

**Depends on:** nothing. **Ships on its own.** **Blocks:** Stage 3 (hard), Stage 2 (soft).

## Goal

Make the data layer side-effect-free and suspend-based, owned by a single injected application
scope. No user-visible change except the defects listed below. Consumers stay exactly as they are —
`MenuViewModel`, `LocationSettingsViewModel`, `SettingsActivity`, `DownloadWorker` — so every change
has a working caller at all times.

## Why this stage runs first

- **`util/AppExecutors.java` is a hard prerequisite for Stage 3.** It is a *Java* class with an
  `@Inject` constructor and `@Singleton` (`AppExecutors.java:36`, `:51`), and it is a constructor
  dependency of `MenuRepository` (`MenuRepository.kt:38`). Metro is a Kotlin compiler plugin and
  cannot see Java `@Inject`, so there is no intermediate state in which Hilt is gone and this file
  still participates in the graph. It dies here.
  (`DateTimeHelper.java` is unaffected — it is only ever called statically, never injected.)
- **Stage 2's presenters consume these APIs.** The Menu presenter's inputs change materially once
  menu fetching stops keying off location visibility. Writing presenters against the current shape
  means writing them twice.
- **Cheapest possible verification.** Everything here is covered by the existing JVM setup — JUnit4,
  MockK, Truth, MockWebServer, `kotlinx-coroutines-test`. No device, no UI, no DI rewrite.
- **Independently valuable.** If Stages 2 and 3 never happen, the defects below are still fixed.

## Defects fixed in this stage

| Defect | Location |
| --- | --- |
| `reloadData()` assigns `mCurrentDate.value` to itself — a `StateFlow` no-op, so the network-reconnect refresh has never worked | `MenuViewModel.kt:153` |
| Reading a property starts a network request, from a detached `CoroutineScope` nobody can cancel | `MenuRepository.kt:43`, `:50`, `:101` |
| Blocking Room calls: `getAllList`, `insertAll`, `updateLocations`, `delete`, `insertFavorites(List)` | `LocationDao.kt`, `FavoriteDao.kt:11` |
| Catalog reconciliation is three separate writes — a failure midway leaves the table half-updated | `MenuRepository.kt:130-134` |
| Blocking Room call on `CoroutineWorker`'s default dispatcher | `DownloadWorker.kt:24` |
| Favorite toggle reads a `StateFlow` snapshot then writes — two fast taps can both insert | `MenuViewModel.kt:157` |
| Hiding a dining court triggers a full re-download of the day | `MenuRepository.kt:56` |
| `runBlocking` in a dead function | `preferences/AppPreferences.kt:60` |

## Work items

### 1. Application scope and dispatchers, replacing `AppExecutors`

New `di/ConcurrencyModule.kt` providing, with qualifier annotations:

- `@Singleton @ApplicationScope CoroutineScope(SupervisorJob() + Dispatchers.Default)` — owns shared
  loads and accepted writes that must outlive a caller.
- `@IoDispatcher CoroutineDispatcher` = `Dispatchers.IO`.

Both come from the module so tests can substitute a `TestScope` / `StandardTestDispatcher`.

Then delete `util/AppExecutors.java` and drop it from `MenuRepository`'s constructor.

### 2. DAO contracts

`LocationDao`:

- `getAll(): LiveData<List<Location>>` → `Flow<List<Location>>`
- `getAllList()`, `insertAll`, both `updateLocations` overloads, `delete` → `suspend`
- add `@Transaction suspend fun reconcileCatalog(locations: List<Location>)` doing the insert-IGNORE
  and delete-missing pair atomically
- add `@Transaction suspend fun updateDisplayOrder(order: List<Location>)`

`FavoriteDao`:

- `insertFavorites(favorites: List<Favorite>)` → `suspend` (the vararg overload already is)

Room schema is unchanged, so no migration and no version bump. Confirm `app/schemas/` is untouched
by the build — if a schema file changes, something was altered that shouldn't have been.

### 3. `MenuRepository`

Delete the `locations` and `visibleLocations` property getters and
`updateLocationsFromNetwork()`. Replace with explicit operations:

| New API | Replaces |
| --- | --- |
| `fun observeLocations(): Flow<List<Location>>` | `val locations` (LiveData + hidden fetch) |
| `fun observeVisibleLocations(): Flow<List<Location>>` | `val visibleLocations` (Flow + hidden fetch) |
| `suspend fun refreshLocations()` | the fetch side effect, now callable and cancellable |
| `fun observeMenus(date: LocalDate): Flow<Resource<DayMenu>>` | `observeVisibleMenus(date)` |
| `suspend fun refreshDay(date: LocalDate)` | `MenuViewModel.reloadData()` |
| `suspend fun setLocationVisibility(location: Location, hidden: Boolean)` | `updateLocations(vararg)` |
| `suspend fun saveLocationOrder(order: List<Location>)` | `updateLocations(List)` |

Sharing and dedup: hold a `Map<LocalDate, SharedFlow<Resource<DayMenu>>>` behind a `Mutex`, each
entry `shareIn(appScope, SharingStarted.WhileSubscribed(5_000), replay = 1)`. Overlapping refreshes
for one date collapse onto a single download. Writes that must not interleave — an order save
against a catalog reconcile — serialize on one `Mutex` held across the transaction.

Preserve exactly, because `MenuRepositoryTest` already asserts all three:

1. cache-first emission, then network
2. `Resource.Error` **only** when nothing was emitted from cache
3. `CancellationException` rethrown, never swallowed

Also preserve the GraphQL ID validation and the "validate the whole response before writing"
property in `refreshLocations` — partial data must never delete saved locations.

### 4. Visibility and order move to the consumer

`observeMenus` fetches against the **full** catalog. Filtering on `isHidden` and sorting by
`displayOrder` happen in the consumer — `MenuViewModel` now, the Menu presenter in Stage 2. This is
what stops a visibility toggle from re-downloading the day.

Accepted trade-off: a day fetch now issues one request per court in the catalog (5) rather than per
*visible* court. `MenuDownloader` already fans out in a `supervisorScope` and treats partial success
as success, so wall-clock latency is unchanged; it simply does more work when a court is hidden.

### 5. `MenuCache` on an injected dispatcher

- Inject `@IoDispatcher`; make `get`/`put` suspend with `withContext(io)`. The repository's blanket
  `.flowOn(Dispatchers.IO)` (`MenuRepository.kt:90`) stops being the thing keeping file I/O off the
  main thread.
- Replace `@Synchronized put` with a `Mutex` — a suspend function cannot safely hold a monitor
  across a suspension point.
- Cache file format and naming (`yyyy-MM-dd.day-menu.json`, Moshi `DayMenu` adapter) are unchanged.
  `MenuCacheTest` moves to `runTest`.

### 6. Atomic favorite toggle

Add `suspend fun FavoritesRepository.toggleFavorite(item: MenuItem): Boolean` that decides from
`getFavoriteByItemId(item.id)` inside the same coroutine and serializes per item id. The ViewModel
stops reading `favoriteSet.value` to make the decision.

### 7. `DownloadWorker`

- `locationDao.getAllList()` becomes suspend.
- Route caching through the repository's shared refresh path, so a prefetch and a foreground refresh
  for the same date do not both download.
- Preserve: the 7-day window (`today` until `today.plusDays(7)`, exclusive), unique periodic work
  named `"downloader"`, `KEEP` policy, network-connected + battery-not-low constraints.
- Note: `app/src/androidTest/.../DownloadWorkerTest.kt` is an **empty stub** — there is no existing
  coverage to preserve here. Either write a real `work-testing` test or record the gap explicitly.

### 8. Dead code removal

- `AppPreferenceManager.getCurrentPreferences()` (`preferences/AppPreferences.kt:60`) — a
  `runBlocking` read with zero call sites. Delete.
- `util/LiveDataUtil.kt` (`combineLatest`) — zero call sites. Delete.
- **Leave `MenusApp.onCreate`'s `runBlocking` night-mode read in place.** It is load-bearing until
  Stage 2 decides how theming works; deleting it here breaks dark mode.

### 9. Consumer call sites — kept working, not redesigned

- `MenuViewModel`: swap in `observeVisibleLocations()` / `observeMenus(date)` plus a local
  filter-and-sort; `reloadData()` → `viewModelScope.launch { repository.refreshDay(...) }`;
  `toggleFavorite` → the repository call. Add an explicit `refreshLocations()` at init — it used to
  happen implicitly inside the property getter.
- `LocationSettingsViewModel`: `locations: LiveData` → `Flow`; `saveOrder()` / `toggleVisibility()`
  launch suspend repository calls.
- `SettingsActivity`: `mMenuRepository.locations.observeAsState(emptyList())` → `collectAsState`.

**Constraint:** do not add repository API that only a future presenter would call. Design for the
consumers that exist; extend in Stage 2.

## Tests

Update: `MenuRepositoryTest` constructs the repository positionally
(`MenuRepository(mockk(), mockk(), dao, downloader, cache)`) — one argument fewer once `AppExecutors`
is gone.

New:

- observing a Flow performs no network work (assert the Apollo client is never called)
- two concurrent `refreshDay(date)` calls produce one download
- cancellation propagates out of `observeMenus` and `refreshDay`
- `reconcileCatalog` leaves the table unchanged when the response is incomplete
- order writes apply in submission order under concurrent calls

Keep green: the three existing cache-fallback / error tests, `GraphqlLocationsTest`,
`MenuDownloaderTest`, `MenuCacheTest`, `DateTimeHelperTest`, `MigrationTest`, `DatabaseTest`.

## Acceptance

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew compileDebugAndroidTestKotlin   # assembleDebug does not compile androidTest
./gradlew assembleDebug
```

Manual smoke: app launches; menus load from cache then refresh; date paging; favorite toggle;
hiding a court in Custom Order reorders tabs with no visible reload; airplane-mode launch still
shows a cached menu; re-enabling network refreshes the day (this is the `reloadData()` fix — it does
not work today).

## Out of scope

Night mode and the `runBlocking` in `MenusApp`, activities, navigation, Circuit, Metro, the Play
update flow, and the connectivity-listener rewrite. The last one lands in Stage 2 — its "refresh on
Menu entry and while Menu is active" semantics are presenter-shaped, not repository-shaped.
