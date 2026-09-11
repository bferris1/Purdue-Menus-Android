# Purdue Menus Android

This is an Android app that displays menus for Purdue University dining courts.

## Building

Use JDK 17 or newer, Android SDK 37, and Android Studio Quail 4 (2026.1.4)
or newer for AGP 9.4 IDE sync. The Gradle wrapper selects Gradle 9.7.1.
The app requires Android 6.0 (API 23) or newer because of current AndroidX
dependencies. The target SDK remains 34; updating target-specific platform
behavior is a separate migration.

Local builds require the ignored `keystore.properties` file (keys `keyAlias`,
`keyPassword`, and `storePassword`) and `app/google-services.json`. Release
packaging also requires `app/androidkey.jks`.

```sh
./gradlew help
./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
./gradlew connectedDebugAndroidTest  # requires an emulator or device
```

The build uses AGP's built-in Kotlin, the matching Kotlin Compose compiler
plugin, KSP for Room/Hilt, and the Compose and Firebase BOMs. BuildConfig is
enabled in the app module; the removed global BuildConfig property must not
be restored. Firebase uses the main artifacts instead of retired KTX artifacts.

Protobuf and protoc stay together on 3.25.9: Protobuf 4.x duplicates descriptor
classes bundled by Firebase's `protolite-well-known-types`. Recheck this
compatibility before upgrading that pair. Compose icons have a separate
explicit dependency because current Material no longer brings them in.

Upgrade validation (2026-09-10): Gradle configuration and build task graph,
12 JVM tests, debug APK, instrumentation APK, and release R8 shrinking passed.
Lint passed with 0 errors and 141 warnings. Device tests and signed release
packaging were not run.

## GraphQL locations and menus

Apollo Kotlin 5.1.0 is configured for
`https://api.hfs.purdue.edu/menus/v3/GraphQL`. Hilt provides a singleton
`ApolloClient` using the shared OkHttp client, including its timeout
and debug logging. Consumers can constructor-inject
`com.apollographql.apollo.ApolloClient`.

`MenuRepository` refreshes locations using `GetDiningCourts.graphql`, and
`MenuDownloader` fetches daily menus with `GetDiningCourtMenu.graphql`. The
Retrofit service and v2 response models have been removed. The GraphQL `diningCourts`
list includes the same dining courts, Quick Bites, and On-the-GO locations as
v2 (all 12 locations matched during live verification on 2026-09-10).

Purdue currently encodes each GraphQL ID as Base64(`DiningCourt:<LocationId>`).
The repository validates and decodes this format to retain existing Room keys,
preserving user ordering and hidden settings through the existing insert-ignore
behavior. This is a verified server convention, not a GraphQL guarantee. An
unexpected ID format, duplicate ID, null list/entry, transport failure, or
GraphQL error rejects the refresh before database writes. A successful empty
list is treated as authoritative, matching the previous synchronization behavior.
Nullable formal names fall back to the location name. This operation needs no
custom scalar adapters, authentication, or Apollo cache.

Daily menus use one concurrent request per requested location, passing its
legacy `LocationId` and an ISO date to `diningCourtByLocationId`. Apollo maps
`Date`, `DateTimeOffset`, and `Guid` to strings; the downloader converts timestamps
to Joda local times in `America/Indiana/Indianapolis`, independent of the device
time zone. Meal names (including Late Lunch) and the existing status strings
are retained. Unknown statuses are treated as unavailable.

Items use `displayName`, the v2-compatible `itemId` for favorites, and the
`Vegetarian` trait of type `Preference`. Missing traits do not mark an item as
vegetarian; a nullable station name becomes an empty name. Live comparison of
Earhart and Windsor on 2026-09-10 and Ford on 2026-09-12 matched 314 item entries
by meal/station/ID, display name, and vegetarian flag, including Late Lunch and
a closed dinner.

HTTP/GraphQL errors, missing court/menu data, and malformed timestamps fail that
location's request. Other successful locations still display; when all requests
fail, the repository retains its cached menu. A successful empty meal list is
valid. Cancellation propagates without caching an empty result. The downloader
returns the existing `DayMenu` model directly, so the JSON cache, UI, favorites,
and seven-day background prefetch use the same format as before.

The full API schema is checked in at `app/src/main/graphql/schema.graphqls`.
Refresh it explicitly, then review and commit the schema changes:

```sh
./gradlew :app:downloadMenusApolloSchemaFromIntrospection
```

Normal builds use the checked-in schema and do not download it or contact the
GraphQL endpoint. Add additional `.graphql` operation files under
`app/src/main/graphql/`. The `menus` service generates Kotlin models in
`com.moufee.purduemenus.api.graphql`; run generation explicitly with:

```sh
./gradlew :app:generateMenusApolloSources
```

Generation is also integrated into compilation. Generated build output should
not be committed.

<a href='https://play.google.com/store/apps/details?id=com.moufee.purduemenus&pcampaignid=MKT-Other-global-all-co-prtnr-py-PartBadge-Mar2515-1'>
<img width="200" alt='Get it on Google Play' src='https://play.google.com/intl/en_us/badges/images/generic/en_badge_web_generic.png'/></a>

It was created to address several issues with the official Purdue Mobile Menus app:
- The official app required identity, location, and phone permissions (and used the old permission system)
- The official app used GPS continuously, even after the app was closed, causing significant battery drain
- The design makes it inconvenient to compare menus between dining courts for a given day
