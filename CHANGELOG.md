# Changelog

Download releases from [GitHub Releases](https://github.com/jfle/Nemesis/releases).

## 6.1.1

- **AI translation uses official API keys only.** The ChatGPT plan and Grok plan sign-ins are removed, along with any sign-in tokens they stored on the device. If you used one, add an OpenAI or xAI API key under Settings → AI subtitles; other providers keep working unchanged.
- **Stream source import no longer builds add-on links.** Importing a stream-source export now adds only the manifest addresses you configured yourself. Presets that only stored service credentials are skipped and counted as such.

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
