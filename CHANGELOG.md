# Changelog

Download releases from [GitHub Releases](https://github.com/jfle/Nemesis/releases).

## 6.1.1

Nemesis now follows the Stremio add-on model: it ships no content sources or unofficial sign-ins, and it supports the same add-on types Stremio does (streams, subtitles, catalogs), installed from each add-on's own link.

- **Stream providers come only from install links you add.** Importing a stream-source export adds the manifest addresses it contains. Entries that only hold service credentials are no longer turned into add-on links; open that add-on's own configure page and paste the install link it gives you.
- **AI translation uses official API keys.** The built-in ChatGPT plan and Grok plan sign-ins are removed, along with the sign-in tokens they stored. Add an OpenAI or xAI API key instead. "Own server (OpenAI-compatible)" now also accepts plain http on your home network.
- **Stremio catalog add-ons.** Add-ons that serve movie or series catalogs show them in Discover under Add-ons, with their genres and endless scrolling. Stream and subtitle add-ons already worked from their install link, including `stremio://` links.

## 6.1.0: first public release

Nemesis Player is the media player built for Home Assistant homes. Highlights of this first public release:

- **Nemesis Server pairing** by QR code: library, continue watching, watched episodes, resume points, watchlist, favorites, ratings, calendar and new-episode alerts, synced live across every screen, with automatic home and remote addresses.
- **Home Assistant integration**: sensors with MQTT discovery, `nemesis_playback`, `nemesis_media` and `nemesis_activity` events, and `nemesis://` links to open or play any title.
- **Three playback engines** (Media3, VLC, mpv) with automatic fallback, FFmpeg audio decoders, frame-rate matching, tunneled 4K HDR, intro skipping and casting.
- **Discover and NemeStreams**: regional catalogues, endless browsing, and ranked streams with Stream rules.
- **Downloads** with Smart Downloads, Prepare for trip, Wi-Fi only, overnight hours, storage limit and simultaneous downloads.
- **Subtitles** matched to your release, synced to the speech, and translated from any language by up to 10 AI providers.
- **Local files and SMB shares**, **set up from your phone**, **Config Master**, **My Apps**, dark and light themes.
- **First start follows your device** for language, subtitle language and catalogue region, and **in-app updates** come from signed releases.

See the [README](README.md) for every feature.
