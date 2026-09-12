# Circuit migration — overview

Migrating Purdue Menus to Circuit presenters and a single activity, modernizing the data layer, and
(optionally) replacing Hilt with Metro. Split into three stages, each independently shippable and
each in its own file.

| Stage | Plan | Scope | Blocks |
| --- | --- | --- | --- |
| 1 | [Data layer](migration-1-data-layer.md) | Side-effect-free Flow APIs, suspend Room, injected app scope, `AppExecutors` deleted | Stage 3 (hard), Stage 2 (soft) |
| 2 | [Circuit](migration-2-circuit.md) | Presenters, single activity, saved nav stack — **on Hilt** | — |
| 3 | [Metro](migration-3-metro.md) | Hilt → Metro. Optional, abandonable | — |

## Why this order

**Data layer first.** It is the only stage with no prerequisites, and it clears the one hard blocker
for Metro as a side effect: `util/AppExecutors.java` has a Java `@Inject` constructor, which a Kotlin
compiler plugin cannot see. It is also the cheapest to verify — the existing JVM test setup covers it
with no device and no UI — and Stage 2's presenters consume these APIs, so doing it afterwards means
writing the Menu presenter twice.

**Circuit on Hilt, not Metro.** `circuit.codegen.mode` accepts `hilt`, so the entire Circuit
conversion — single activity, presenters, saved navigation, and the `reloadData()` fix — needs no DI
change at all. Coupling it to a DI swap would gate the work with real user-visible payoff behind the
riskiest and least reversible piece, and would drag in a rewrite of `HiltTestRunner` and the
instrumented-test DI for no benefit.

**Metro last, and optional.** Metro is a compiler plugin on internal Kotlin FIR/IR APIs; this project
is on Kotlin 2.4.20 while Circuit 0.38.0 pins Metro 1.4.2 against Kotlin 2.4.10. That coupling is the
substance of the compatibility gate, and the gate has defined fallback branches — including "stop and
wait," which is an acceptable ending. For a single-module app already on Hilt + KSP, the payoff is a
modest build-time win and zero behavior change.

## Pinned versions

- **Circuit 0.38.0** — tagged and released; `../circuit` is checked out at that tag. Built against
  Kotlin 2.4.10 / Compose 1.11.4, `minSdk` 23 — all compatible here. Ships as normal libraries plus a
  KSP processor, so no compiler-plugin coupling to Kotlin.
- **Metro** — version deliberately not pinned. Resolve the actual latest release and its declared
  Kotlin support during the Stage 3 gate.
- No Parcelize: Circuit 0.38.0 removed `Parcelable` from `Screen`/`PopResult`; navigation state
  persists through kotlinx-serialization.

## Preserved throughout all three stages

Room schemas and migrations, the proto DataStore preference format, the GraphQL contracts, the
`yyyy-MM-dd.day-menu.json` disk cache format, Joda-Time in the domain model, Firebase setup, the
legacy-preference cleanup in `MenusApp`, the `en`/`fr` resource configuration, and the
Material 3-only UI with its `MenusTheme.colors` token layer.

Also: no location or identity APIs, and the day/meal-first `DayMenu` shape that exists so all courts
can be compared for one meal. Both are product constraints, not implementation details.
