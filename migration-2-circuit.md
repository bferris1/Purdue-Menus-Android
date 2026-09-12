# Stage 2 — Circuit, single activity, Hilt retained

**Depends on:** Stage 1. **Ships on its own.** **Independent of Stage 3.**

## Goal

Replace three activities and two ViewModels with three Circuit presenters, state-driven UIs, and one
saved navigation stack inside `MenuActivity`. **DI stays on Hilt for this entire stage.**

## Why Hilt, not Metro

`circuit.codegen.mode` accepts `hilt` (`../circuit/docs/docs/code-gen.md:32`), generating
`@Module`/`@InstallIn(SingletonComponent::class)` with `@Binds @IntoSet` for presenter and UI
factories, and the same for `@CircuitSerializable` registrations. Assisted injection uses Dagger's
`@AssistedInject`/`@AssistedFactory`, with `@CircuitInject(SomeScreen::class, SingletonComponent::class)`
on the factory (verified against `CircuitSymbolProcessorTest.hiltCodegenMode_module`).

So nothing in this stage needs Metro. Keeping Hilt here means: no compatibility gate blocking the
work, no rewrite of `HiltTestRunner` and the instrumented-test DI, and no "intermediate DI phase"
with hand-rolled ViewModel factories. Switching `codegen.mode` from `hilt` to `metro` in Stage 3 is
a one-line change plus the scope annotation swap.

## Build configuration

Pin **Circuit 0.38.0** (tagged and released; `../circuit` is at that tag).

Add to `app/build.gradle`:

```groovy
implementation 'com.slack.circuit:circuit-foundation:0.38.0'
implementation 'com.slack.circuit:circuit-retained:0.38.0'
implementation 'com.slack.circuit:circuit-serialization:0.38.0'
implementation 'com.slack.circuit:circuit-codegen-annotations:0.38.0'
implementation 'com.slack.circuit:circuitx-gesture-navigation:0.38.0'
ksp          'com.slack.circuit:circuit-codegen:0.38.0'
testImplementation 'com.slack.circuit:circuit-test:0.38.0'

// circuit-retained resolves its store through LocalViewModelStoreOwner
implementation "androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycle_version"

implementation 'org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0'
```

```groovy
ksp {
    arg('room.schemaLocation', "$projectDir/schemas")
    arg('circuit.codegen.mode', 'hilt')
}
```

Root `build.gradle`: add the Kotlin serialization plugin at the existing `$kotlin_version` (2.4.20)
and apply `org.jetbrains.kotlin.plugin.serialization` in the app module.

Circuit 0.38.0 is built against Kotlin 2.4.10 / Compose 1.11.4 and sets `minSdk = 23` — all
compatible with this project (Kotlin 2.4.20, Compose BOM 2026.09.00, `minSdk` 23). Circuit ships as
normal Kotlin libraries plus a KSP processor, so unlike Metro there is no compiler-plugin version
coupling to Kotlin.

**Do not add Parcelize.** Circuit 0.38.0 removed `Parcelable` from `Screen` and `PopResult`; the
serialization path is the supported one.

## Naming and file layout

`ui/menu/MenuScreen.kt` currently holds a *composable* named `MenuScreen`, which collides with the
Circuit screen key. Resolve before writing anything else:

| Now | After |
| --- | --- |
| `ui/menu/MenuScreen.kt` (composable `MenuScreen`) | `ui/menu/MenuUi.kt` (composable `MenuUi`) |
| `ui/settings/SettingsScreen.kt` | `ui/settings/SettingsUi.kt` |
| `ui/settings/CustomOrderScreen.kt` | `ui/settings/CustomOrderUi.kt` |
| — | `screens/Screens.kt` (the three `Screen` keys) |

## Screen keys

Three `data object`s in `screens/Screens.kt`, each implementing `Screen` and annotated
`@CircuitSerializable(SingletonComponent::class)`. No navigation arguments today, so no constructor
parameters and no assisted-injection arguments are needed yet.

Provide the saver from a Hilt module:

```kotlin
@Provides @Singleton
fun provideCircuitSaver(registrations: Set<@JvmSuppressWildcards CircuitSerializerRegistration>):
    CircuitSaver = SerializableCircuitSaver(registrations)
```

and build the app-scoped `Circuit` from the contributed `Set<Presenter.Factory>` /
`Set<Ui.Factory>`, with `.setCircuitSaver { ... }`.

## Presenters

