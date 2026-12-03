# Apollo Auto / Apollo II

Android local music player with device and USB/SD folder libraries, playlists,
Media3 playback, Android Auto browsing and a Compose visualizer gallery.

This public source snapshot contains the v110 radio test build.
See [PUBLIC_EXPORT_NOTES.md](PUBLIC_EXPORT_NOTES.md) for retained asset exclusions.
The APK is a debug-signed development prerelease.

## Music library

Cached catalogs remain available on startup. Apollo reads MediaStore indexed
audio and identifies removable volumes when Android exposes their storage
metadata. Android can also present one shared catalog. Settings → Library shows
the sources and offers optional folder access if the Android picker is available.
A stopped initial scan retains its latest checkpoint and restarts traversal
when the app reopens.

## Build

Use JDK 17+ and Android SDK 34. Set ANDROID_HOME or a local, untracked
local.properties with sdk.dir. Then run:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:lintDebug
```

Debug package: com.apolloauto.player.radio, Android 8.0/API 26 or newer.
Do not uninstall an existing app merely to install a development build; signing
certificates must match for an in-place update. No signing keys are distributed.

## Verification limits

The v110 build passed 93 JVM tests. Android 11 emulator qualification covered
a synthetic library with 10,002 tracks, including a removable FAT volume.
Hardware startup time, USB behavior and uninterrupted playback require testing
on the intended radio while parked. Lint has an existing missing Android Auto
voice-search intent-filter error; it is not suppressed.

## License and attribution

Original Apollo copyright/license: [LICENSE](LICENSE).
Retained third-party notices: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Read the export notes for excluded font and MusicDNA adaptation.
