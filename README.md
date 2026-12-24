# Aeri mobile

A native Android YouTube Music client written in Kotlin with Jetpack Compose and Media3. It is the mobile companion to the Aeri desktop app (formerly ytm-rs).

It runs on Android 8.0 and newer. The package name is still `io.github.grapedjuice.ytmrs`, so updates install over older builds.

## Building

You need JDK 17 or newer and the Android SDK (platform 37 and NDK 27.3.13750724). Point Gradle at the SDK with `sdk.dir` in `local.properties` or the `ANDROID_HOME` environment variable.

    ./gradlew assembleDebug
    ./gradlew assembleRelease
    ./gradlew :innertube:test :jam:test :link:test :cast:test testDebugUnitTest

The release build is signed with the key named in `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword). Without that file it falls back to the debug key, so it installs for testing but is not meant for publishing.

Last.fm scrobbling needs `YTM_LASTFM_API_KEY` and `YTM_LASTFM_API_SECRET` set in the environment at build time. A build without them leaves Last.fm off.

## Releasing

1. Set `appVersion` in `app/build.gradle.kts` to the new version and commit it.
2. Push a tag named for it, such as `v0.4.2`. The Release workflow builds the signed APK and creates a draft release with the APK, a SHA-256 checksum, and a build provenance attestation while the repository is public.
3. Review the draft, add the release notes, and publish it.

The app updates itself from this repository's published releases. It reads the tag (`vX.Y.Z`, or a prerelease tagged like `v0.6.0-nightly.20261223` for people who get test builds), the release notes, the `aeri-mobile-<version>-arm64-v8a.apk` asset, and the `.sha256` file beside it (or GitHub's own digest of the APK when there is no such file). It reads them without signing in, so the repository has to be public for the app to see its releases; until then it finds nothing newer. Every release must be signed with the same key: Android and the app both refuse an update signed with another one.

The build takes these repository secrets:

- `ANDROID_KEYSTORE_BASE64` (the keystore file, base64-encoded), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`: it fails without them.
- `LASTFM_API_KEY` and `LASTFM_API_SECRET`: without both it warns, and Last.fm is off in the APK.

Create a keystore with:

    keytool -genkeypair -v -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000

Encode the keystore for `ANDROID_KEYSTORE_BASE64` with `base64 -w0 release.jks`, or in PowerShell with `[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks"))`.

Running the workflow by hand from the Actions tab does a dry run: it builds and checks the APK and keeps it as a workflow artifact, but creates no release.

## Modules

- `app`: the Compose user interface and the app itself
- `innertube`: the YouTube Music API client and response parsing
- `jam`: listening together over the Jam relay
- `link`: the encrypted connection to Aeri on a computer
- `player`: playback, built on Media3
- `solver`: runs the stream challenge solver in an embedded QuickJS engine
