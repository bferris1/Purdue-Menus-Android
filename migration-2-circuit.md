# Stage 2 — Circuit, single activity, Hilt retained

**Depends on:** Stage 1 in practice, not by compilation — Stage 2 would compile against the old
repository APIs, but the Menu presenter's inputs change when Stage 1 lands, so doing it first means
writing that presenter twice. **Ships on its own. Independent of Stage 3 in both directions.**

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
```

**No `kotlinx-serialization-json`.** `circuit-serialization` declares
`api(kotlinx-serialization-core)` and `api(androidx.savedstate)` and uses no JSON at all: the saver
encodes through `androidx.savedstate.serialization.encodeToSavedState` / `decodeFromSavedState`
(`../circuit/circuit-serialization/src/commonMain/.../SerializableCircuitSaver.kt:7-9`), not to a JSON
string. The serialization *Gradle plugin* is still
required (it generates the serializers for `@CircuitSerializable`, which is `@MetaSerializable`); the
json *artifact* is not.

**No explicit `lifecycle-viewmodel-compose` needed.** Circuit 0.38.0's retained state is built on
Compose's own retain API (`androidx.compose.runtime.retain` — `LocalRetainedValuesStore`,
`ForgetfulRetainedValuesStore`). On Android the default *owner* still resolves through
`LocalViewModelStoreOwner`, but `ComponentActivity` already is one and the dependency arrives
transitively. The practical rule is just: don't go out of your way to strip lifecycle dependencies
during cleanup. Note `rememberRetained` itself is stable API in 0.38.0, while the owner/store plumbing
(`RetainedValuesStoreProvider`, `RetainedValuesStoreOwner`) is `@ExperimentalCircuitRetainedApi` — if
an explicit owner is ever needed, that opt-in comes with it.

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
normal Kotlin libraries plus a KSP processor, so there is no compiler-plugin version coupling to
Kotlin at all. (Metro, being a compiler plugin, does have such coupling — but it publishes supported
Kotlin *ranges* rather than a 1:1 pin, and 2.4.20 is covered. See Stage 3, Step 1.)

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

#### Decision: how a failed refresh over cached content surfaces

Stage 1 preserves the rule that `Resource.Error` is emitted **only** when nothing came from cache. The
consequence, stated plainly: a refresh that fails while a cached menu is on screen is *silent today* —
no snackbar, no indicator, stale data presented as current. `Resource` has no way to say "this content
is cached and the refresh failed".

This stage must pick one, because the presenter's state shape depends on it:

| Option | State shape | Cost |
| --- | --- | --- |
| **A. Stay silent** | unchanged | zero work; a user offline for days sees stale menus with no hint |
| **B. Stale metadata (recommended)** | add `isStale` / `lastRefreshFailed` alongside the content, distinct from `Resource.Error` | small — one field, one subtle UI affordance; `Resource.Error` semantics unchanged, so Stage 1's contract and its tests stay valid |
| **C. Error replaces content** | `Resource.Error` even with cache present | **rejected** — contradicts Stage 1 and destroys the "stale cache survives a failed refresh" behavior the app deliberately has |

Option B is recommended and assumed by the test list below. Note it is *additive*: it does not change
when `Resource.Error` is emitted, so nothing in Stage 1 needs revisiting.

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
Circuit destinations.

**They cannot be injected into the presenters.** Circuit presenter factories are contributed to
`SingletonComponent`, and a singleton binding cannot depend on an activity-scoped one — so "hand the
presenters an activity-scoped interface" is not implementable as constructor injection. Pick one of:

1. **Presenter emits, host performs (preferred).** The event sink records the intent to open feedback
   or the privacy policy in state — e.g. a one-shot `pendingExternalAction` field acknowledged the same
   way snackbar messages are. `MenuActivity` consumes it and fires the `Intent`. Keeps presenters free
   of Android context and unit-testable with `circuit-test`, and needs no DI change.
2. **CompositionLocal.** The host provides a `LocalExternalActions` that the *UI* reads directly.
   Appropriate because these are chrome affordances with no presenter logic behind them — the UI
   calling out is not a state transition.
3. **Assisted value.** Pass the handler as an assisted parameter through the generated factory. Works,
   but couples every presenter signature to Android for two menu items.

Option 1 for anything that should be testable, option 2 if the button should not involve the presenter
at all. Do not attempt constructor injection.

Either way, keep the `ActivityNotFoundException` guard that exists today (`MenuActivity.kt:78`) and
extend it to the privacy link, which has none.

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
  fallback; closed-court filtering and ordering; rapid favorite toggles; preference updates;
  navigation events; reorder and visibility persistence including write failure. On the error paths,
  three *separate* cases rather than one sequence — (a) no cache + failure → error state, retry
  recovers; (b) cache present + failure → content retained and marked stale per the decision above,
  **never** an error state; (c) snackbar message shown once and not replayed on recomposition.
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

`androidkey.jks` is normally absent from a working tree, so `assembleRelease` may not be runnable
locally — say so explicitly rather than assuming it passes.

**`assembleRelease` is not sufficient acceptance for the persistence guarantees.** It proves R8
*compiles*; it proves nothing about a minified navigation stack deserializing. The stated guarantee —
"serialization surviving R8" — requires actually exercising restoration in a minified build:

1. install the minified release (or a `minifyEnabled true` debug variant signed with a debug key, which
   avoids needing the release keystore), then
2. force process death — `adb shell am kill com.moufee.purduemenus` with the app backgrounded, or
   Developer Options → "Don't keep activities" — and
3. confirm the stack, date, meal, court, and scroll position all come back.

Do this from Settings and from Custom Order, not just from Menu: a stack of depth 2 or 3 is what
actually exercises serializer lookup for every registered `Screen`. Serializer registrations are
generated code referenced reflectively through the saver, so this is precisely the class of failure R8
introduces and a debug build cannot reveal. Add `proguard-rules.pro` keeps only if this test fails —
not pre-emptively.

Stage complete when only `MenuActivity` remains, all three destinations are Circuit presenters, both
application ViewModels are gone, and the restoration checks pass — with Hilt still in place.
