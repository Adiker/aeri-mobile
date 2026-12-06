# ytm-rs mobile

A native Android YouTube Music client written in Kotlin with Jetpack Compose and Media3. It is the mobile companion to the ytm-rs desktop app.

## Building

You need JDK 17 or newer and the Android SDK (platform 37 and NDK 27.3.13750724). Point Gradle at the SDK with `sdk.dir` in `local.properties` or the `ANDROID_HOME` environment variable.

    ./gradlew assembleDebug
    ./gradlew assembleRelease
    ./gradlew testDebugUnitTest

The release build is signed with the key named in `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword). Without that file it falls back to the debug key, so it installs for testing but is not meant for publishing.

## Modules

- `app`: the Compose user interface and the app itself
- `innertube`: the YouTube Music API client and response parsing
- `player`: playback, built on Media3
- `solver`: runs the stream challenge solver in an embedded QuickJS engine