Each destination gets a `CircuitUiState`, a sealed `CircuitUiEvent`, and a class-based presenter with
an `@AssistedFactory` carrying `@CircuitInject(…, SingletonComponent::class)`.

State discipline throughout: `rememberRetained` for loaded data, `rememberSaveable` for small
restorable selections, plain `remember` for transient gesture and popup state. Never retain an
activity, a navigator, or a raw `Flow`.

### `MenuPresenter`

Absorbs all of `MenuViewModel` plus the per-page mapping currently at `MenuScreen.kt:628` (pre-rename).

State carries: the `Resource` phase, the ordered court pages (each already flattened to
`StationViewObject` / `MenuItemViewObject`), selected meal, selected court, date label inputs,
serving-time text, the now-serving indicator, favorite counts, and the preference flags.

Saved vs retained:

- `rememberSaveable`: date as an ISO string, selected meal as a `String`, selected court by stable
  location ID, and pager scroll state keyed by court
- `rememberRetained`: loaded day menus, so navigating to Settings and back does not refetch

Behavior to preserve exactly:

- Late Lunch → Dinner fallback when the day has no late lunch
- closed-court filtering behind `hideClosedDiningCourts`
- favorite counts per tab, serving-time labels, the current-hour now-serving dot (it must keep
  following the clock — the screen is left open for hours)
- `MEAL_NAMES` order and the meal-selector Back dismissal taking priority over destination Back

Fixes landing here:

- one state stream instead of a fresh flow per pager page
- stale-date suppression: content from the previous date must never render under the new date
- snackbar delivery through acknowledged state, so recomposition cannot replay the network-error
  message (today `LaunchedEffect(viewModel)` re-shows it on every `Resource.Error`)
- fall back to the first available court when the selected one disappears

### `SettingsPresenter`

Owns what `SettingsActivity` does inline today: preference observation, shown/hidden location counts,
preference writes, and navigation to Custom Order. Because it observes the persisted location Flow,
changes made in Custom Order propagate back with no navigation result and no manual reload.

### `CustomOrderPresenter`

Exposes immutable shown/hidden row lists and ID-based events; drag offsets and gesture mechanics stay
in the UI. Owns the draft order and its persistence:

- an explicit `initialized` flag rather than `if (orderedLocations.isEmpty())`
  (`LocationSettingsViewModel.kt:25`), which conflates "not yet loaded" with "empty catalog"
- an active draft is protected from delayed database emissions
- visibility persists immediately; order persists on drag end or cancellation
- pending order flushes before leaving the screen; on write failure the draft is retained and retry
  offered
- after process death the committed database state is restored; transient drag state is not

`LocationRowPitch` (row height + divider) stays coupled to the row layout — if one changes, both do,
or the drag drifts.

## Single-activity host

`MenuActivity` remains the only activity, keeping the launcher component, `singleTop`, and the
dining URL filters. It hosts:

```
setContent {
  MenusTheme(darkTheme = resolvedDarkMode) {
    CircuitCompositionLocals(circuit) {
      val navStack = rememberSaveableNavStack(MenuScreen)
      val navigator = rememberCircuitNavigator(navStack) { finish() }   // root Back finishes
      NavigableCircuitContent(navigator, navStack, decoration = GestureNavigationDecorationFactory(...))
    }
  }
}
```

Menu → Settings → Custom Order via `navigator.goTo` / `pop`. Repeated taps must not push duplicate
destinations.

### Manifest changes

- **Add `android:enableOnBackInvokedCallback="true"` to `<application>`.** `targetSdk` is 34 and the
  manifest has no such attribute today, so predictive back is inert without it. The current plan
  omitted this.
- Remove the `SettingsActivity` and `CustomOrderActivity` entries, including their
  `parentActivityName` attributes.
- Leave untouched: the launcher filter, the `dining.purdue.edu/menus` VIEW filter, the WorkManager
  `InitializationProvider` removal, and the analytics `meta-data`.

### Deep links

Cold start on a supported dining link opens Menu. A link delivered to the running activity
(`singleTop` → `onNewIntent`) returns to the existing Menu root without duplicating it or resetting
the selected date, meal, or court. Recreation restores the saved stack.

### External actions

Feedback (`ACTION_SENDTO` mailto) and the privacy policy (`ACTION_VIEW`) are Android actions, not
Circuit destinations. Route them through an activity-scoped interface handed to the presenters, and
keep the `ActivityNotFoundException` guard that exists today (`MenuActivity.kt:78`) — extended to the
privacy link, which has none.

