# Stage 3 — Hilt → Metro (optional)

**Depends on:** Stage 1 (hard — see below). **Abandonable at any point without losing Stages 1–2.**

## Goal

Replace Hilt/Dagger with Metro: an application-scoped graph created by `MenusApp`, native Metro
providers and scopes, and `circuit.codegen.mode` switched from `hilt` to `metro`.

## Framing: this is the optional stage

Metro is a compiler-plugin DI framework, so the payoff is dropping the Hilt/Dagger annotation
processor from the build and gaining Metro's compile-time graph model. For a **single-module app
already on Hilt + KSP**, that is a modest build-time improvement and zero behavior change. It is
worth doing; it is not worth gating Stages 1 and 2 behind, which is why it moved last.

Nothing in Stages 1 or 2 has to be revisited to do this, and nothing in them breaks if it never
happens.

## Prerequisites

1. **No Java in the DI graph.** `util/AppExecutors.java` had an `@Inject` constructor and
   `@Singleton`; Metro is a Kotlin compiler plugin and cannot see Java `@Inject`. Stage 1 deletes it.
   Before starting, confirm nothing has reintroduced Java into the graph:
   ```bash
   find app/src/main -name '*.java' | xargs grep -l 'javax.inject' || echo "clean"
   ```
   (`DateTimeHelper.java` may remain — it is called statically, never injected.)
2. Stage 2 complete, so there are no ViewModels and no `@AndroidEntryPoint` activities left to
   migrate beyond `MenuActivity`.

## Step 1 — Compatibility gate (with a defined fallback)

Metro is a Kotlin compiler plugin built on internal FIR/IR APIs, so it is tightly coupled to the
Kotlin version. This is the real risk of the stage, and the numbers do not currently line up:

| | This project | Circuit 0.38.0 |
| --- | --- | --- |
| Kotlin | 2.4.20 | 2.4.10 |
| KSP | 2.3.12 | 2.3.11 |
| Metro | — | **1.4.2** |

**On version claims:** the earlier plan asserted Metro 1.4.3 was "verified as published." Nothing
locally supports that — Circuit's own catalog pins `metro = "1.4.2"`, and the Gradle cache on this
machine only has 1.3.2. Resolve the actual latest release and its declared Kotlin support before
pinning a number; do not carry an unverified version into the build.

Then verify against the **exact current toolchain**, not a reduced one:

- graph construction and `@SingleIn` scoping
- assisted injection (`dev.zacsweers.metro.AssistedFactory`) for presenter factories
- `@ContributesIntoSet` contribution sets for presenter/UI factories
- `@CircuitSerializable` registration generation in `metro` mode
- debug compilation **and** a release R8 build

**Fallback branches — decide before starting, not mid-migration:**

| Finding | Action |
| --- | --- |
| A Metro release supports Kotlin 2.4.20 | proceed |
| Latest Metro supports only ≤ 2.4.10 | **stop and wait.** Do not downgrade Kotlin — Stage 2 is shipped and working on 2.4.20, and a Kotlin downgrade to enable optional DI churn is a bad trade |
| Metro works but Circuit's `metro` codegen mode misbehaves on this version | stop; `codegen.mode=hilt` is still correct and shipped |

A gate with no fallback is a stall. All three outcomes above are acceptable endings for this stage.

## Step 2 — Graph and providers

- Introduce an application-scoped `AppGraph` created by `MenusApp`, with the application context
  supplied through its factory.
- Convert `di/AppModule.kt` and `di/DataModule.kt` to Metro providers and bindings, preserving
  singleton lifetimes exactly: `ApolloClient`, `OkHttpClient`, `Moshi`, `SharedPreferences`,
  `AppDatabase`, `DataStore<AppPreferences>`, `AppUpdateManager`, `MenuCache`, `MenuRepository`,
  `FavoritesRepository`, and the Stage 1 application scope and IO dispatcher.
- Keep the `FavoritesDataSource` → `LocalFavoritesDataSource` binding.
- Expose what the activity and WorkManager need through explicit graph accessors. Activity-bound
  things — the navigator, the Play update controller, the external-action handler — stay out of the
  application graph.
- Firebase (`FirebaseAnalytics`, `FirebaseCrashlytics`) stays unscoped, as today.

## Step 3 — WorkManager

The hand-rolled factory stays hand-rolled: `MenusWorkerFactory` + `ChildWorkerFactory` + the
`@WorkerKey` multibinding map, with `MenusApp : Configuration.Provider`. Port the multibinding map to
Metro. Do **not** introduce `@HiltWorker`/`HiltWorkerFactory` — and equally, do not leave a
half-Metro, half-Hilt worker setup.

`workManagerConfiguration` is a property getter that can be queried independently of `onCreate`
ordering, so graph creation must not depend on `onCreate` having run. Initialize the graph lazily at
first access, or in `MenusApp`'s constructor/initializer rather than `onCreate`.

Preserve: the `androidx.startup` `WorkManagerInitializer` removal in the manifest, unique periodic
work `"downloader"`, and its constraints.

## Step 4 — Circuit codegen mode

- Switch the KSP arg: `arg('circuit.codegen.mode', 'metro')`.
- Swap the scope on every annotation: `SingletonComponent::class` → `AppScope::class` in
  `@CircuitInject` and `@CircuitSerializable`.
- Swap assisted-injection annotations from Dagger's `@AssistedInject`/`@AssistedFactory` to Metro's.
- Provide the saver from the Metro graph: inject `Set<CircuitSerializerRegistration>` into
  `SerializableCircuitSaver`.
- Use **Circuit's KSP-based Metro integration**, not Metro's experimental built-in Circuit
  generation. Do not enable both.
- Keep KSP: Room and Circuit both still need it. Only the DI processor goes away.

## Step 5 — Tests

- Replace `HiltTestRunner` with a plain `AndroidJUnitRunner` and construct test dependencies
  explicitly in `DatabaseTest`, `MigrationTest`, and `DownloadWorkerTest`.
- Remove `hilt-android-testing` and `kspTest`/`kspAndroidTest` Hilt entries.
- JVM tests construct their subjects directly and are unaffected by the DI swap — they should pass
  untouched, which is a useful signal that nothing behavioral changed.

## Step 6 — Removal

Only after every consumer is migrated: remove the Hilt Gradle plugin from the root build file, the
`hilt-android` / `hilt-compiler` dependencies, `@HiltAndroidApp`, `@AndroidEntryPoint`, `@Module`,
`@InstallIn`, and the `javax.inject` annotations. Check `proguard-rules.pro` for Hilt/Dagger keep
rules that become dead.

## Acceptance

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew compileDebugAndroidTestKotlin
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleRelease bundleRelease   # R8; needs app/androidkey.jks
```

Verify specifically:

- graph construction succeeds and singletons are identity-stable across accessors
- a worker can be created *before* and *after* application `onCreate` completes
- generated Circuit presenter/UI factories and serializer registrations are present in `metro` mode
- the release R8 build succeeds and a restored nav stack still deserializes under minification

Behavior must be bit-for-bit unchanged from the end of Stage 2. Any user-visible difference here is a
regression, not a feature — there is nothing in this stage a user can see.
