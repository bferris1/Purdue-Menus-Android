# Migrate Purdue Menus to Circuit, Metro, and a single Activity

## Summary and defaults

Replace the three activity-based destinations and two ViewModels with Circuit presenters, state-driven Compose UIs, and one saved navigation stack. Replace Hilt with Metro and modernize repository coroutine ownership while preserving the current UI and workflows.

- Pin **Circuit 0.38.0** and **Metro 1.4.3**, both verified as published releases.
- Keep the existing Kotlin 2.4.20, AGP 9.4.0, and Compose configuration. Validate Metro compatibility before proceeding with the migration.
- Use Kotlin serialization for navigation persistence: plain `Screen` types, `@CircuitSerializable`, and generated serializer registrations. Do not add Parcelize.
- Preserve current uncommitted UI and typography changes.
- Keep existing database schemas, preferences, GraphQL contracts, and cache formats.

Follow Circuit’s tutorial/Inbox patterns: small screen keys, injected presenters, explicit state/events, and navigation through `Navigator`. Use retained values for loaded data and saveable primitives for restorable selections.

## Metro and Circuit foundation

**Dependency injection**

- Introduce an application-scoped Metro `AppGraph`, created by `MenusApp`, with application context supplied through its factory.
- Convert Hilt modules and injection annotations to native Metro providers, bindings, scopes, and contributions. Preserve existing singleton lifetimes and worker factory behavior.
- Expose dependencies needed by the activity and WorkManager through explicit graph accessors. Keep activity-bound controllers and navigators outside the application graph.
- Ensure graph initialization is available when WorkManager requests its configuration; do not rely on application `onCreate` ordering.
- Replace the Hilt instrumentation runner with a regular runner and explicit test dependency construction.
- Remove Hilt/Dagger plugins, processors, runtime dependencies, and annotations after all consumers migrate. Keep KSP for Room and Circuit.
- During the intermediate DI phase, use ordinary ViewModel factories to keep the existing screens working until presenters replace them.

**Circuit registration and persistence**

- Add Circuit foundation, retained, serialization, codegen annotations/processor, gesture navigation, and test artifacts at version 0.38.0.
- Add the Kotlin serialization plugin matching the existing Kotlin version. Configure `circuit.codegen.mode=metro`.
- Use Circuit’s KSP-based Metro integration rather than Metro’s experimental built-in Circuit generation.
- Define singleton `MenuScreen`, `SettingsScreen`, and `CustomOrderScreen` keys implementing `Screen`, annotated with `@CircuitSerializable(AppScope::class)`.
- Give each destination its own `CircuitUiState`, sealed `CircuitUiEvent`, and class-based presenter.
- Use Metro assisted injection for presenter navigation arguments and `@CircuitInject` for presenter factories and UI functions.
- Construct an application-scoped `Circuit` from contributed presenter/UI factories. Inject `Set<CircuitSerializerRegistration>` into `SerializableCircuitSaver` and configure that saver on `Circuit`.
- Rename the existing composables to `MenuUi`, `SettingsUi`, and `CustomOrderUi`; their inputs become state and `Modifier`, with actions carried through the state’s event sink.

## Single-Activity navigation and presentation

**Application host**

- Retain `MenuActivity` as the sole activity to preserve the existing launcher component, `singleTop` behavior, and dining URL filters.
- Host `rememberSaveableNavStack(MenuScreen)`, `rememberCircuitNavigator`, and `NavigableCircuitContent` inside `CircuitCompositionLocals`.
- Implement **Menu → Settings → Custom Order** using presenter `goTo`/`pop` calls. Root Back finishes the activity; repeated taps must not create duplicate destinations.
- Enable Circuit predictive-back navigation. Keep dining court paging inside Menu and preserve meal-selector Back dismissal before destination navigation.
- Cold dining links open Menu. Supported links delivered to the running activity return to its existing Menu root without duplicating it or resetting selection. Recreation restores the saved stack.
- Keep feedback and privacy as external Android actions through an activity-scoped interface; they do not enter the Circuit stack. Handle missing intent handlers safely.

**Menu presenter**

- Move date/meal selection, filtering/order, favorites, and station/item mapping out of `MenuViewModel`.
- Produce coherent loading/error/content state with preferences and complete court page models. Remove per-page repository collection.
- Preserve Late Lunch → Dinner fallback, closed-court filtering, favorite counts, serving-time labels, and the current-hour indicator.
- Save date as an ISO string, selected meal as a string, and selected court by stable ID. Preserve keyed page scroll state; fall back to the first available court when necessary.
- Retain loaded results across navigation and rotation. Restart observations for changed date keys and prevent previous-date content from appearing under the new date.
- Replace the ineffective equal-value `reloadData()` assignment with explicit refresh/retry operations.
- Deliver snackbar messages through acknowledged state so recomposition does not replay them.

