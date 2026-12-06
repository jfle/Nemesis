# Nemesis Player for Android

A native Android app that gives your Stremio sources a **Netflix-style offline mode**. You download movies and episodes with Greek subtitles, then watch them anywhere without internet.

No Termux and no command line: install the APK and open the app.

## Features
- **Downloads tab:** your offline library as posters, with progress, resume bars, a storage bar and Smart Downloads.
- **Search tab:** popular rows and search (Cinemeta). Title pages have a **Download** button, a season picker, **Download season**, and download icons per episode.
- **Automatic quality:** *Standard* (720p), *Higher* (1080p) or *Best* (4K). It understands AIOStreams' 4K UHD / QHD / FHD / HD badges and avoids VC-1, REMUX and (optionally) HEVC and DTS. You can also use **Choose quality** to pick a specific stream from your configured providers.
- **Background downloads:** a foreground service with a progress notification keeps them going with the screen off. They resume after network drops, retry, and check free space first.
- **Greek subtitles:** from OpenSubtitles with optional AI translation. They're stored as UTF-8 `.el.srt` next to the video, and Windows-1253 / ISO-8859-7 files are converted.
- **Subtitle sync (2.2):** after each download the app queries OpenSubtitles again with the file's OpenSubtitles hash and size, then checks every Greek subtitle against a timing reference: a text track inside the MKV, or English subtitles matched to the same file (two agreeing when possible). Offsets and frame-rate stretches (25↔23.976/24, 29.97…) are corrected automatically. Without a reference, the subtitle's length is checked against the video. Wrong versions and unfinished AI translations are dropped, and the best subtitle becomes the default. Badges show the result: *Verified in sync*, *Auto-synced −2.5 s*, *Frame rate fixed 25→24 fps*, *Length matches*.
- **Native ExoPlayer:** plays MKV, MP4 and HEVC/H.264, with Greek subtitles on by default, resume, and a **Next episode** button. The **CC Subtitles** button picks between Greek versions and nudges timing by ±0.5 s. Both are remembered per title.
- **Library tab (2.4):** your whole Stremio library as a Netflix-style poster grid: watched ticks, progress bars, red counters for unwatched episodes, filters (Unwatched, In progress, Series, Movies, Downloaded) and sorting. Tap a poster to play or download the next episode, the next 5, or every unwatched one.
- **Watch history (2.3):** your Stremio watch history comes in through your sign-in. The Search tab starts with **Continue watching**: movies you're part-way through, and the next unwatched episode of each series. Title pages mark watched episodes and **Up next**. **Download unwatched** skips episodes you've already seen. Whatever you finish or stop part-way in Nemesis Player is written back to your Stremio account, so Stremio on the TV knows too.
- **Smart Downloads:** finish an episode and the next one downloads. Optionally, the watched episode is deleted.

## What's new in 4.2

- **Mini-series (complete):** a new row on Home, right after *Popular series*, and a new catalog in **Discover › Series**. It lists shows that are finished with a real ending (TMDB status *Ended*, not *Cancelled*), have a single season and at most 10 episodes. In Discover, the **Episodes** filter changes the limit to 6, 8, 12 or 15. Each poster shows the episode count next to the rating (for example *★ 7.9 · 8 ep*), and **Download season** on the title page downloads the whole series. Needs a TMDB API key in **Account & sources**.

## What's new in 4.1

- **My Apps:** a new menu page with shortcuts to your other Android apps, for example Greek TV Lite. Add, remove and reorder them in **Settings › My Apps**, which lists every app installed on the device and has a search box. Select a tile to open the app (on Google TV boxes the TV version of the app opens). An app that is later uninstalled stays greyed out until you remove it. Home Assistant can open the My Apps page.
- **Hidden apps (4.1.1):** set a 4-digit PIN in **Settings › My Apps › Hidden apps**, then hide any of your apps with the crossed-eye button. Hidden apps disappear everywhere (the My Apps page, the settings lists, even the list of apps on the device) until the PIN is typed. Type it on the PIN pad (lock icon on My Apps), or press the 4 digits on the remote's number keys while on My Apps. They lock again when you press **Lock**, leave My Apps / Settings, open an app, or after 15 minutes. After 5 wrong tries the PIN pad waits 60 seconds. Only a salted hash of the PIN is stored. Removing the PIN makes every hidden app visible again.

## What's new in 4.0

