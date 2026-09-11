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

## GraphQL migration setup

Apollo Kotlin 5.1.0 is configured for
`https://api.hfs.purdue.edu/menus/v3/GraphQL`. Hilt provides a singleton
`ApolloClient` using the same OkHttp client as Retrofit, including its timeout
and debug logging. Future consumers can constructor-inject
`com.apollographql.apollo.ApolloClient`.

The app still uses the existing Retrofit webservice exclusively. No GraphQL
operations or consumers are included, and constructing the client makes no
requests. Custom scalar adapters, caching, authentication, and conversion to
domain models are deferred until migration.

The full API schema is checked in at `app/src/main/graphql/schema.graphqls`.
Refresh it explicitly, then review and commit the schema changes:

```sh
./gradlew :app:downloadMenusApolloSchemaFromIntrospection
```

Normal builds use the checked-in schema and do not download it or contact the
GraphQL endpoint. Add future `.graphql` operation files under
`app/src/main/graphql/`. The `menus` service generates Kotlin models in
`com.moufee.purduemenus.api.graphql`; run generation explicitly with:

```sh
./gradlew :app:generateMenusApolloSources
```

Generation is also integrated into compilation. With no operations yet, no
query models are expected. Generated build output should not be committed.

<a href='https://play.google.com/store/apps/details?id=com.moufee.purduemenus&pcampaignid=MKT-Other-global-all-co-prtnr-py-PartBadge-Mar2515-1'>
<img width="200" alt='Get it on Google Play' src='https://play.google.com/intl/en_us/badges/images/generic/en_badge_web_generic.png'/></a>

It was created to address several issues with the official Purdue Mobile Menus app:
- The official app required identity, location, and phone permissions (and used the old permission system)
- The official app used GPS continuously, even after the app was closed, causing significant battery drain
- The design makes it inconvenient to compare menus between dining courts for a given day
