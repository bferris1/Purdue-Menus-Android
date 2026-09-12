# Stage 1 — Data layer modernization

**Depends on:** nothing. **Ships on its own.**
**Required before:** Stage 3 (hard — deletes the Java class Metro cannot process).
**Recommended before:** Stage 2 (not enforced — Stage 2 compiles against the old APIs, but its
presenters would have to be rewritten once this lands).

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
- **Cheapest verification of the three stages.** Most of it is covered by the existing JVM setup —
  JUnit4, MockK, Truth, MockWebServer, `kotlinx-coroutines-test` — with no UI and no DI rewrite. The
  exceptions are the Room `@Transaction` guarantees and the worker, which need a device; see
  Acceptance.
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
| An empty location catalog yields a **successful empty** `DayMenu`, so a fresh install or an early worker run can cache seven empty days and report success | `MenuDownloader.kt:26-50`, `DownloadWorker.kt:24` |
| The worker returns `Result.success()` on every path, so a wholly failed prefetch is never retried | `DownloadWorker.kt:40` |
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
| `suspend fun refreshDay(date: LocalDate): RefreshResult` | `MenuViewModel.reloadData()` |
| `suspend fun setLocationVisibility(location: Location, hidden: Boolean)` | `updateLocations(vararg)` |
| `suspend fun saveLocationOrder(order: List<Location>)` | `updateLocations(List)` |

#### Two separate concerns, two separate mechanisms

These are often conflated. They are not the same problem and `shareIn` only solves the first.

**Sharing observers.** `Map<LocalDate, SharedFlow<Resource<DayMenu>>>` guarded by a `Mutex`, each
entry `shareIn(appScope, SharingStarted.WhileSubscribed(5_000), replay = 1)`. This means N collectors
of `observeMenus(date)` drive one upstream — the pager and the Settings screen observing the same day
do not double-fetch.

**Single-flighting imperative refreshes.** `shareIn` does *nothing* for this, and a `Mutex` only
makes two `refreshDay(date)` calls run back to back — still two downloads. Use an explicit in-flight
registry:

```kotlin
private val inFlight = mutableMapOf<LocalDate, Deferred<RefreshResult>>()
private val inFlightLock = Mutex()

suspend fun refreshDay(date: LocalDate): RefreshResult {
    val job = inFlightLock.withLock {
        inFlight[date]?.takeIf { it.isActive }
            ?: appScope.async { runRefresh(date) }.also { inFlight[date] = it }
    }
    return job.await()          // callers join; cancelling a joiner does not kill the refresh
}
```

Entries are removed in a `finally` inside `runRefresh`, under the same lock. The `async` runs on
`appScope`, so a presenter that navigates away mid-refresh cancels only its own `await`, not the
download. A worker refresh overlapping a foreground refresh for the same date must be covered by a
test — this is the case the naive mechanism fails.

#### `refreshDay` returns a typed result

```kotlin
sealed interface RefreshResult {
    data object Success : RefreshResult
    data object EmptyCatalog : RefreshResult       // no locations known yet — not a menu failure
    data class Failed(val cause: Throwable) : RefreshResult
}
```

`DownloadWorker` maps these to `Result.success()` / `retry()` / `failure()` (see item 7). Callers
that only care about the flow can ignore the value.

#### Empty catalog is never a successful refresh

`MenuDownloader.getMenus(date, emptyList())` returns a **successful, empty** `DayMenu`: with no
locations there are no requests, `lastException` stays null so the `if (menus.isEmpty())` throw never
fires, and the result is `DayMenu(date, emptyMap())`. Today that gets cached and read back as
`Resource.Success` with no error shown.

So `refreshDay` must:

1. call `refreshLocations()` first and wait for it when the catalog is empty
2. if the catalog is *still* empty, return `RefreshResult.EmptyCatalog` and **write nothing to the
   cache** — an empty day must never be persisted
3. only fetch and cache once at least one location is known

Removing the implicit fetch from the property getters makes this mandatory rather than incidental:
nothing else initializes the catalog any more.

#### Preserve exactly, because `MenuRepositoryTest` already asserts all three

1. cache-first emission, then network
2. `Resource.Error` **only** when nothing was emitted from cache
3. `CancellationException` rethrown, never swallowed

Point 2 has a consequence worth stating: **a refresh that fails while cached content is on screen is
currently silent.** The snackbar fires only on `Resource.Error`, which by this contract cannot happen
once the cache emitted. Stage 1 keeps that behavior unchanged. Whether it *should* stay silent is a
product decision deferred to Stage 2 — Stage 1 must not quietly change it.

Also preserve the GraphQL ID validation and the "validate the whole response before writing"
property in `refreshLocations` — partial data must never delete saved locations.

#### Write ownership and ordering

Two distinct requirements, neither of which a `Mutex` alone settles:

