# Developing Nemesis Player

How to build the app and how the code is organised. For installing and using the app, see [INSTALL.md](INSTALL.md).

## Storage layout
```
<download folder>/
├── Movies/Inception (2010)/Inception (2010).mkv, .el.srt, poster.jpg, background.jpg, info.json
└── Series/Breaking Bad (2008)/info.json, poster.jpg
    └── Season 01/Breaking Bad - S01E01 - Pilot.mkv, .el.srt, .thumb.jpg
```

## Build
JDK 17+ and Android SDK (platform 36). Create `local.properties` with `sdk.dir=/path/to/android-sdk`, then:
```
./gradlew assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests (subtitle sync engine, stream rules, …)
```

## How it works
- `Core.kt` holds the app-wide services. `ApiServer.kt` is a local HTTP API on `127.0.0.1:7700` (NanoHTTPD) that serves the UI in `assets/web/`. `RemoteSetup.kt` serves the same screens to paired phone and computer browsers on port 7710.
- `Downloader.kt` handles the queue, resumable OkHttp downloads, the candidates store and watch progress. `DownloadService.kt` keeps downloads alive in the background.
- `Library.kt` indexes the folders on disk. `Subtitles.kt` handles OpenSubtitles, release matching and encodings. `EmbeddedMetadata.kt` builds catalogs locally. `Browse.kt` is NemeStreams: it aggregates stream providers and ranks results. `StreamRules.kt` holds the stream and catalogue rules.
- `LocalMedia.kt` is Local files: libraries on device storage, USB / SD and SMB shares (jcifs-ng), scanning and title matching, and the `/local/file/<library>/<path>` byte-range stream the players use.
- `LibraryAccount.kt` signs in to the library account; `History.kt` reads and writes its watch history.
- `SubSync.kt` is the pure-Kotlin sync engine (SRT/VTT/ASS, OpenSubtitles hash, Matroska text-track reader, offset + frame-rate alignment). `SplitSync.kt` is the split-aware aligner (FFT cross-correlation + dynamic programming). `AudioSpeech.kt` finds speech in the audio. `SubSyncer.kt` runs them after downloads and writes `<video>.subsync.json`.
- `ReleaseInfo.kt` parses release names and ranks streams for the device and for subtitle fit. `DeviceProbe.kt` reads the screen and hardware decoders.
- `MainActivity.kt` shows the UI in a WebView. `PlayerActivity.kt`, `VlcPlayerActivity.kt` and `MpvPlayerActivity.kt` are the players, sharing `PlayerChrome.kt`.

## App versioning

The release version and Android build number are defined in `gradle.properties` as
`nemesisVersionName` and `nemesisVersionCode`. Increase the build number for an app update
and keep the signing key consistent across updates to the same package. Settings → About
Nemesis Player reads both values from the running Android build.

The Android package id, the deep-link scheme, the Home Assistant event names and the download folder keep their original internal names, so updates install over existing installations and automations keep working.