### Play in-app updates

Stays in a lifecycle-bound activity controller: the `onResume` `DOWNLOADED` check, listener
registration, listener *cleanup* (currently leaked — `MenuActivity.kt:111` registers and nothing ever
unregisters), and a snackbar host shared with the Circuit content.

### Connectivity

Replace `NetworkAvailabilityListener`'s activity→ViewModel callback with an application-context
`callbackFlow` that unregisters its `NetworkCallback` in `awaitClose`. Refresh on Menu entry and on
reconnection while Menu is active, coalescing overlapping requests. This is what finally makes the
Stage 1 `refreshDay` path reachable from a reconnect.

## Theming — decision required

`MenusApp.onCreate` reads the night-mode preference with `runBlocking` and calls
`AppCompatDelegate.setDefaultNightMode`; `SettingsActivity` re-applies it and overrides `recreate()`.
The blocking read should go. But **`setDefaultNightMode` cannot simply be deleted**, because these
resources are resolved by `uiMode`, not by Compose:

- `values-night/colors.xml` defines `systemBarShell` / `systemBarBottom`, which `BaseAppTheme` feeds
  to `android:statusBarColor` and `android:navigationBarColor`
- `values-night-v21/styles.xml` and `values-night-v27/styles.xml`
- `drawable-night/ic_visible_24dp.xml` and `ic_not_visible_24dp.xml` — both live, used at
  `CustomOrderScreen.kt:238` (pre-rename)

With only a boolean passed to `MenusTheme`, "Dark mode ON while the system is Light" leaves the
system bars and those two icons rendering light.

**Recommended:** keep `AppCompatDelegate.setDefaultNightMode` as the single authority for `uiMode`,
but drive it from a non-blocking observer of the preference Flow instead of `runBlocking` at startup,
and delete `SettingsActivity`'s custom `recreate()` with the activity. `MenusTheme` keeps deriving
from `isSystemInDarkTheme()`, which AppCompat has already resolved. A manual night-mode change still
recreates the activity — that is today's behavior, and Circuit's saved nav stack survives it.

**Alternative (larger):** drop `uiMode` dependence entirely — set system bar colors from Compose with
the resolved boolean, and select those two drawables in Compose rather than by resource qualifier.
Removes the recreation, costs more work. Suitable as a follow-up, not a prerequisite.

Either way: wait for the first preference emission before rendering destination content, so the app
does not flash the wrong theme.

## Cleanup (end of stage)

Delete `SettingsActivity`, `CustomOrderActivity`, `MenuViewModel`, `LocationSettingsViewModel`,
`NetworkAvailabilityListener`, and the manifest entries above. Drop
`androidx.compose.runtime:runtime-livedata` once nothing observes LiveData.

**Keep** `lifecycle-viewmodel-*`. `circuit-retained` resolves its store through
`LocalViewModelStoreOwner` (`../circuit/circuit-retained/src/sharedMain/.../AutomaticRetainedValuesStoreOwner.kt:22`).
The app's own ViewModel *classes* go; the androidx dependency stays.

## Tests

- Presenter tests with `circuit-test`: date change cancels the stale result; Late Lunch → Dinner
  fallback; closed-court filtering and ordering; rapid favorite toggles; cache → error → retry;
  preference updates; navigation events; reorder and visibility persistence including write failure.
- Instrumented / device: full navigation round trip, duplicate-tap prevention, root Back finishes,
  meal-menu Back beats destination Back, predictive-back completion *and* cancellation, rotation, and
  saved-state restoration from every destination.
- Persistence: restored stack plus date / meal / court / scroll state; serialization surviving R8;
  a theme change without losing the stack.
- Deep links: cold and warm, plus a missing handler for feedback and privacy.
- `HiltTestRunner` and the existing instrumented DI are untouched this stage.

## Acceptance

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew compileDebugAndroidTestKotlin
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest      # needs a device/emulator
./gradlew assembleRelease                # R8 — needs app/androidkey.jks
```

`androidkey.jks` is normally absent from a working tree. R8 validation matters here specifically
because serialization registrations and generated Circuit factories are reflection-adjacent — if the
release build cannot run, say so explicitly rather than assuming it passes.

Stage complete when only `MenuActivity` remains, all three destinations are Circuit presenters, both
application ViewModels are gone, and the restoration checks pass — with Hilt still in place.