- Select a title in **Discover** to preview its artwork and summary, open its trailer, save it to your library, or open the full title.
- Open a downloaded movie or episode's download options and select **Retry subtitle translation** to find the source again, translate it and check the timing against the copy on the device. Existing tracks remain available when a provider fails to finish. See the result in **Download activity**.
- For **Claude Pro**, select **Translate with Claude Pro** from a download's options. Attach the exported text in Claude, then import or paste the completed Greek SRT. Nemesis Player checks that the result matches the exported subtitle's cue timing and adds it as another track.

## What's new in 3.0 — the perfect-experience release
- **Best picture for *this* device.** New default quality **Best for this device**: the app reads the screen and the hardware decoders at start. On an 11-inch Galaxy Tab S10 Lite (2112×1320 LCD, no HDR, HEVC/H.264/VP9 in hardware, no AV1, no DTS) it picks **1080p SDR HEVC/H.264**. 4K is wasted storage on that screen, HDR looks washed out, Dolby Vision profile 5 shows green/purple, and AV1 and DTS have no hardware decoder there.
- **Streams are chosen for subtitles too.** Each stream is scored by its source (**WEB-DL > BluRay > WEBRip > REMUX > TV/DVR > DVD > cinema recordings**) *and* by whether OpenSubtitles has a subtitle in your language made for that release (same group / source / service / edition, fps). The stream list shows the source and a green ✓ when a subtitle fits. Why both: for titles from ~2015 on, most Greek and English subtitles are timed to WEB-DL at 23.976 fps, but for older films many Greek subtitles were made for DVD rips (25 fps), so a blanket "prefer WEB-DL" can pick a stream no Greek subtitle fits.
- **Real subtitles first, AI second.** The app looks for a native track in OpenSubtitles and can translate a matching English track as a fallback. Within OpenSubtitles, the subtitle made for your release comes first and cinema-recording timings come last. Each saved subtitle's release and fps go to `<video>.subsmeta.json`.
- **Sync that works.** A new split-aware aligner (`SplitSync.kt`, alass-style, the same engine as the Pi addon) finds a constant delay, any frame-rate stretch (standard 25↔23.976 etc. *and* slow non-standard drift) and **different cuts**: TV/DVR ad breaks and extended scenes get one delay per part. A wrong subtitle is never "fixed": every part has to prove itself against chance.
- **The audio is the ground truth.** After a download the app listens to the **whole** audio track (not 6 short samples) with a better voice detector that adapts to quiet and loud scenes and ignores bass-heavy music. The English reference subtitle is first checked against the speech and corrected, then used to time the Greek ones. If it doesn't fit the video at all, the Greek subtitles are timed against the speech directly.
- **Local model: one check per session.** Before using the free local model (LM Studio), the app does one quick TCP check of its port and remembers the answer (offline is re-checked after 3 minutes). Away from home, translation goes straight to your cloud providers in order instead of waiting on the PC for every batch. Settings shows the status.

### 3.0.2
- **Fast start on the quickest source:** before an automatic download starts, the top three sources are tested in parallel for about 4 seconds (time to first byte included) and the fastest is used, unless the best-ranked one is close.
- **Quicker switching:** a slow stream is judged after 20 s (was 45 s) on 10-second windows, and only when both the last window and the average since the start are too slow. Streams chosen by hand and finished files are never touched.

### 3.0.1
- **Every existing download is re-synced once** by the 3.0 engine (whole audio track, split-aware), one file at a time in the background. It's resumable, and a notice says when it's done.
- **Storage-aware downloads:** "Best for this device" downloads 4K on a 4K TV box only when the file fits comfortably (≈ a third of the free space for a film, 10% for an episode), otherwise 1080p.
- **Streaming is never limited by storage or by the quality setting** (now *Download quality*): it always picks the best the device can show (4K HDR/Dolby Vision on the 4K TV box, 1080p on the 11-inch tablet).

## Set up the built-in integrations

Install the APK, open Nemesis Player and allow **All files access** to use the existing download folder in internal storage.

In **Settings › Account & sources**:

- **AIOStreams.** Add each direct stream provider's manifest link, or import an AIOStreams JSON export. The importer supports resolved links, custom providers, and Torrentio or TorBox presets with API keys in the export. For other presets, configure the provider directly and paste its manifest link. Providers must supply playable HTTP streams. The app combines results and ranks them for your device, preferred audio and subtitle fit. A download left incomplete before the update needs a fresh stream.
- **AIOMetadata.** Add your TMDB API key or read access token for TMDB charts, regional streaming-service catalogs and localized title metadata. Set a country code and metadata language. Cinemeta supplies the default catalogs and episode information.
- **Greek Subtitles.** OpenSubtitles works immediately. Select a provider in **AI subtitles** to enable AI fallback for downloads and online playback. Online Greek tracks can be retimed on the device when a release-matched reference is available. Downloads also check timing against the finished video.

