# StremiOffline for Android

A native Android app that gives your Stremio sources a **Netflix-style offline mode**. You download movies and episodes with Greek subtitles, then watch them anywhere without internet.

No Termux and no command line: install the APK and open the app.

## Features
- **Downloads tab:** your offline library as posters, with progress, resume bars, a storage bar and Smart Downloads.
- **Search tab:** popular rows and search (Cinemeta). Title pages have a **Download** button, a season picker, **Download season**, and download icons per episode.
- **Automatic quality:** *Standard* (720p), *Higher* (1080p) or *Best* (4K). It understands AIOStreams' 4K UHD / QHD / FHD / HD badges and avoids VC-1, REMUX and (optionally) HEVC and DTS. You can also use **Choose quality** to pick a specific stream from your source addons.
- **Background downloads:** a foreground service with a progress notification keeps them going with the screen off. They resume after network drops, retry, and check free space first.
- **Greek subtitles:** fetched from your subtitle addons (OpenSubtitles v3, AI-Greek-Subs, …). They're stored as UTF-8 `.el.srt` next to the video, and Windows-1253 / ISO-8859-7 files are converted. If an AI addon is still translating, the app checks again every minute.
- **Subtitle sync (2.2):** after each download the app asks the subtitle addons again with the file's OpenSubtitles hash and size, then checks every Greek subtitle against a timing reference: a text track inside the MKV, or English subtitles matched to the same file (two agreeing when possible). Offsets and frame-rate stretches (25↔23.976/24, 29.97…) are corrected automatically. Without a reference, the subtitle's length is checked against the video. Wrong versions and unfinished AI translations are dropped, and the best subtitle becomes the default. Badges show the result: *Verified in sync*, *Auto-synced −2.5 s*, *Frame rate fixed 25→24 fps*, *Length matches*.
- **Native ExoPlayer:** plays MKV, MP4 and HEVC/H.264, with Greek subtitles on by default, resume, and a **Next episode** button. The **CC Subtitles** button picks between Greek versions and nudges timing by ±0.5 s. Both are remembered per title.
- **Library tab (2.4):** your whole Stremio library as a Netflix-style poster grid: watched ticks, progress bars, red counters for unwatched episodes, filters (Unwatched, In progress, Series, Movies, Downloaded) and sorting. Tap a poster to play or download the next episode, the next 5, or every unwatched one.
- **Watch history (2.3):** your Stremio watch history comes in through your sign-in. The Search tab starts with **Continue watching**: movies you're part-way through, and the next unwatched episode of each series. Title pages mark watched episodes and **Up next**. **Download unwatched** skips episodes you've already seen.  Whatever you finish or stop part-way in StremiOffline is written back to your Stremio account, so Stremio on the TV knows too.
- **Smart Downloads:** finish an episode and the next one downloads. Optionally, the watched episode is deleted.

## What's new in 3.0 — the perfect-experience release
- **Best picture for *this* device.** New default quality **Best for this device**: the app reads the screen and the hardware decoders at start. On an 11-inch Galaxy Tab S10 Lite (2112×1320 LCD, no HDR, HEVC/H.264/VP9 in hardware, no AV1, no DTS) it picks **1080p SDR HEVC/H.264**. 4K is wasted storage on that screen, HDR looks washed out, Dolby Vision profile 5 shows green/purple, and AV1 and DTS have no hardware decoder there.
- **Streams are chosen for subtitles too.** Each stream is scored by its source (**WEB-DL > BluRay > WEBRip > REMUX > TV/DVR > DVD > cinema recordings**) *and* by whether OpenSubtitles has a subtitle in your language made for that release (same group / source / service / edition, fps). The stream list shows the source and a green ✓ when a subtitle fits. Why both: for titles from ~2015 on, most Greek and English subtitles are timed to WEB-DL at 23.976 fps, but for older films many Greek subtitles were made for DVD rips (25 fps), so a blanket "prefer WEB-DL" can pick a stream no Greek subtitle fits.
- **Real subtitles first, AI second.** OpenSubtitles v3 is always asked first, then other subtitle addons, then AI addons. Within OpenSubtitles, the subtitle made for your release comes first and cinema-recording timings come last. Each saved subtitle's release and fps go to `<video>.subsmeta.json`.
- **Sync that works.** A new split-aware aligner (`SplitSync.kt`, alass-style, the same engine as the Pi addon) finds a constant delay, any frame-rate stretch (standard 25↔23.976 etc. *and* slow non-standard drift) and **different cuts**: TV/DVR ad breaks and extended scenes get one delay per part. A wrong subtitle is never "fixed": every part has to prove itself against chance.
- **The audio is the ground truth.** After a download the app listens to the **whole** audio track (not 6 short samples) with a better voice detector that adapts to quiet and loud scenes and ignores bass-heavy music. The English reference subtitle is first checked against the speech and corrected, then used to time the Greek ones. If it doesn't fit the video at all, the Greek subtitles are timed against the speech directly.
- **Local model: one check per session.** Before using the free local model (LM Studio), the app does one quick TCP check of its port and remembers the answer (offline is re-checked after 3 minutes). Away from home, translation goes straight to your cloud providers in order instead of waiting on the PC for every batch. Settings shows the status.

