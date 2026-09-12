# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this app is

An Android app showing daily menus for Purdue University's dining courts, published on Google Play as `com.moufee.purduemenus`. Per the README it exists as an alternative to the official Purdue Mobile Menus app, which required identity, location and phone permissions and ran GPS continuously, and which made it inconvenient to compare dining courts for a given day. Both points are live constraints: **don't reach for location or identity APIs**, and the day/meal-first data shape (see `toDayMenu()` below) exists specifically so all courts can be compared side by side for one meal.

## Build prerequisites

Three files are gitignored and must exist locally before *any* Gradle invocation:

- `keystore.properties` (repo root) — read unconditionally at configuration time by `app/build.gradle`, with no `exists()` guard. If it is missing, **every** task fails during configuration, including `testDebugUnitTest` and `tasks`. Needs `keyAlias`, `keyPassword`, `storePassword`.
- `app/google-services.json` — required by the `com.google.gms.google-services` plugin.
- `app/androidkey.jks` — only needed for `assembleRelease` / `bundleRelease`; debug and unit tests just need `keystore.properties` to parse.

CI (`.circleci/config.yml`) clones a private `menus-app-secrets` repo and copies all three into place before its first Gradle call. Note `androidkey.jks` is normally absent from a working tree, so release tasks will not run locally without it.

## Commands

```bash
./gradlew testDebugUnitTest                                    # local unit tests (JVM)
./gradlew testDebugUnitTest --tests '*MenuRepositoryTest*'      # a single test class
./gradlew lintDebug                                             # Android lint
./gradlew check                                                 # lint + all unit tests (what CI runs)
./gradlew assembleDebug                                         # debug APK
./gradlew connectedDebugAndroidTest                             # instrumented tests (needs a device/emulator)
./gradlew assembleRelease bundleRelease                         # release APK + AAB (needs the keystore)
```

Java 17 toolchain; `compileSdk` 37, `targetSdk` 34, `minSdk` 23. The debug build uses the `.debug` application-id suffix, so debug and release install side by side.

## Architecture

Single Gradle module (`:app`), package `com.moufee.purduemenus`, all-Compose UI, Hilt for DI, coroutines/Flow throughout. Locations and menus are fetched from Purdue's public HFS GraphQL API (`https://api.hfs.purdue.edu/menus/v3/GraphQL`) via Apollo Kotlin. Retrofit and the v2 response models have been removed. Dates and times use **Joda-Time** (`LocalDate`, `LocalTime`); Moshi adapters in `api/` preserve the disk-cache format. See README for GraphQL generation and schema refresh commands.

### Menus are cached as JSON files, not in Room

This is the most important thing to know about the data layer. Room (`db/AppDatabase.kt`) stores only `Favorite` and `Location`. Day menus live as files in `context.cacheDir` named `yyyy-MM-dd.day-menu.json`, written and read by `api/MenuCache.kt` through a Moshi adapter for `DayMenu`.