Nemesis Player renews a saved ChatGPT session automatically. If OpenAI requires a new sign-in, Nemesis Player opens the browser for that account when the app is in the foreground. The renewed account stays in its saved cloud provider slot.

Open **Settings › Subtitles › AI subtitles › Translation history** for dates, elapsed times, and local and cloud usage from the last 100 translation runs. Open **Settings › About › Error log** to review up to 200 recent diagnostic events recorded on the device.

Connect your Stremio account if you want to sync your library and watch history. The app ignores installed Stremio add-ons and old add-on links. Online playback still requires a network connection to your selected providers.

Open **Settings › Account & sources › Sign in with QR code** to link Stremio from a phone. After you approve the connection, the TV can load your library and watch history.

Use **Settings › Subtitles** to set subtitle languages, the translation target and appearance. While a title is playing, **Subtitles** contains track selection, source translation, appearance and timing. For VLC, appearance changes apply when you next open playback.

With a Home Assistant server and an administrator access token configured in **Settings › Integrations**, Nemesis Player publishes playback, title, foreground app and remote activity sensors. The title and playback sensors include the current poster during playback. These states are republished when the TV reports activity.

To register an MQTT device and a separate poster image entity, configure the same MQTT broker on Home Assistant and in **Settings › Integrations** and enable discovery in Home Assistant. Existing Home Assistant events work with either setup.

Enable **Open Nemesis Player at startup** in **Settings › General** on devices that allow an app to open from the Android boot broadcast.

Use **Pin Nemesis Player to the screen** in **Settings › General** for a dedicated TV. Android controls whether screen pinning is available and provides the exit gesture.

To back up settings, open **Settings › General › Config Master** on the server and select **Make this the Config Master**. On a client, select a discovered server or leave the IP field empty for automatic discovery. Enter the server’s pairing key and select **Enroll this device**. A new client uploads its current settings and creates its own backup. Returning clients use their own saved copy, which they can also restore from the Config Master screen.

Nemesis saves the server's own settings and one encrypted backup per enrolled client in the server’s app-private `nemesis-settings-backups` folder. Each backup includes app settings, Home Assistant and MQTT credentials, update tokens, translation providers, and app-managed sign-ins. Each backup belongs to its original installation, which holds the key needed to restore it. Clients check for changes every five minutes while the app process is running. Older clients can continue using their existing manual pairing.

Automatic stream selection allows 4K. With the compatibility setting enabled, it skips labeled Dolby Vision and HDR formats the display does not advertise. Open the stream picker to make a manual choice.

## Storage layout (shared with the earlier Termux version)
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
./gradlew testDebugUnitTest    # subtitle sync engine tests (parsing, hash, MKV tracks, alignment)
```

## How it works
- `Core.kt` holds the app-wide services. `ApiServer.kt` is a local HTTP API on `127.0.0.1:7700` (NanoHTTPD) that serves the UI in `assets/web/`.
- `Downloader.kt` handles the queue, resumable OkHttp downloads, the candidates store and watch progress. `DownloadService.kt` keeps downloads alive in the background.
- `Library.kt` indexes the folders on disk. `Subtitles.kt` handles OpenSubtitles, release matching and encodings. `EmbeddedMetadata.kt` builds catalogs locally. `Browse.kt` aggregates stream providers and ranks results.
- `SubSync.kt` is the pure-Kotlin sync engine (SRT/VTT/ASS, OpenSubtitles hash, Matroska text-track reader, offset + frame-rate alignment). `SplitSync.kt` is the split-aware aligner (FFT cross-correlation + dynamic programming). `AudioSpeech.kt` finds speech in the audio. `SubSyncer.kt` runs them after downloads and writes `<video>.subsync.json`.
- `ReleaseInfo.kt` parses release names and ranks streams for the device and for subtitle fit. `DeviceProbe.kt` reads the screen and hardware decoders.
- `MainActivity.kt` shows the UI in a WebView. `PlayerActivity.kt` is the Media3 ExoPlayer player.


## App versioning

The release version and Android build number are defined in `gradle.properties` as
`stremiVersionName` and `stremiVersionCode`. Increase the build number for an app update
and keep the signing key consistent across updates to the same package. Settings → About
Nemesis Player reads both values from the running Android build.
