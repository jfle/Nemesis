# Developing AtlasMedia Player

How to build the app and how the code is organised. For installing and using the app, see [INSTALL.md](../INSTALL.md).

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
- `Library.kt` indexes the folders on disk. `Subtitles.kt` handles OpenSubtitles, release matching and encodings. `EmbeddedMetadata.kt` builds catalogs locally. `Browse.kt` queries the stream source (one AIOStreams-type add-on) and ranks results. `StreamRules.kt` holds the stream and catalogue rules.
- `LocalMedia.kt` is Local files: libraries on device storage, USB / SD and SMB shares (jcifs-ng), scanning and title matching, and the `/local/file/<library>/<path>` byte-range stream the players use.
- `NemesisAccount.kt` pairs with AtlasMedia Server and syncs the library through `:nemesis-core` (`NemesisClient`, `LibrarySync`, `LibraryItemTranslation`); `LibraryAccount.kt` is its facade and `History.kt` reads and writes watch history.
- `SubSync.kt` is the pure-Kotlin sync engine (SRT/VTT/ASS, OpenSubtitles hash, Matroska text-track reader, offset + frame-rate alignment). `SplitSync.kt` is the split-aware aligner (FFT cross-correlation + dynamic programming). `AudioSpeech.kt` finds speech in the audio. `SubSyncer.kt` runs them after downloads and writes `<video>.subsync.json`.
- `ReleaseInfo.kt` parses release names and ranks streams for the device and for subtitle fit. `DeviceProbe.kt` reads the screen and hardware decoders.
- `MainActivity.kt` shows the UI in a WebView. `PlayerActivity.kt`, `VlcPlayerActivity.kt` and `MpvPlayerActivity.kt` are the players, sharing `PlayerChrome.kt`.

## App versioning

The release version and Android build number are defined in `gradle.properties` as
`nemesisVersionName` and `nemesisVersionCode`. Increase the build number for every release.
Settings › About AtlasMedia Player reads both values from the running build.

Package id `gr.fletouris.nemesis`, deep-link scheme `nemesis://`, Home Assistant events
`nemesis_playback` / `nemesis_media` / `nemesis_activity`, and the shared download folder `AtlasMedia/`.

## Release signing

Android installs an update only when it is signed with the same key as the installed app, so every
published APK must come from the one release key. The key is never committed.

1. Create the key once and keep it backed up somewhere safe (losing it means users must uninstall to update):
   ```
   keytool -genkeypair -v -keystore nemesis-release.jks -alias nemesis -keyalg RSA -keysize 4096 -validity 36500
   ```
2. Next to `settings.gradle.kts`, create `keystore.properties` (git-ignored):
   ```
   storeFile=/absolute/path/to/nemesis-release.jks
   storePassword=…
   keyAlias=nemesis
   keyPassword=…
   ```
   or set `NEMESIS_KEYSTORE_FILE`, `NEMESIS_KEYSTORE_PASSWORD`, `NEMESIS_KEY_ALIAS`, `NEMESIS_KEY_PASSWORD`.
3. `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`. Publish it as
   `AtlasMediaPlayer-<version>.apk` on a GitHub release tagged `v<version>`; the in-app updater picks
   the latest release's `.apk` asset.

Without a configured key `assembleRelease` produces an unsigned APK, on purpose: a build signed with a
computer's own debug key cannot update installs made from another computer.
