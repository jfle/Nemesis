# Nemesis Player for Android

A native Android media player for TV boxes and tablets. It finds streams through **NemeStreams**, its built-in stream aggregator, plays them online in 4K, and downloads movies and episodes with Greek subtitles for watching anywhere without internet.

No Termux and no command line: install the APK and open the app.

## Features
- **NemeStreams:** add the manifest links of your stream addons (for example Comet, MediaFusion, StremThru, Meteor with a debrid key). Nemesis queries them together, removes duplicates and ranks the results for your device, audio language and subtitle fit.
- **Stream rules (5.0):** decide which streams you see, for online playback and downloads: instant (cached) links only, no cinema recordings, 3D, REMUX, Dolby Vision, HDR, HEVC or AV1, lowest and highest resolution, file-size limits for films and episodes, audio languages in priority order, preferred and blocked release groups, excluded and required keywords, ranking emphasis and result limits. Catalogue content (countries, original languages, anime) is editable too.
- **Set up from a phone or computer (4.9):** Settings › General shows a QR code, the device's address and a 6-digit code. Scan the code with a phone, or open the address on a computer and type the code, to use the full settings screens with a real keyboard.
- **Downloads tab:** your offline library as posters, with progress, resume bars, a storage bar and Smart Downloads.
- **Search tab:** popular rows and search (Cinemeta). Title pages have a **Download** button, a season picker, **Download season**, and download icons per episode.
- **Automatic quality:** *Standard* (720p), *Higher* (1080p), *Best* (4K) or *Best for this device*. It understands aggregator-style 4K UHD / QHD / FHD / HD badges and avoids VC-1, REMUX and (optionally) HEVC and DTS. You can also use **Choose quality** to pick a specific stream.
- **Background downloads:** a foreground service with a progress notification keeps them going with the screen off. They resume after network drops, retry, and check free space first.
- **Greek subtitles:** from OpenSubtitles, with AI translation as backup (DeepSeek, Gemini, other cloud providers or a local model). They're stored as UTF-8 `.el.srt` next to the video, and Windows-1253 / ISO-8859-7 files are converted.
- **Subtitle sync (2.2):** after each download the app queries OpenSubtitles again with the file's OpenSubtitles hash and size, then checks every Greek subtitle against a timing reference: a text track inside the MKV, or English subtitles matched to the same file (two agreeing when possible). Offsets and frame-rate stretches (25↔23.976/24, 29.97…) are corrected automatically. Without a reference, the subtitle's length is checked against the video. Wrong versions and unfinished AI translations are dropped, and the best subtitle becomes the default. Badges show the result: *Verified in sync*, *Auto-synced −2.5 s*, *Frame rate fixed 25→24 fps*, *Length matches*.
- **Players:** Media3 (ExoPlayer), VLC and mpv, with Greek subtitles on by default, resume, and a **Next episode** button. The **CC Subtitles** button picks between Greek versions and nudges timing by ±0.5 s. Both are remembered per title.
- **Library tab (2.4):** your library account's titles as a poster grid: watched ticks, progress bars, red counters for unwatched episodes, filters (Unwatched, In progress, Series, Movies, Downloaded) and sorting. Tap a poster to play or download the next episode, the next 5, or every unwatched one.
- **Watch history (2.3):** sign in to your library account and your watch history comes in. Home starts with **Continue watching**: movies you're part-way through, and the next unwatched episode of each series. Title pages mark watched episodes and **Up next**. **Download unwatched** skips episodes you've already seen. Whatever you finish or stop part-way in Nemesis Player is written back to the account, so your other devices know too.
- **Smart Downloads:** finish an episode and the next one downloads. Optionally, the watched episode is deleted.

## What's new in 5.1

- The built-in stream aggregator is now called **NemeStreams**, and the catalogue and metadata section **NeMedata** (Settings › Library account & NemeStreams).
- Neutral wording throughout the app: the account that syncs your library and watch history is the **library account**. Nothing changes in how it works, and existing sign-ins, settings and download jobs carry over.

## What's new in 5.0

- **Stream rules:** a new tab in Settings (see *Features*). All sources are debrid links, so seeders and torrent health are not used; *instant (cached) only* is the rule that matters. The stream picker says how many streams the rules left out. When no stream passes, it can list every stream with the broken rule marked, or show none; automatic play and Smart Downloads never take a stream that breaks a rule.

## What's new in 4.9

- **Set up from a phone or computer:** see *Features*. Signed-in browsers are listed on the TV and can be signed out one by one or all at once; the feature can be switched off on the TV only. The code changes after each use and every 10 minutes, five wrong codes lock pairing for a minute, and API keys are never shown in any browser.
- **AI subtitles:** DeepSeek and the other cloud providers are tried first, with the local model as backup; the local-first order can still be chosen.

## What's new in 4.2

