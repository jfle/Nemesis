# Changelog

Download releases from [GitHub Releases](https://github.com/jfle/Nemesis/releases).

## 6.2.1

- Nemesis Player is now licensed under the **GNU GPL version 3 or later**. Third-party licenses and an additional permission for the Google Cast libraries are in THIRD_PARTY_NOTICES.md and ship with the app.
- **TMDB credit**: Settings › About and the catalog settings show the TMDB logo and notice ("This product uses the TMDB API but is not endorsed or certified by TMDB").

## 6.2.0

- **AIOStreams is the stream source.** Nemesis now connects to one AIOStreams instance instead of mixing several stream add-ons itself. Set up your add-ons and debrid service in AIOStreams and paste its install link under Settings › Nemesis Server & stream source. If you had several stream add-ons, only the first is kept: replace it with your AIOStreams link.
- The import of AIOStreams export files is removed; paste the instance's install link instead.

## 6.1.1

Nemesis follows the Stremio add-on model: it ships no content sources or unofficial sign-ins. Stream add-ons and aggregators are added from each add-on's own install link.

- **Stream providers come only from install links you add.** Importing a stream-source export adds the manifest addresses it contains. Entries that only hold service credentials are no longer turned into add-on links; open that add-on's own configure page and paste the install link it gives you.
- **Stream aggregators such as AIOStreams are supported.** Paste the install link of the AIOStreams instance you configured; it works like any other stream add-on next to your existing ones.
- **AI translation uses official API keys.** The built-in ChatGPT plan and Grok plan sign-ins are removed, along with the sign-in tokens they stored. Add an OpenAI or xAI API key instead. "Own server (OpenAI-compatible)" now also accepts plain http on your home network.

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