**Settings presenter**

- Own preference observation, location counts, writes, and navigation currently implemented in `SettingsActivity`.
- Observe persisted shared data so changes from Custom Order propagate without navigation results or manual reload callbacks.

**Custom Order presenter**

- Expose immutable shown/hidden rows and ID-based events. Keep drag offsets and gesture mechanics in the UI.
- Own draft order and persistence, with an explicit initialization flag that handles an empty catalog correctly.
- Protect active drafts from delayed database emissions. Serialize writes and reconcile confirmed database state after completion.
- Persist visibility immediately and order on drag end or cancellation. Flush pending order before leaving; retain the draft and offer retry if saving fails.
- Restore committed database state after process recreation. Transient drag state is not persisted.

Use `rememberSaveable` for small restorable selections, retained state for loaded values, and ordinary `remember` for transient gestures/popups. Never retain activities, navigators, or raw Flows.

## Repository and Android modernization

- Convert location observation to side-effect-free `Flow` APIs and remaining blocking Room operations to suspend functions, including favorites list insertion.
- Introduce explicit suspend operations for location refresh, day refresh, visibility updates, and order persistence. Remove network requests from property getters.
- Share day-menu results by date and deduplicate overlapping refreshes. Fetch against the full location catalog, then apply visibility/order in presentation.
- Preserve cache-first display and cached content on network failure. Propagate cancellation and execute file-cache work on an injected IO dispatcher.
- Make catalog reconciliation and order writes transactional. Preserve user settings and existing GraphQL ID validation.
- Replace detached coroutine scopes and executors with an injected application scope for shared loads and accepted writes. Serialize conflicting writes, expose failures, and make favorite toggles atomic against persisted state.
- Replace the activity-to-ViewModel connectivity callback with an application-context Flow that unregisters callbacks when collection ends. Refresh on Menu entry and reconnection while Menu is active; coalesce overlapping requests.
- Route `DownloadWorker` through the shared repository/cache operations. Preserve seven-day prefetch and unique daily scheduling constraints, with scheduling initiated once at application startup.
- Observe theme preferences at the Compose root and pass the resolved mode to `MenusTheme`. Remove blocking startup reads and Settings’ custom recreation. Wait for initial preferences before rendering destination content.
- Keep Play updates in a lifecycle-bound activity controller with resume checks, listener cleanup, and a shared snackbar host.
- Preserve Firebase setup, legacy preference cleanup, worker configuration, and external action contents.
- Remove obsolete LiveData helpers, executor utilities, and ViewModel dependencies once all consumers migrate.

## Implementation sequence and acceptance tests

1. **Compatibility gate:** verify Metro 1.4.3 with the exact current toolchain, including assisted factories, contribution sets, Circuit serializer generation, debug compilation, and R8. Treat incompatibility as a blocker; do not silently change the toolchain or DI choice.
2. **Metro migration:** replace Hilt in a separate commit while retaining working activity/ViewModel behavior.
3. **Repository modernization:** update DAO/repository contracts, worker consumers, and regression tests.
4. **Circuit conversion:** add destination contracts and presenter tests, convert UIs, and wire saved navigation and Android integrations.
5. **Cleanup:** remove secondary activities, ViewModels, obsolete manifest entries, and unused dependencies.

Validation:

- **DI:** graph construction, singleton identity, activity dependency access, worker creation before/after application startup, generated Circuit factories and serializer registrations.
- **Presenters:** date changes and stale-result cancellation; meal fallback; filtering/order; rapid favorite toggles; cache/error/retry; preference updates; navigation; reorder/visibility persistence and failures.
- **Repositories:** observation causes no network work; refresh deduplication; cache fallback; cancellation; transactional reconciliation; ordered writes.
- **Compose/device:** complete navigation round trip, duplicate-tap prevention, root Back, popup Back priority, predictive-back completion/cancellation, rotation, and saved-state restoration from every destination.
- **Persistence:** restored stack plus date/meal/court/scroll state; serialization under R8; theme changes without stack loss.
- **Android integration:** cold/warm links, missing external handlers, reconnection, Play update snackbar, and unchanged worker scheduling.
- Run JVM tests, debug lint, debug and instrumentation APK builds, connected tests on an available device/emulator, and release R8 validation. Report unavailable device/signing checks explicitly.

Completion means only `MenuActivity` remains, all three destinations use Circuit presenters and navigation, Hilt and application ViewModels are removed, and the migration’s behavior and restoration checks pass.