### 3.0.2
- **Fast start on the quickest source:** before an automatic download starts, the top three sources are tested in parallel for about 4 seconds (time to first byte included) and the fastest is used, unless the best-ranked one is close.
- **Quicker switching:** a slow stream is judged after 20 s (was 45 s) on 10-second windows, and only when both the last window and the average since the start are too slow. Streams chosen by hand and finished files are never touched.

### 3.0.1
- **Streaming inside StremiOffline** puts your Pi addon's track first: the real OpenSubtitles subtitle already retimed to your release (a stream can't be synced against its audio on the device). Plain OpenSubtitles is used only when the Pi doesn't answer.
- **Downloads** always keep the Pi's version too, next to OpenSubtitles, and re-checks use the release name recorded at download time.
- **Every existing download is re-synced once** by the 3.0 engine (whole audio track, split-aware), one file at a time in the background. It's resumable, and a notice says when it's done.
- **Storage-aware downloads:** "Best for this device" downloads 4K on a 4K TV box only when the file fits comfortably (≈ a third of the free space for a film, 10% for an episode), otherwise 1080p.
- **Streaming is never limited by storage or by the quality setting** (now *Download quality*): it always picks the best the device can show (4K HDR/Dolby Vision on the 4K TV box, 1080p on the 11-inch tablet).

## Install
1. Download [StremiOffline-3.2.0.apk](https://github.com/jfle/StremiOffline/releases/download/v3.2.0/StremiOffline-3.2.0.apk) and open it on your Android device. To update over USB, run `adb install -r StremiOffline-3.2.0.apk`.
2. Open **StremiOffline** and allow **All files access** when asked. That puts downloads in *Internal storage › StremiOffline*.
3. Go to **Settings › Stremio account & sources** and tap **Sign in with Stremio**. Your installed addons are imported automatically:
   - stream addons (e.g. **AIOStreams**) become download sources
   - subtitle addons (e.g. **AI-Greek-Subs**, OpenSubtitles) provide Greek subtitles, with Greek-specific ones asked first

   The list re-syncs every time the app starts. Only Stremio's sign-in token is stored, never your password. Under *Extra links* you can add addons that aren't in your Stremio account.

## Storage layout (shared with the earlier Termux version)
```
StremiOffline/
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
- `Library.kt` indexes the folders on disk. `Subtitles.kt` handles subtitle addons and encodings. `Browse.kt` handles Cinemeta, streams and the automatic quality pick.
- `SubSync.kt` is the pure-Kotlin sync engine (SRT/VTT/ASS, OpenSubtitles hash, Matroska text-track reader, offset + frame-rate alignment). `SplitSync.kt` is the split-aware aligner (FFT cross-correlation + dynamic programming). `AudioSpeech.kt` finds speech in the audio. `SubSyncer.kt` runs them after downloads and writes `<video>.subsync.json`.
- `ReleaseInfo.kt` parses release names and ranks streams for the device and for subtitle fit. `DeviceProbe.kt` reads the screen and hardware decoders.
- `MainActivity.kt` shows the UI in a WebView. `PlayerActivity.kt` is the Media3 ExoPlayer player.

Stremio itself can't install this as an addon: Stremio 2.x only accepts HTTPS addons with a publicly trusted certificate, and that can't exist for 127.0.0.1.

## App versioning

The release version and Android build number are defined in `gradle.properties` as
`stremiVersionName` and `stremiVersionCode`. Increase the build number for an app update
and keep the signing key consistent across updates to the same package. Settings → About
StremiOffline reads both values from the running Android build.