`MenuRepository.observeMenus(date)` is cache-first-then-network for one day, fetching against the **full** catalog (visibility/sorting are the consumer's job, so hiding a court never re-downloads a day):

1. emit `Resource.Success` from `MenuCache` if a file exists, otherwise `Resource.Loading`
2. join a single-flighted `refreshDay(date)` network download, then re-emit `Resource.Success` from the cache
3. on network failure, emit `Resource.Error` **only if** nothing was emitted from cache — a stale cached menu deliberately survives a failed refresh

The repository's APIs are side-effect-free observers (`observeLocations`, `observeVisibleLocations`, `observeMenus`) plus explicit operations (`refreshLocations()`, `refreshDay(date)`). No property getter starts a network fetch any more; `MenuViewModel` calls `refreshLocations()` explicitly at init. `refreshDay` is single-flighted per date through an in-flight registry on the injected `@ApplicationScope` `CoroutineScope` (from `di/ConcurrencyModule.kt`), so a worker prefetch and a foreground refresh for the same date join one download, and cancelling a joiner doesn't abort it. An empty catalog returns `RefreshResult.EmptyCatalog` and is **never** persisted.

`MenuCache` `get`/`put` are `suspend` on an injected `@IoDispatcher`, serialized by a `Mutex` rather than `@Synchronized`. `LocationDao`'s catalog reconciliation is one `@Transaction suspend reconcileCatalog`, so a mid-write failure can't leave the table half-updated. Location order/visibility writes are *accepted* on `appScope` with latest-wins-by-revision conflict resolution — navigation never blocks on durability.

The old `util/AppExecutors.java` is gone (it had a Java `@Inject` constructor that Metro cannot process; this was the hard prerequisite for Stage 3). `MenuRepository` and `FavoritesRepository` constructor-inject what they need; `FavoritesRepository.toggleFavorite(item)` is atomic per item id, so two fast taps can't both insert.

`MenuDownloader` fans out one request per location inside a `supervisorScope` and collects whatever succeeds; it rethrows the last error only when *every* location failed. So a partial menu is a normal, successful result.

`workers/DownloadWorker` prefetches the next 7 days into the same `MenuCache`, enqueued as unique periodic work (`"downloader"`, 1 day, requires network + battery not low) from `MenuActivity.onCreate`. It calls `refreshLocations()` first (the catalog is no longer populated implicitly), routes every day through `refreshDay`, and maps `RefreshResult` to WorkManager outcomes (`success` / `retry` / `failure`) instead of always returning success.

`MenuDownloader.getMenus()` maps generated Apollo models directly into the meal-first `DayMenu`. It retains meal names and legacy favorite `itemId` values, derives vegetarian flags from preference traits, and converts offset timestamps to Purdue local time. A GraphQL error or null court/menu fails that location; cancellation propagates. `MenuRepository.refreshLocations()` uses `GetDiningCourtsQuery` and validates/decodes global location IDs to keep legacy Room keys, and validates the whole response before any write so partial data never deletes saved locations.

### WorkManager uses a hand-rolled factory, not `@HiltWorker`

Workers are wired through `MenusWorkerFactory` + `ChildWorkerFactory` + the `@WorkerKey` multibinding map, installed via `MenusApp : Configuration.Provider`. Adding a worker means: a nested `class Factory @Inject constructor(...) : ChildWorkerFactory` on the worker, plus a `@Binds @IntoMap @WorkerKey(...)` entry in `di/WorkerModule.kt`. `@HiltWorker`/`HiltWorkerFactory` are not used — don't mix the two styles.

### Preferences: proto DataStore, migrated from SharedPreferences

`app/src/main/proto/app_preferences.proto` generates `com.moufee.purduemenus.AppPreferences` (protobuf-lite). `AppPreferenceManager` wraps the `DataStore<AppPreferences>` and is the only writer; `AppPreferencesSerializer` supplies the defaults and a `SharedPreferencesMigration` from the app's older SharedPreferences keys. Editing the `.proto` is how you add a setting.

SharedPreferences is otherwise vestigial. It is still injected (`AppModule.sharedPreferences`) because the DataStore migration reads from it, and `MenusApp.clearLegacyLoginState()` wipes the `logged_in`/`username`/`password` keys and the old `CookiePersistence` cookie store once on startup. Don't add new state there — new settings belong in the proto.

### UI

Activity-per-screen (`MenuActivity`, `SettingsActivity`, `CustomOrderActivity`), each `@AndroidEntryPoint` with `setContent { MenusTheme { ... } }`. There is no navigation library — screens are reached with explicit `Intent`s.

State ownership is not uniform: `MenuActivity` and `CustomOrderActivity` use a `@HiltViewModel` (`by viewModels()`), while `SettingsActivity` has no ViewModel and instead `@Inject`s `AppPreferenceManager` and `MenuRepository` directly, collecting the DataStore flow and the locations LiveData inside `setContent`. `MenuViewModel` is where the real composition happens — `combine`/`flatMapLatest` into `StateFlow`s with `SharingStarted.WhileSubscribed(5000)`, read by screens via `collectAsState`.

**Every screen is Material 3.** `ui/theme/Theme.kt` used to nest M3 inside an M2 `MaterialTheme` for the not-yet-migrated screens; that wrapper and the `androidx.compose.material:material` dependency are both gone, and only `material-icons-core` still ships under M2 coordinates. Don't import `androidx.compose.material.*` — `material-icons-core` is pinned at 1.7.8, so icons outside that set (`open_in_new`, `drag_indicator`) are hand-rolled vector drawables in `res/drawable/` rather than a reason to add `material-icons-extended`.

`surfaceTint` is `Color.Transparent` on purpose — the design separates surfaces by tone, and M3's tonal elevation overlay would tint the warm neutrals gold. Only the roles M3 components actually read are mapped onto the `ColorScheme`; every other design token is read via the `MenusTheme.colors` CompositionLocal, and the sizes the artboards call out live in `MenusTextStyles`.

The settings screens share their building blocks — `SettingsSection` (small-caps heading + card), `SettingsCard`, `SettingsRow`, `SettingsSwitchRow`, `SettingsTopAppBar` — via `ui/settings/SettingsComponents.kt`. Both `SettingsScreen` and `CustomOrderScreen` are built from them, so row shape stays consistent between the two.

Compose lists take pre-flattened `@Immutable` view objects (`ui/menu/MenuListViewObject.kt`) built in the ViewModel, not domain models.

### Favorites are local-only; there is no sign-in

Purdue retired BoilerKey in favour of Microsoft SSO, so the whole login path was removed rather than left broken: `ui/login/`, `AuthenticationRepository`, `AuthDataSource`, `util/AuthHelper`, `RemoteFavoritesDataSource`, the three `/menus/v2/favorites` endpoints on `Webservice`, and the OkHttp cookie jar. `FavoritesRepository` now wraps a single `FavoritesDataSource` (`LocalFavoritesDataSource` → Room), and `Favorite.favoriteId` survives only as a locally generated UUID — dropping the column would need a migration and buys nothing. If sync ever comes back, the old shape is in git history before the removal commit; don't assume any of it still exists.

## Testing

- Local unit tests (`app/src/test`) use JUnit4 + MockK + Truth, with `okhttp3.mockwebserver` for the API layer and `kotlinx-coroutines-test`. `unitTests.includeAndroidResources` is on.
- Instrumented tests (`app/src/androidTest`) use Hilt via the custom `HiltTestRunner` and `work-testing`. They cover the database, migrations and `DownloadWorker`; there is no Compose UI test left since `LoginActivityTest` went with the login screen. Note `assembleDebug` does not compile this source set — run `./gradlew compileDebugAndroidTestKotlin` after changing a screen's signature.
- Room schemas are exported to `app/schemas/` and added to the androidTest assets, so `MigrationTest` can run real migrations. `AppDatabase` declares `MIGRATION_1_2` and `MIGRATION_2_3` but also sets `fallbackToDestructiveMigration()` — a schema change needs a new migration *and* a bumped version, or user data is silently dropped.
- **Note:** `MigrationTest` (`migrate1To2`, `migrate2To3`) currently fails on-device with a kotlinx-serialization `AbstractMethodError` in `FieldBundle$$serializer` — a Room/kotlinx-serialization binary incompatibility in the androidTest runtime, pre-existing and unrelated to application code.

## Gotchas

- Firebase Performance HTTP instrumentation is disabled in the debug build type. The injected `FirebasePerfOkHttpClient` calls `android.os.SystemClock`, which is unavailable in local unit tests — re-enabling it breaks them.
- `preferences/AppPreferences.kt` also declares a Kotlin `data class AppPreferences`. Nothing references it; every `AppPreferences` in the app is the proto-generated one. Don't extend the data class.
- Meal names are plain strings (`"Breakfast"`, `"Lunch"`, `"Late Lunch"`, `"Dinner"`) matching the API, and `DateTimeHelper.getCurrentMeal()` picks the default. `MenuViewModel` falls back from `"Late Lunch"` to `"Dinner"` when the day has no late lunch.
- `resourceConfigurations` is limited to `['en', 'fr']`; user-facing strings belong in `values/` and `values-fr/`.
- `CustomOrderScreen`'s drag reorder indexes into `LocationSettingsViewModel.shownLocations`, not the full list — hidden locations keep their slot in `orderedLocations` and are stepped over by `moveShownLocation`. The drag threshold is a constant (`LocationRowPitch` = row height + divider); if the row layout changes, both must move together or the drag drifts.