- **Mini-series (complete):** a new row on Home, right after *Popular series*, and a new catalog in **Discover › Series**. It lists shows that are finished with a real ending (TMDB status *Ended*, not *Cancelled*), have a single season and at most 10 episodes. In Discover, the **Episodes** filter changes the limit to 6, 8, 12 or 15. Each poster shows the episode count next to the rating (for example *★ 7.9 · 8 ep*), and **Download season** on the title page downloads the whole series. Needs a TMDB API key in **Library account & NemeStreams**.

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
- **Sync that works.** A split-aware aligner (`SplitSync.kt`, alass-style) finds a constant delay, any frame-rate stretch (standard 25↔23.976 etc. *and* slow non-standard drift) and **different cuts**: TV/DVR ad breaks and extended scenes get one delay per part. A wrong subtitle is never "fixed": every part has to prove itself against chance.
- **The audio is the ground truth.** After a download the app listens to the **whole** audio track with a voice detector that adapts to quiet and loud scenes and ignores bass-heavy music. The English reference subtitle is first checked against the speech and corrected, then used to time the Greek ones. If it doesn't fit the video at all, the Greek subtitles are timed against the speech directly.
- **Local model: one check per session.** Before using a local model (LM Studio), the app does one quick TCP check of its port and remembers the answer (offline is re-checked after 3 minutes). Away from home, translation goes straight to your cloud providers instead of waiting on the PC for every batch. Settings shows the status.

### 3.0.2
- **Fast start on the quickest source:** before an automatic download starts, the top three sources are tested in parallel for about 4 seconds (time to first byte included) and the fastest is used, unless the best-ranked one is close.
- **Quicker switching:** a slow stream is judged after 20 s (was 45 s) on 10-second windows, and only when both the last window and the average since the start are too slow. Streams chosen by hand and finished files are never touched.

### 3.0.1
- **Every existing download is re-synced once** by the 3.0 engine (whole audio track, split-aware), one file at a time in the background. It's resumable, and a notice says when it's done.
- **Storage-aware downloads:** "Best for this device" downloads 4K on a 4K TV box only when the file fits comfortably (≈ a third of the free space for a film, 10% for an episode), otherwise 1080p.
- **Streaming is never limited by storage or by the quality setting** (now *Download quality*): it always picks the best the device can show (4K HDR/Dolby Vision on the 4K TV box, 1080p on the 11-inch tablet).

## Set up the built-in integrations

Install the APK, open Nemesis Player and allow **All files access** to use the existing download folder in internal storage. Typing is easiest from a phone or computer: see **Settings › General › Set up from phone or computer**.

In **Settings › Library account & NemeStreams**:

- **NemeStreams.** Add each direct stream provider's manifest link, or import an AIOStreams export file. The importer supports resolved links, custom providers, and Torrentio or TorBox presets with API keys in the export. For other presets, configure the provider directly and paste its manifest link. Providers must supply playable HTTP streams. Wrapper addons (AIOStreams and similar) can't be added: add their providers directly. A download left incomplete before an update may need a fresh stream.
- **NeMedata.** Add your TMDB API key or read access token for TMDB charts, regional streaming-service catalogs and localized title metadata. Set a country code and metadata language. Cinemeta supplies the default catalogs and episode information.
- **Greek Subtitles.** OpenSubtitles works immediately. Select a provider in **AI subtitles** to enable AI fallback for downloads and online playback. Online Greek tracks can be retimed on the device when a release-matched reference is available. Downloads also check timing against the finished video.

Use **Settings › Stream rules** to choose which streams NemeStreams shows.

Nemesis Player renews a saved ChatGPT session automatically. If OpenAI requires a new sign-in, Nemesis Player opens the browser for that account when the app is in the foreground. The renewed account stays in its saved cloud provider slot.

Open **Settings › Subtitles › AI subtitles › Translation history** for dates, elapsed times, and local and cloud usage from the last 100 translation runs. Open **Settings › About › Error log** to review up to 200 recent diagnostic events recorded on the device.

Connect your **library account** if you want to sync your library and watch history; addons are not taken from the account. Online playback still requires a network connection to your selected providers. Select **Sign in with QR code** to link the account from a phone; after you approve the connection, the TV loads your library and watch history.

Use **Settings › Subtitles** to set subtitle languages, the translation target and appearance. While a title is playing, **Subtitles** contains track selection, source translation, appearance and timing. For VLC, appearance changes apply when you next open playback.

With a Home Assistant server and an administrator access token configured in **Settings › Integrations**, Nemesis Player publishes playback, title, foreground app and remote activity sensors. The title and playback sensors include the current poster during playback. These states are republished when the TV reports activity.

To register an MQTT device and a separate poster image entity, configure the same MQTT broker on Home Assistant and in **Settings › Integrations** and enable discovery in Home Assistant. Existing Home Assistant events work with either setup.

Enable **Open Nemesis Player at startup** in **Settings › General** on devices that allow an app to open from the Android boot broadcast.

Use **Pin Nemesis Player to the screen** in **Settings › General** for a dedicated TV. Android controls whether screen pinning is available and provides the exit gesture.

To back up settings, open **Settings › General › Config Master** on the server and select **Make this the Config Master**. On a client, select a discovered server or leave the IP field empty for automatic discovery. Enter the server’s pairing key and select **Enroll this device**. A new client uploads its current settings and creates its own backup. Returning clients use their own saved copy, which they can also restore from the Config Master screen.

Nemesis saves the server's own settings and one encrypted backup per enrolled client in the server’s app-private `nemesis-settings-backups` folder. Each backup includes app settings, Home Assistant and MQTT credentials, update tokens, translation providers, and app-managed sign-ins. Each backup belongs to its original installation, which holds the key needed to restore it. Clients check for changes every five minutes while the app process is running. Older clients can continue using their existing manual pairing.

Automatic stream selection allows 4K. With the compatibility setting enabled, it skips labeled Dolby Vision and HDR formats the display does not advertise. Open the stream picker to make a manual choice.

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
