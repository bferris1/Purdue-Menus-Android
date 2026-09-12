# Stage 3 — Hilt → Metro (optional)

**Depends on:** Stage 1 only (hard — it deletes the Java class Metro cannot process).
**Not dependent on Stage 2.** **Abandonable at any point without losing Stages 1–2.**

## Goal

Replace Hilt/Dagger with Metro: an application-scoped graph created by `MenusApp`, native Metro
providers and scopes, and `circuit.codegen.mode` switched from `hilt` to `metro`.

## Framing: this is the optional stage

Metro is a compiler-plugin DI framework, so the payoff is dropping the Hilt/Dagger annotation
processor from the build and gaining Metro's compile-time graph model. For a **single-module app
already on Hilt + KSP**, that is a modest build-time improvement and zero behavior change. It is
worth doing; it is not worth gating Stages 1 and 2 behind, which is why it is last.

Note this is an argument about *payoff*, not risk. Metro 1.4.3 builds against this project's exact
Kotlin version (see Step 1), so the earlier framing of this stage as risky was wrong. It is last
because it is the least valuable, not because it is the most dangerous.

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
2. **Not a prerequisite: Stage 2.** This stage can run before or after the Circuit conversion. The
   ordering trade-off, stated honestly:

   | | Cost |
   | --- | --- |
   | **After Stage 2** (the assumed order here) | one KSP arg, ~9 scope annotations `SingletonComponent::class` → `AppScope::class`, three assisted-factory annotation swaps, one saver provider. All mechanical and compiler-caught. |
   | **Before Stage 2** | Metro has **no `@HiltViewModel` equivalent** — its runtime contains no Android or ViewModel classes at all — so `MenuViewModel` and `LocationSettingsViewModel` each need a hand-rolled `ViewModelProvider.Factory` that Stage 2 then deletes. Plus an early `HiltTestRunner` rewrite that Stage 2 partly invalidates. |

   Neither is wrong. After-Stage-2 discards annotation swaps the compiler catches; before-Stage-2
   discards hand-written interim code that has to work correctly in the meantime. That is the only
   reason this document assumes the later position.

## Step 1 — Version pin and compile spike

**Pin Metro 1.4.3.** Verified against Metro's own published sources:

- 1.4.3 was released **2026-09-08**, and its changelog entry states it builds against **Kotlin
  2.4.20** — exactly this project's version. (Runtime artifacts still target Kotlin 2.3.0.)
- Metro's [compatibility matrix](https://github.com/ZacSweers/metro/blob/main/docs/compatibility.md)
  lists Kotlin `2.4.20` as supported by Metro **`1.2.0 -`**, open-ended.

**Correction to an earlier premise.** A previous draft of this plan claimed the versions "do not line
up" because Circuit 0.38.0 pins `metro = 1.4.2` and `kotlin = 2.4.10`. That inferred a constraint from
a coincidence. Metro is *not* pinned 1:1 to a Kotlin version — the matrix documents ranges with
best-effort forward compatibility of roughly N+2 — and Kotlin 2.4.10 is Circuit's own choice, not
something Metro imposes. Kotlin 2.4.20 has been supported since Metro 1.2.0. **There is no known
version conflict, and no reason to expect this stage to be blocked.**

That downgrades what follows from a project-threatening gate to routine verification. Still do it
first, on a throwaway branch, because a compiler-plugin DI framework is worth smoke-testing before
committing a migration to it:

- graph construction and `@SingleIn` scoping
- assisted injection (`dev.zacsweers.metro.AssistedFactory`) for presenter factories
- `@ContributesIntoSet` contribution sets for presenter/UI factories
- `@CircuitSerializable` registration generation in `metro` mode
- debug compilation **and** a release R8 build

The spike is an afternoon and is independent of the migration, so it can run during Stage 1 — there is
no value in learning the answer last.

**If the spike does fail**, the fallback is unchanged and cheap: `codegen.mode=hilt` is shipped and
correct, so stopping here costs nothing already built. Do not downgrade Kotlin to force this through —
it is optional DI work with no user-visible payoff.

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
- **nav-stack restoration actually runs under minification** — not merely that `assembleRelease`
  succeeded. Repeat the installed-minified-build + forced-process-death check from Stage 2's acceptance
  section: R8 compiling says nothing about generated Metro registrations surviving shrinking, and
  swapping the DI framework changes exactly the code that produces those registrations, so this is the
  single most likely place for this stage to break silently.

Behavior must be bit-for-bit unchanged from the end of Stage 2. Any user-visible difference here is a
regression, not a feature — there is nothing in this stage a user can see.
