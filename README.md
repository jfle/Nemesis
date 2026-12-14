<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="AtlasMedia Player logo">
</p>

<h1 align="center">AtlasMedia Player</h1>

<p align="center">
  <b>The media player built for Home Assistant homes.</b><br>
  A cinematic player for Android TV and tablets, with your library on your own server and every screen part of your smart home.
</p>

<p align="center">
  <a href="https://github.com/jfle/Nemesis/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/jfle/Nemesis?label=download&color=7c4dff"></a>
  <img alt="Home Assistant" src="https://img.shields.io/badge/Home%20Assistant-native-18bcf2">
  <img alt="Android TV and Google TV" src="https://img.shields.io/badge/Android%20TV%20%7C%20Google%20TV-supported-4285f4">
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3ddc84">
</p>

<p align="center">
  <img src="docs/screenshots/home.jpg" width="900" alt="AtlasMedia Player home screen on a TV">
</p>

---

## Why AtlasMedia

**Home Assistant is the hub, not an afterthought.** AtlasMedia has two halves that work as one:

- **[AtlasMedia Server](https://github.com/jfle/Nemesis-Server)**, a Home Assistant add-on, keeps every profile's library, watch history, resume points, watchlist, ratings and lists on your own machine. You install it from the Add-on Store and it needs no configuration.
- **AtlasMedia Player** on every TV and tablet pairs with it by QR code and picks up exactly where any other screen stopped.

Then the house joins in. Every player shows up in Home Assistant with live sensors, sends play, pause and stop events your automations can react to, and takes commands back. Dim the lights when a film starts, pause when the doorbell rings, see what's on every screen from your dashboard.

**No cloud account. No subscription. Nothing leaves your home** unless you switch on remote access, and then only over HTTPS to your own server.

## What it does

### A player that feels like a cinema
- **Designed for the remote first**, with a dark cinematic look (light theme too), large type and focus that never gets lost. It works just as well with touch on a tablet.
- **Three engines:** Media3 (ExoPlayer), VLC and mpv. You can pick per device, and it falls back automatically when a format won't play.
- **Up next** countdown, intro and recap skipping, resume on any screen, and a Watch Next row on Google TV.
- **Best for this device:** it reads the screen and the hardware decoders, so a 1080p tablet never fetches 4K it can't show and a 4K HDR TV gets the best it can play.

### Your library, everywhere
- **Profiles** for everyone in the house, each with their own library, history, watchlist, favorites and ratings.
- **Continue watching** synced in seconds. Changes made while a device was unreachable are sent in order when it's back.
- **Release calendar and new-episode bell** for the series you follow.
- **Home and away:** the player uses your home address and switches to your remote address on its own when you leave. It handles Home Assistant Cloud, a DynDNS name or a public IP, and pins self-signed certificates.

### Discover and watch
- **Discover** films and series by catalogue, genre, year, rating, streaming service and trends, with endless scrolling that keeps your place.
- **Streams from your AIOStreams instance**: connect one AIOStreams link and it brings the results of every add-on you configured there; AtlasMedia picks the best file for your device, audio language and subtitle fit. **Stream rules** let you choose exactly what's allowed: instant only, resolution, HDR / Dolby Vision, codec, size, audio language, release group and keywords.
- **Categories** such as Reality, Speed and Restoration, plus your own.

### Downloads for the road
- Download a film, an episode, a whole season or the next unwatched episodes. Downloads run in the background, resume after drops and check free space first.
- **Smart Downloads** fetch the next episode when you finish one, and can delete the watched one.
- **Prepare for trip** queues the next episodes of everything you're watching. You can limit downloads to Wi-Fi, overnight hours or a storage budget.

### Subtitles that actually fit
- Subtitles matched to your exact release, then **synced to the speech** in the audio. It handles constant delays, frame-rate stretches and cut ad breaks. A wrong subtitle is dropped, never "fixed".
- **Any language in, your language out.** When nobody made a subtitle in your language, the best one in any language is translated by the AI provider you choose, from cloud services to a model on your own computer.
- **Appearance** with a live preview: size, colour, background and outline, for every engine.

### Your own files
- Play videos from the device, USB drives, SD cards and **network shares** on a PC or NAS. Local libraries are recognised, given posters and synced like everything else.

### Set up from your phone
- Scan a QR code on the TV and every settings screen opens on your phone or computer, with a real keyboard. API keys are never shown in a browser.
- **Config Master** keeps an encrypted backup of every device's settings and syncs them across the house.
- **My Apps** puts your other Android apps in the AtlasMedia menu, with PIN-protected hidden apps.

## Home Assistant, in detail

| You get | How |
|---|---|
| **Shared library and history** | AtlasMedia Server add-on, installed from the Add-on Store. TVs pair by QR code; approval happens in the AtlasMedia panel or on a phone signed in to Home Assistant. |
| **A console in the sidebar** | Library, Discover, history, lists, ratings, calendar, devices and import, signed in as your Home Assistant user. |
| **Sensors per screen** | `sensor.<device>_playback_status`, `_current_title` (with poster), `_foreground_app`, `_last_remote_or_touch_activity`, plus an `image` entity for the current poster through MQTT discovery. |
| **Events for automations** | `nemesis_playback` (playing, paused, stopped), `nemesis_media` (other apps' playback) and `nemesis_activity` (remote and touch). |
| **Control** | Play, pause and stop through the Android TV integration. Open any title with `nemesis://play/movie/<imdb-id>` or `nemesis://play/series/<imdb-id>:<season>:<episode>`. |

```yaml
# Dim the living room when a film starts
triggers:
  - trigger: event
    event_type: nemesis_playback
    event_data: { state: playing, device: Living Room TV }
actions:
  - action: light.turn_on
    target: { area_id: living_room }
    data: { brightness_pct: 10 }
```

Sensors follow the device name, not its IP address, so they survive DHCP changes.

## Every feature

<details open>
<summary><b>Playback</b></summary>

- Three engines: **Media3 (ExoPlayer)**, **VLC** and **mpv**, chosen per device, with **automatic fallback** to the next engine at the same position when a file won't play.
- **FFmpeg audio decoders** for DTS, TrueHD, E-AC-3 and other formats a TV box can't decode itself, plus **audio passthrough** to your receiver.
- **Match frame rate** to the display, **tunneled playback** for smoother 4K HDR on TV boxes, and a guard against HDR formats the screen can't show.
- **Resume anywhere**, **Up next** countdown with adjustable timing, **binge mode**, **intro and recap skipping** with Undo, and seek steps you choose with **progressive seeking** when you hold the remote.
- **Cast** to a Chromecast or Google TV, including subtitles.
- **Trailers**, cast and crew, IMDb ratings and genres on every title page.
</details>

<details open>
<summary><b>Library and sync (with AtlasMedia Server)</b></summary>

- **Profiles** with their own library, continue watching, per-episode watched marks, resume points, **watchlist**, **favorites**, **ratings (1–10)** and lists.
- **Live sync**: changes from another TV or from the server console appear within seconds. An **outbox** queues changes while the server is unreachable and replays them in order.
- **Release calendar** and a **new-episode bell**, plus optional Android notifications for new episodes.
- **QR pairing** with no typing on the TV. Each device has its own revocable session, and tokens are stored in the Android Keystore.
- **Automatic address switching** between home network, Home Assistant Cloud, DynDNS or public IP. Self-signed certificates are **pinned** by fingerprint.
- **Categories** (Reality, Speed, Restoration, Auctions & storage, Science & nature, or your own, filled by keywords or by hand).
</details>

<details open>
<summary><b>Discover and streams</b></summary>

- **MetaData TMDB** catalogues: popular and trending, TMDB charts, **regional streaming-service catalogues**, localized titles and artwork, a **complete mini-series** row, genres, years, decades and ratings.
- **Endless Discover** that loads as you scroll and returns you to the same place.
- **AIOStreams as the stream source**: paste the install link of your AIOStreams instance once. AIOStreams combines your add-ons; AtlasMedia **ranks its results for your device, audio language and subtitle fit**, with an **Instant only** switch for cached links.
- **Stream rules**: cached only, resolution, HDR / Dolby Vision, REMUX, HEVC / AV1, file size, audio languages, release groups and keywords, for playback and downloads.
- **Prefer compatible files** so the TV gets formats it decodes in hardware.
- **Search**, including **voice search** from the Google TV remote, and a **Watch Next** row on the Google TV home screen.
</details>

<details open>
<summary><b>Downloads</b></summary>

- Download a **film, an episode, a season, the next 5 unwatched or everything unwatched**, in the background with the screen off.
- **Resumable** downloads that **switch to a faster source** when one is slow, check free space first, and pick a quality that fits your storage.
- **Smart Downloads** (next episode on finish, optional delete of watched ones) and **Prepare for trip**.
- **Wi-Fi only**, **overnight hours**, **storage limit** and **simultaneous downloads** settings.
- A **Downloads** tab with posters, progress and a storage bar, saved in a normal folder you can see in a file manager.
</details>

<details open>
<summary><b>Subtitles</b></summary>

- **Release-matched** subtitles from OpenSubtitles and more (group, source, edition, frame rate, file hash).
- **Audio-based sync** after a download: the whole audio track is analysed and every cue is aligned to the speech, including frame-rate stretches (25 ↔ 23.976) and cut ad breaks. Badges show *Verified in sync*, *Auto-synced −2.5 s* or *Frame rate fixed*.
- **Translation from any language** with up to **10 ordered AI providers** using your own API key: OpenAI, Claude, Gemini, xAI Grok, DeepSeek, Mistral, Groq, Together, Cerebras, Fireworks, OpenRouter, or a **local model** on your own computer. A **translation history** is kept, and you can also **translate with Claude Pro** by exporting and importing an SRT.
- **Preferred source languages**, how many subtitles to keep per language, and an option to show the source subtitle while a translation is prepared.
- **Appearance** with live preview (size, colour, background, edges), and **per-title timing nudges** of ±0.5 s that are remembered.
</details>

<details open>
<summary><b>Local files</b></summary>

- Play from **internal storage, USB, SD cards and SMB shares** (Windows PCs, NAS).
- **Local libraries** recognise films and series from file and folder names, add posters, and keep progress synced like streamed titles. Use **Fix match** when a title is wrong, or **browse folders** to play anything.
</details>

<details open>
<summary><b>Home Assistant and the smart home</b></summary>

- **AtlasMedia Server add-on**: zero-configuration install from the Add-on Store, a sidebar console signed in through Home Assistant, a **web player** in the browser, **remote access** (HTTPS with rate limits and lock-outs), JSON **export** and a one-time **library import** from an existing setup.
- **Sensors** per screen (playback status, current title with poster, foreground app, last remote or touch activity) with **MQTT discovery** and a poster image entity.
- **Events** `nemesis_playback`, `nemesis_media` and `nemesis_activity`, plus `nemesis://` links to open or play any title from an automation.
- **Media watcher** reports what other apps on the TV are playing, and **Remote watcher** reports remote and touch activity. Both are optional.
</details>

<details open>
<summary><b>Setup, control and comfort</b></summary>

- **Set up from phone or computer** by QR code and rotating 6-digit code, limited to your home network, with signed-in browsers listed and revocable on the TV.
- **Config Master**: encrypted settings backups for every device, kept in sync across the house.
- **My Apps** puts other Android apps in the menu, with **PIN-protected hidden apps**.
- **Open at startup** and **screen pinning** for a dedicated TV.
- **Dark, light or system theme**, **interface zoom** from 60 to 130 %, English and Greek interface, posters with or without titles, and blurred artwork for unwatched episodes.
- **First start follows your device**: language, subtitle language and catalogue region are set for you.
- **In-app updates** from signed GitHub releases, optionally automatic, plus a **diagnostics log** for support.
</details>

## Under the hood

- **Native Android (Kotlin)** with a TV-first web interface served from inside the app. The interface is built for 10-foot legibility, full D-pad focus order and touch.
- **`nemesis-core`**: a platform-neutral Kotlin library for the server client (token refresh with rotation, error mapping, retry-after), endpoint racing, library translation and the watched-episode codec. It is covered by unit tests and ready for other platforms.
- **Pure-Kotlin subtitle engine**: SRT, VTT and ASS parsing, the OpenSubtitles hash, a Matroska text-track reader, FFT cross-correlation with dynamic programming for split-aware sync, and voice-activity detection for speech timing.
- **Security**: server tokens in the Android Keystore and excluded from backups and Config Master, AI keys sealed with a Keystore key, server traffic in plain HTTP only on private networks (HTTPS everywhere else), certificate pinning for self-signed remote servers, and setup pages restricted to the home network.
- **AtlasMedia Server**: TypeScript on Node 24 with SQLite. Watch history is append-only, so nothing is ever silently overwritten. It ships as a Home Assistant add-on with an OpenAPI contract.

## Screenshots

| | |
|---|---|
| ![Title page with episodes](docs/screenshots/title-series.jpg) | ![Discover](docs/screenshots/discover.jpg) |
| **Title pages:** watched marks, watchlist, favorites, your rating and per-episode downloads. | **Discover:** endless catalogues with filters and instant-only browsing. |
| ![Library](docs/screenshots/library.jpg) | ![Server](docs/screenshots/server.jpg) |
| **Library:** continue watching and saved titles synced from your server. | **Server:** pairing, home and remote addresses, and sync status. |
| ![Home Assistant integration](docs/screenshots/settings-integrations.jpg) | ![Subtitles](docs/screenshots/settings-subtitles.jpg) |
| **Integrations:** Home Assistant events, sensors and MQTT discovery. | **Subtitles:** your language, translation sources and appearance. |

_Titles and artwork shown are fictional._

## Get started

1. **Install AtlasMedia Server:** in Home Assistant open Settings › Add-ons › Add-on Store › ⋮ › Repositories, add `https://github.com/jfle/Nemesis-Server`, then install and start **AtlasMedia Server**.
2. **Install the player:** download `AtlasMediaPlayer-x.y.z.apk` from [Releases](https://github.com/jfle/Nemesis/releases/latest) onto your TV box or tablet.
3. **Pair:** open **Settings › AtlasMedia Server & stream source**, enter your Home Assistant address and scan the QR code with your phone.
4. **Add your AIOStreams link** from your phone with **Settings › General › Set up from phone or computer**.

The step-by-step guide, including TV boxes without a browser, is in **[INSTALL.md](INSTALL.md)**.

## Requirements

- Android 10 or later on ARM (arm64-v8a or armeabi-v7a): Android TV and Google TV boxes and sticks, tablets and phones.
- Home Assistant OS or Supervised for [AtlasMedia Server](https://github.com/jfle/Nemesis-Server). Without the server, streaming, downloads and local files still work, but nothing syncs.
- Something to watch: your own AIOStreams instance, your own files, or both. AtlasMedia does not include, host or provide any content.
- Optional: a free TMDB key (richer catalogues), an AI provider (subtitle translation), an MQTT broker (sensor discovery).

## Updates

AtlasMedia checks this repository's releases and installs updates from inside the app (Settings › About). Every release is signed with the same key, so updates keep your settings. See the [CHANGELOG](CHANGELOG.md).

## Legal

AtlasMedia Player is a media player. It does not host, index, provide or distribute any films, series or other content, and it ships without any stream providers. You add your own sources, and you are responsible for having the right to access and download what you watch.

## License

AtlasMedia Player is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License version 3](LICENSE) or (at your option) any later version. It comes with no warranty. Third-party components and their licenses, plus an additional permission for the Google Cast libraries, are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Credits

<img src="docs/tmdb-logo.svg" alt="TMDB" height="24">

This product uses the TMDB API but is not endorsed or certified by TMDB. Metadata and images come from [The Movie Database (TMDB)](https://www.themoviedb.org). Streaming availability is provided by [JustWatch](https://www.justwatch.com).

## For developers

Building, architecture and release signing: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).