**Non-interleaving.** An order save must not interleave with a catalog reconcile. A single `Mutex`
held across each transaction does give this. (`kotlinx.coroutines` `Mutex` *is* documented fair —
"lock is granted in first come, first served order" — so acquisition order is preserved. The trap is
different: which coroutine *reaches* `lock()` first is nondeterministic under concurrency, so
"submission order" is not a meaningful guarantee to assert across concurrent callers.)

**Not being cancelled.** A `suspend` write called from a presenter dies with the presenter's scope.
Owning `appScope` in the repository is not enough if the *call* is made from a cancellable caller.

Policy, stated explicitly rather than implied:

- Order and visibility writes are **accepted**: `saveLocationOrder` / `setLocationVisibility` launch
  on `appScope` and return once the write is *accepted*, not once it is durable. Cancelling the caller
  cannot abandon a half-applied order.
- Conflict resolution is **latest-wins by revision**: each accepted order carries a monotonically
  increasing revision; a write whose revision is older than the last committed one is dropped rather
  than applied. This is what makes concurrent saves deterministic without relying on arrival order.
- Navigation **does not wait** for a write. Stage 2's "flush pending order before leaving" means
  *submit* before leaving, not block on durability. Failure surfacing is Stage 2's concern.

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
- Route caching through `refreshDay(date)`, so a prefetch and a foreground refresh for the same date
  join one download rather than issuing two.
- **Initialize the catalog before prefetching.** `await refreshLocations()` first. On a fresh install
  the worker can run before any UI has populated the location table, and the old implicit fetch in the
  property getter is gone — so without this the worker fetches against an empty catalog and, per the
  `MenuDownloader` behavior documented in item 3, caches seven empty days as successes.
- **Map `RefreshResult` to a WorkManager outcome** instead of unconditionally returning
  `Result.success()`:

  | Result | Worker outcome |
  | --- | --- |
  | all days `Success` | `Result.success()` |
  | `EmptyCatalog`, or any `Failed` with a transient cause | `Result.retry()` |
  | a non-transient failure (malformed catalog, invalid IDs) | `Result.failure()` |

  Today every path returns `success()`, so a fully failed prefetch is indistinguishable from a good
  one and is never retried.
- Preserve: the 7-day window (`today` until `today.plusDays(7)`, exclusive), unique periodic work
  named `"downloader"`, `KEEP` policy, network-connected + battery-not-low constraints.
- **A real test is required, not optional.** `app/src/androidTest/.../DownloadWorkerTest.kt` is an
  empty stub today. This item rewrites the worker's control flow and its failure reporting, so it
  ships with a `work-testing` test (`TestListenableWorkerBuilder`) covering: empty catalog → `retry`
  and nothing cached; populated catalog → seven days cached and `success`; a mid-run failure → the
  mapped outcome. "Record the gap" is no longer an acceptable resolution here.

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

New — JVM (`app/src/test`, no database):

- observing a Flow performs no network work (assert the Apollo client is never called)
- two concurrent `refreshDay(date)` calls produce **one** download, and the second joins the first
- a worker refresh overlapping a foreground refresh for the same date produces one download
- cancelling one `refreshDay` caller does not abort the in-flight download for the other
- `refreshDay` with an empty catalog returns `EmptyCatalog`, caches nothing, and calls
  `refreshLocations` first
- an older-revision order write is dropped rather than applied over a newer one
- cancellation propagates out of `observeMenus`

New — instrumented (`app/src/androidTest`, needs a real database):

- `reconcileCatalog` leaves the table unchanged when the response is incomplete (a Room `@Transaction`
  cannot be exercised from `testDebugUnitTest` — there is no Robolectric in this project, so
  transaction behavior is only provable on a device)
- `updateDisplayOrder` applies atomically
- the `DownloadWorker` cases listed in item 7

Keep green: the three existing cache-fallback / error tests, `GraphqlLocationsTest`,
`MenuDownloaderTest`, `MenuCacheTest`, `DateTimeHelperTest`, `MigrationTest`, `DatabaseTest`.

## Acceptance

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest   # REQUIRED — the transaction and worker tests live here
```

`compileDebugAndroidTestKotlin` alone is **not** sufficient acceptance for this stage: the Room
transaction guarantees and the worker's failure mapping are only verified by running
`connectedDebugAndroidTest` on a device or emulator. If no device is available, say so explicitly and
treat the stage as unverified rather than complete — compiling the tests proves nothing about them.

Manual smoke: app launches; menus load from cache then refresh; date paging; favorite toggle;
hiding a court in Custom Order reorders tabs with no visible reload; airplane-mode launch still
shows a cached menu; re-enabling network refreshes the day (this is the `reloadData()` fix — it does
not work today).

## Out of scope

Night mode and the `runBlocking` in `MenusApp`, activities, navigation, Circuit, Metro, the Play
update flow, and the connectivity-listener rewrite. The last one lands in Stage 2 — its "refresh on
Menu entry and while Menu is active" semantics are presenter-shaped, not repository-shaped.
