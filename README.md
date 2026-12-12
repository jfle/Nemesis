<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="Nemesis Player logo">
</p>

<h1 align="center">Nemesis Player</h1>

<p align="center">
  <b>The media player for Android TV and tablets that works just as well offline.</b><br>
  Stream in 4K, download for the road, and get subtitles that are actually in sync.
</p>

<p align="center">
  <a href="https://github.com/jfle/Nemesis/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/jfle/Nemesis?label=download&color=7c4dff"></a>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3ddc84">
  <img alt="Android TV and Google TV" src="https://img.shields.io/badge/Android%20TV%20%7C%20Google%20TV-supported-4285f4">
  <img alt="Home Assistant" src="https://img.shields.io/badge/Home%20Assistant-integrated-18bcf2">
</p>

<p align="center">
  <img src="docs/screenshots/home.jpg" width="900" alt="Nemesis Player home screen on a 4K TV">
</p>

---

## Why Nemesis Player

Most media apps stop working when the internet does, and treat subtitles as an afterthought. Nemesis Player was built the other way round.

- **Offline is a first-class mode.** Download a film, a season or "the next 5 unwatched", in the background, with the screen off. Your downloads have their own tab with posters, progress and a storage bar, and they play on a plane exactly like they do at home.
- **Subtitles that fit the video you have.** Nemesis picks streams *for* subtitle fit, then listens to the whole audio track after a download and re-times every subtitle to the speech: constant delays, frame-rate stretches (25↔23.976) and even TV cuts with ad breaks. A wrong subtitle is never "fixed"; it's dropped.
- **AI translation as a backup, not a gimmick.** If no subtitle exists in your language, Nemesis translates a matching one with the provider you choose (DeepSeek, Gemini, other cloud providers or a local model on your own PC), and checks the result against the original timing.
- **You decide what you see.** Stream rules filter by cached-only, resolution, HDR / Dolby Vision, codec, file size, audio language, release group and keywords, for online playback and downloads alike.
- **Your own files, too.** Point Nemesis at a folder on the device, a USB drive, an SD card or a network share on your PC or NAS. It recognises your films and series, adds posters, and plays them with the same subtitles, players and watch progress as everything else.
- **Picture tuned to the screen in front of you.** "Best for this device" reads the display and the hardware decoders, so a 1080p tablet doesn't download 4K it can't show and a 4K TV gets the best it can play.
- **Set it up from your phone.** Scan a QR code on the TV and use every settings screen with a real keyboard. No more typing API keys with a remote.
- **Part of your smart home.** Native Home Assistant sensors and events let you dim the lights when a film starts, pause from an automation, or see what's on every TV (see [Home Assistant](#home-assistant)).
- **Your library on your own server.** Pair with [Nemesis Server](https://github.com/jfle/Nemesis-Server), a free Home Assistant add-on, and every TV and tablet shares one library, watch history and resume point per profile. No cloud account, and nothing leaves your home unless you turn on remote access.
- **One app for the living room.** My Apps puts your other Android apps on the Nemesis menu, with PIN-protected hidden apps, and Config Master backs up and syncs settings across every Nemesis device in the house.

## Screenshots

| | |
|---|---|
| ![Quick actions](docs/screenshots/quick-actions.jpg) | ![Title page](docs/screenshots/title-page.jpg) |
| **Quick actions:** continue, pick an episode, download the next unwatched, all from Home. | **Title pages:** cast, ratings, per-episode streams, watched marks and download buttons. |
| ![Library](docs/screenshots/library.jpg) | ![Discover](docs/screenshots/discover.jpg) |
| **Library:** continue watching, saved titles, filters and sorting. | **Discover:** catalogs and streaming services, with genre, year, rating and sort filters and an Instant only switch for cached debrid links. |
| ![Downloads](docs/screenshots/downloads.jpg) | ![Stream rules](docs/screenshots/stream-rules.jpg) |
| **Downloads:** your offline library, free space and Smart Downloads. | **Stream rules:** choose exactly which streams are allowed. |
| ![Set up from phone or computer](docs/screenshots/remote-setup.jpg) | ![Home Assistant](docs/screenshots/home-assistant.jpg) |
| **Remote setup:** scan the code and configure from your phone. | **Integrations:** Home Assistant sensors, events and remote control. |
| ![Local files](docs/screenshots/local-files.jpg) | ![Subtitles](docs/screenshots/subtitles.jpg) |
| **Local files:** your own films and series from the device, USB or a network share. | **Subtitles:** languages, translation and appearance for every player. |

## Features

### Watch
- **Stream in 4K** with automatic selection, or pick a specific stream from a ranked list that shows source, quality and subtitle fit.
- **NemeStreams**, the built-in aggregator: add your stream providers once; Nemesis queries them together, removes duplicates and ranks the results for your device, audio language and subtitles.
- **NeMetaData** catalogues: TMDB charts, regional streaming-service catalogues, localized titles and artwork, a **complete mini-series** row (finished, single-season shows), and an episode **calendar**.
- **Three players:** Media3 (ExoPlayer), VLC and mpv, with resume, a **Next episode** countdown and per-title subtitle choices.
- **Nemesis Server sync:** library, continue watching, watched episodes, resume points, watchlist, favorites and ratings sync through your own server, even after time offline (changes wait and are sent in order). Pair by scanning a QR code; at home the player uses the home address and away it switches to your remote address on its own.
- **Profiles, calendar and alerts:** each person has their own profile; a release calendar and a new-episode bell show what's coming for the series you follow.
- **Google TV integration:** a Watch Next row on the home screen, voice search from the remote, and optional start-at-boot or screen pinning for a dedicated TV.

### Download
- **Download a film, an episode, a season, the next 5 unwatched, or everything unwatched.**
- **Background downloads** keep running with the screen off, resume after network drops, retry, and check free space first.
- **Smart Downloads:** finish an episode and the next one downloads; optionally the watched one is deleted.
- **Fast-source switching:** the quickest of the top sources is chosen up front, and a slow download switches to a faster stream automatically (finished files are never touched).
- **Storage-aware quality:** downloads 4K only when it fits comfortably; streaming is never limited by storage.

### Local files and libraries
- **Play your own videos** from internal storage, USB drives, SD cards and **SMB network shares** (Windows PCs, NAS boxes), in any of the three players.
- **Local libraries:** add a folder as a library of films, series or both. Nemesis scans it, recognises titles from file and folder names (`The.Matrix.1999.1080p.mkv`, `Show S01E02`, `Show/Season 1/02.mkv`), and shows them with posters, a Continue watching row and a Movies / Series grid.
- **Same experience as streams:** online subtitles in your language, watch progress synced to your Nemesis Server, and the full title page with cast and details.
- **Fix a match** by searching for the right title, and **browse folders** to play any file, matched or not.

### Subtitles
- **Native subtitles first** from OpenSubtitles, matched to your exact release (group, source, edition, frame rate).
- **Audio-based sync** after every download: the whole audio track is analysed and every subtitle is aligned to the speech. Badges show the result: *Verified in sync*, *Auto-synced −2.5 s*, *Frame rate fixed 25→24 fps*.
- **Any language in, your language out:** when nobody made a subtitle in your language, the best one in any other language is translated (same release first, then matching frame rate, then your preferred languages) with up to 10 ordered AI providers, plus a translation history.
- **Subtitle appearance** with live preview: size, colour, background and outline, for every player.
- **Fine control while watching:** switch between versions and nudge timing by ±0.5 s; both are remembered per title.

### Control
- **Stream rules** for online playback and downloads (cached only, resolution, HDR / Dolby Vision, REMUX, HEVC / AV1, size limits, audio languages, release groups, keywords).
- **Set up from a phone or computer** with a QR code and a rotating 6-digit code. API keys are never shown in a browser.
- **Config Master:** one device keeps an encrypted settings backup for every enrolled device and keeps them in sync.
- **My Apps** with hidden apps behind a 4-digit PIN.
- **Multi-language interface.**

## Home Assistant

Nemesis Player reports what every screen in the house is doing, and Home Assistant can control it back. Add your Home Assistant address, a long-lived access token and a device name in **Settings › Integrations**.

**Sensors** (one set per device, named after the device):

| Entity | What it shows |
|---|---|
| `sensor.<device>_playback_status` | `playing`, `paused` or `stopped` |
| `sensor.<device>_current_title` | The film or episode on screen, with its poster during playback |
| `sensor.<device>_foreground_app` | The app in the foreground, including apps opened from My Apps |
| `sensor.<device>_last_remote_or_touch_activity` | When the remote or touchscreen was last used |
| `image.<device>_current_media_poster` | The current poster, as an image entity (with MQTT discovery) |

**Events** for automations: `nemesis_playback` (play, pause, stop), `nemesis_media` and `nemesis_activity`. For example: dim the living-room lights when playback starts and bring them back on pause.

**Control from Home Assistant:** Play, Pause and Stop through the Android TV integration, open a title directly with `nemesis://play/movie/<imdb-id>` or `nemesis://play/series/<imdb-id>:<season>:<episode>`, or open the My Apps page.

Sensors are tied to the device name, not its IP address, so they survive DHCP changes. With an MQTT broker, Nemesis also registers itself through MQTT discovery. Details: [INSTALL.md › Home Assistant](INSTALL.md#8-home-assistant-sensors-and-control-optional).

## Get started

1. **Install Nemesis Server** on Home Assistant: add `https://github.com/jfle/Nemesis-Server` in the Add-on Store and install it ([guide](https://github.com/jfle/Nemesis-Server/blob/main/INSTALL.md)).
2. **Download** `NemesisPlayer-x.y.z.apk` from [Releases](https://github.com/jfle/Nemesis/releases/latest) and install it on your TV box or tablet.
3. **Pair:** open **Settings › Nemesis Server & NemeStreams**, enter your Home Assistant machine's address and scan the QR code with your phone.
4. **Add your stream providers** from your phone with **Settings › General › Set up from phone or computer**.

Full step-by-step instructions, including installing on a TV box without a browser: **[INSTALL.md](INSTALL.md)**.

## Requirements

- Android 10 or later on an ARM device (arm64-v8a or armeabi-v7a): Android TV / Google TV boxes and sticks, Android tablets and phones.
- [Nemesis Server](https://github.com/jfle/Nemesis-Server) 1.2.4 or later for library and watch-history sync (a Home Assistant add-on). Without it, downloads, local files and streaming still work.
- Something to watch: your own stream providers (manifest links), your own video files, or both. Nemesis Player does not include, host or provide any content.
- Optional: a TMDB API key (catalogues and mini-series), an AI provider key (subtitle translation), Home Assistant sensors (smart-home automations).

## What's new

**6.1 is the first public release.** It installs as its own app (`gr.fletouris.nemesis`), picks your language and country on first start, and comes with this guide. See [CHANGELOG.md](CHANGELOG.md).

## Legal

Nemesis Player is a media player. It does not host, index, provide or distribute any films, series or other content, and it ships without any stream providers. You add your own sources and you are responsible for making sure you have the right to access and download what you watch. Film and series titles and artwork in the screenshots belong to their respective owners and are shown only to illustrate the app's interface.

## For developers

Building from source, architecture and versioning: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).
