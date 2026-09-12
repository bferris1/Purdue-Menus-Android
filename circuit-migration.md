# Circuit migration — overview

Migrating Purdue Menus to Circuit presenters and a single activity, modernizing the data layer, and
(optionally) replacing Hilt with Metro. Split into three stages, each independently shippable and
each in its own file.

| Stage | Plan | Scope | Requires |
| --- | --- | --- | --- |
| 1 | [Data layer](migration-1-data-layer.md) | Side-effect-free Flow APIs, suspend Room, injected app scope, `AppExecutors` deleted | nothing |
| 2 | [Circuit](migration-2-circuit.md) | Presenters, single activity, saved nav stack — **on Hilt** | Stage 1 (recommended, not enforced) |
| 3 | [Metro](migration-3-metro.md) | Hilt → Metro. Optional, abandonable | Stage 1 (hard) |

The only hard edge is **1 → 3**: Stage 1 deletes `util/AppExecutors.java`, and Metro cannot process
Java `@Inject`. **1 → 2** is a strong recommendation rather than a constraint — Stage 2 would compile
against the old repository APIs, but the Menu presenter's inputs change when Stage 1 lands, so doing
Stage 2 first means writing that presenter twice. **2 and 3 are independent in both directions**; see
Stage 3's prerequisites for the ordering trade-off if you prefer Metro earlier.

## Why this order

**Data layer first.** It is the only stage with no prerequisites, and it clears the one hard blocker
for Metro as a side effect: `util/AppExecutors.java` has a Java `@Inject` constructor, which a Kotlin
compiler plugin cannot see. It is also the cheapest to verify — mostly JVM tests, with device tests
needed only for the Room transactions and the worker — and Stage 2's presenters consume these APIs, so
doing it afterwards means writing the Menu presenter twice.

**Circuit on Hilt, not Metro.** `circuit.codegen.mode` accepts `hilt`, so the entire Circuit
conversion — single activity, presenters, saved navigation, and the `reloadData()` fix — needs no DI
change at all. Keeping Hilt here means the conversion carries no DI churn: no rewrite of
`HiltTestRunner` and the instrumented-test DI, and no interim hand-rolled ViewModel factories.

**Metro last, and optional — because of payoff, not risk.** For a single-module app already on
Hilt + KSP, replacing Hilt buys a modest build-time win and zero behavior change. That is the whole
reason it is last.

An earlier draft justified this ordering on *risk*, claiming a Kotlin version conflict. That was
wrong, and the correction is worth recording: Metro 1.4.3 (released 2026-09-08) builds against Kotlin
**2.4.20**, this project's exact version, and Metro's compatibility matrix lists 2.4.20 as supported
from Metro **1.2.0** onward. Metro is not pinned 1:1 to a Kotlin version; it documents ranges with
best-effort forward compatibility. Circuit 0.38.0 pinning Metro 1.4.2 against Kotlin 2.4.10 is
Circuit's own choice, not a constraint Metro imposes — inferring one from the other was the error.

So there is no known blocker for Stage 3, and Metro-before-Circuit is a legitimate alternative
ordering. The remaining argument for Circuit-first is narrower than the original framing suggested:
Metro has no `@HiltViewModel` analogue, so doing it before Stage 2 means hand-rolling two
`ViewModelProvider.Factory`s that Stage 2 then deletes. That is a preference about throwaway work, not
risk avoidance. Stage 3's prerequisites lay out both sides.

## Pinned versions

- **Circuit 0.38.0** — tagged and released; `../circuit` is checked out at that tag. Built against
  Kotlin 2.4.10 / Compose 1.11.4, `minSdk` 23 — all compatible here. Ships as normal libraries plus a
  KSP processor, so no compiler-plugin coupling to Kotlin.
- **Metro 1.4.3** — released 2026-09-08, builds against Kotlin 2.4.20. Kotlin 2.4.20 is supported from
  Metro 1.2.0 onward per its
  [compatibility matrix](https://github.com/ZacSweers/metro/blob/main/docs/compatibility.md). Still
  smoke-test on a spike branch before migrating (Stage 3, Step 1).
- No Parcelize: Circuit 0.38.0 removed `Parcelable` from `Screen`/`PopResult`; navigation state
  persists through kotlinx-serialization — the serialization *plugin*, not the json artifact
  (`circuit-serialization` needs only serialization-core plus savedstate).

## Preserved throughout all three stages

Room schemas and migrations, the proto DataStore preference format, the GraphQL contracts, the
`yyyy-MM-dd.day-menu.json` disk cache format, Joda-Time in the domain model, Firebase setup, the
legacy-preference cleanup in `MenusApp`, the `en`/`fr` resource configuration, and the
Material 3-only UI with its `MenusTheme.colors` token layer.

Also: no location or identity APIs, and the day/meal-first `DayMenu` shape that exists so all courts
can be compared for one meal. Both are product constraints, not implementation details.
