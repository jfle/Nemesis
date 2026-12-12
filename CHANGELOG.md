# Changelog

What changed in each Nemesis Player release. Download releases from [GitHub Releases](https://github.com/jfle/Nemesis/releases).

## 6.0.3

- Back from a title opened in Discover returns to the same catalog, filters, loaded posters and focused title.

## 6.0.2

- **Reach your server from anywhere** with a DynDNS name or a static public IP: Settings › Server now has a home network address and a remote address side by side. The player uses the home address when it answers and switches to the remote one on its own when you're away (and back again), and shows which address is in use. Remote addresses always use HTTPS.
- **Servers with their own certificate:** if the remote address uses a self-signed certificate, the player shows its fingerprint once; after you confirm it matches the one your server shows, only that exact certificate is trusted for that address, and a changed certificate is refused. "Forget certificate" lets you confirm a new one.

## 6.0.1

- Titles your server knows only by their TMDB id (including watched titles outside the library) now appear: the player reads the IMDb id under the name the server actually sends (`imdb_id`), and a title it couldn't match is tried again after a day instead of never. Unmatched titles saved by 6.0.0 are looked up again on the first start.

## 6.0.0

- **Nemesis Server replaces the Stremio account.** Pair the player with your own Nemesis Server by scanning a QR code with your phone (nothing is typed on the TV; tablets can approve on the same device). Library, watch history, Continue watching and resume points sync through the server, also offline (changes wait and are sent once, in order). The server is reached on the home network, through Home Assistant Cloud or any address you add, whichever answers first. The old Stremio sign-in is removed from the device and never sent anywhere.
- **Watchlist, favorites and ratings** on every title page, a **Your Watchlist** row and a **new-episodes bell** on Home, and the release calendar from the server. Changes made on another device or in the server's web console show up live.
- **Subtitles in any language get translated.** When no subtitle exists in your language, the best available one in any language is translated (same release first, then matching frame rate, then your preferred languages). Timing checks and "a wrong subtitle is dropped, never fixed" stay.
- **New look, TV first.** Dark cinematic design with a light theme option, ambient artwork light, redesigned subtitle menus and appearance with live preview. The menu is now an overlay, so pages use the whole screen.
- **Remote control:** Up and Down stay inside the episodes column (and any side panel); Discover loads more titles on its own as you reach the end, keeping your place.

## 5.5.0

- **Categories are part of Discover and the Library.** Movies and Series stay as media types; a new **Categories** strip sits beside them with **Reality**, **Speed**, **Restoration**, **Auctions & storage** and **Science & nature**. A title can belong to several categories: Baggage Battles is Reality and Auctions; Pimp My Ride is Reality and Speed; Restoration Garage is Reality, Speed and Restoration.
- **Make your own categories.** Settings › Categories (or the Categories link on Discover) creates a category with a name, description and optional keywords. Add any title from its page with **Add to category**; the Library category filter and the Discover strip update immediately. Keywords let TMDB fill the category automatically; titles added by hand are always kept first.

## 5.4.9

- Everything in 5.4.8, with a new version number so installed players pick it up through the in-app updater. 5.4.8 had already been published under that number, so devices on it were told they were up to date.
- The Library's **Reality** and **Science Fun** categories and the **three-minute test-stream** rule described below were added after 5.4.8 was tagged, and are included here.

## 5.4.8

- **The Library can be filtered by Reality and Science Fun.** Titles whose genres include Reality-TV are grouped under **Reality**, and titles marked Sci-Fi under **Science Fun**, next to Movies and Series in the Type filter. A title's genres are read from its downloaded info.json when the file is on the device, then remembered in `genres.json`, so the categories do not need the network after the first look. Reality wins when a title is both.
- **Test streams no longer count as watched.** Anything played for less than three minutes is treated as a development test: the resume point is dropped, it leaves Continue watching and the Library's watched state, and its record is cleared from the Stremio account history too. The downloaded files stay untouched. A title watched past three minutes, marked watched, or watched through is never affected.
- **mpv no longer fights the TV's refresh rate on Xiaomi/Amlogic boxes.** 4.7 made mpv follow Android's display refresh estimate with `video-sync=display-resample`. On some boxes that estimate says 23.976 Hz while the TV actually presents at 23.3–23.8 Hz, so mpv mistimed frames and audio, especially at the start of a 4K stream. mpv is back on its audio clock, as in 4.2; frame-rate matching still switches the TV to the right refresh rate. 4K HEVC remains heavy on 2 GB boxes; 1080p H.264 is still the smoothest choice there.
- **Streaming no longer stutters while subtitles are timed automatically.** Automatic subtitle timing used to read an online stream a second time, competing with the player on 2 GB boxes (measured: 38 dropped frames in the first 20 s on a 1080p HEVC stream). Automatic checks now stay for downloaded files; for streams, **Sync with the sound** in the subtitle menu still works manually and uses the same audio analysis.

## 5.4.7

- **Stopping playback takes you to the movie's or series' details page.** Leaving the player no longer drops you on Home (or wherever you started playing from, such as Discover, Search, Library or Downloads). You land on the title's details page, as in Stremio, with the episode list for a series. Back from there returns to the page you started from. This also works on TV boxes where Android closes the app in the background while the player runs.

## 5.4.6

- **Translate from any subtitle you choose.** In the player, Subtitles › Find subtitles › Translate a source subtitle now lists every subtitle found, in any language (up to 4 per language), with your Translate from languages first. Automatic translation still uses only your Translate from languages.
- **Translate the subtitles inside the video, whenever you want.** While streaming, Find subtitles has a new **Translate the subtitles inside the video** option. It lists the video's built-in text subtitle tracks (any language, forced ones too) and translates the one you pick while you watch, without the confirmation pop-up. Works for text subtitles in MKV videos. The automatic last-resort offer is unchanged.

## 5.4.5

- **Watch status is back on posters and in the title sheet.** Discover, Home and Search posters show a green tick for a movie or series you have watched, and an eye with a progress bar for one in progress (movie % or episodes watched). Opening a title from any of them shows the status under its details (Watched, 45% watched, 12 watched / 20). Marking watched or unwatched updates the posters at once.

## 5.4.4

- **Subtitle timing (automatic and manual) works again in the Media3 player.** With passthrough off, Media3 1.8 still sent Dolby audio (E-AC3) undecoded to the TV, so the speech check heard nothing and never finished (the same tap feeds intro detection). The sound is now decoded on the box whenever passthrough is off. Media3 is now the player on all devices.

## 5.4.3

- **Automatic subtitle timing on more streams (VLC and mpv).** The automatic check listens to streams up to 12 Mbit/s (was 8, which silently left out most 1080p web releases, e.g. a 3 GB 44-minute episode). Above that, a message says so and points to Sync with the sound; the Subtitle sync log records every skipped check and why.

## 5.4.2

- **Meteor's 🌩️ links count as cached again.** 5.4.1 treated them as not cached, so "cached only" hid valid streams (Clarkson's Farm showed only blocked links). A check confirmed AllDebrid serves Meteor's 🌩️ files at once; Meteor returns uncached results as browser links, which are never used. Discover's ⚡ Instant check follows the same rule.

## 5.4.1

- **Built-in subtitles can be translated while streaming, as a last resort.** When no subtitle in your language exists and there is no subtitle file to translate, but the video has subtitles built in in one of your Translate from languages, Nemesis asks first: translating them means reading the video a second time over the network (extra Wi-Fi, possible buffering on a slow connection). If you agree, it reads only the next few minutes ahead of you, translates in batches and switches to your language within seconds; the built-in subtitle shows until then. Works with Media3, VLC and mpv for text subtitles in MKV videos.
- **Cheaper DeepSeek translations.** DeepSeek's thinking mode (on by default, billed as output) is now switched off for subtitle translation, which needs no reasoning; each batch costs only its translated text.

## 5.4

- **Discover redesigned for the remote.** One strip picks what to browse (Movies or Series, then a catalog, with streaming services and Factual TV grouped in the same strip); a second strip narrows it with **Genre, Year, Rating and Sort** buttons. Every control is a button you move through with left/right, and each filter opens a short list. No more drop-downs or a hidden Filters box.
- **Genre and sorting on every catalog that supports them**: Popular, Top rated, New releases, Greek, Limited series and each streaming service. Sorting by rating needs enough votes, so titles rated 10 by a handful of people stay out.
- **Instant only.** Discover checks your stream providers and marks titles that have a link cached by your debrid service (⚡) or none (Not cached). Greek and Factual TV catalogs show only instant titles by default; the ⚡ Instant only button switches it for any catalog. Results are remembered on the device for days.
- **Factual TV catalogs grow** (with a TMDB key): Science & nature, Cars & restoration and Auctions & collectibles add popular reality and documentary series tagged with their theme after the editorial picks.
- **Subtitles: one subtitle language, chosen sources to translate from.** Settings › Subtitles now has a **Subtitle language** drop-down (Greek by default, separate from the interface language): the only language looked for and shown. **Translate from** is an ordered list of source languages (English by default; add, move and remove): used only when no subtitle in your language exists in the stream or on OpenSubtitles, preferring a subtitle made for this exact release, and no other language is ever used. The order is now: subtitles for this release, other subtitles in your language (timed to the audio), then an AI translation. While the first part is translated, and if no translation can be made, the source subtitle is shown (can be turned off). Your previous languages carry over as translation sources.

## 5.3.2

- **Faster subtitle sync.** The automatic check starts about 3 seconds after a subtitle loads (was 20 s), keeps listening without pausing, and accepts a clear result sooner. Typically 1-2 minutes on a first watch.
- **Remembered timing.** Once a release has been timed with a subtitle, resuming or replaying it is in sync at once (also for an AI translation of that subtitle).
- **Subtitle sync log** (Settings): every step of automatic subtitle timing on the device - subtitle chosen, each stretch heard, each verdict and the shift applied.

## 5.3.1

- **Automatic subtitle sync fixed.** Subtitles are timed against several minute-long stretches of the soundtrack together and shifted only when they clearly agree; the old single 45-second check could apply a wrong delay of seconds or minutes.
- An AI translation filling in no longer restarts the timing check, and a newly chosen subtitle starts from no delay and is timed at once from what was already heard.

## 5.3

- **Media3 plays more audio formats.** Built-in FFmpeg decoders take over for audio the TV box cannot decode itself (DTS, TrueHD and others), so fewer streams need another player.
- **Automatic switch to VLC.** When Media3 cannot decode a stream, or plays the sound but never shows a picture, the same stream continues in VLC at the same position.
- **Tunneled playback** (Settings › Advanced, TV boxes, Media3): smoother 4K and HDR. It switches itself off for a title if the picture does not appear or the playback speed is changed.

## 5.2

- **Local files and libraries.** A new **Local** page plays your own videos from internal storage, USB drives, SD cards and SMB network shares (Windows PCs, NAS boxes). Add a folder as a library of movies, series or both: Nemesis scans it, recognises titles from file and folder names, and shows them with posters, a Continue watching row and Movies / Series grids. Local videos play in Media3, VLC or mpv through the app's local server, with online subtitles and watch progress synced to your library account. Fix a wrong match by searching for the right title, and browse a library's folders to play any file.
- The catalogue and metadata section is renamed **NeMetaData** (was NeMedata).

## 5.1

- The built-in stream aggregator is now called **NemeStreams**, and the catalogue and metadata section **NeMetaData** (Settings › Library account & NemeStreams).
- Neutral wording throughout the app: the account that syncs your library and watch history is the **library account**. Nothing changes in how it works, and existing sign-ins, settings and download jobs carry over.

## 5.0

- **Stream rules:** a new tab in Settings (see *Features*). All sources are debrid links, so seeders and torrent health are not used; *instant (cached) only* is the rule that matters. The stream picker says how many streams the rules left out. When no stream passes, it can list every stream with the broken rule marked, or show none; automatic play and Smart Downloads never take a stream that breaks a rule.

## 4.9

- **Set up from a phone or computer:** see *Features*. Signed-in browsers are listed on the TV and can be signed out one by one or all at once; the feature can be switched off on the TV only. The code changes after each use and every 10 minutes, five wrong codes lock pairing for a minute, and API keys are never shown in any browser.
- **AI subtitles:** DeepSeek and the other cloud providers are tried first, with the local model as backup; the local-first order can still be chosen.

## 4.2

- **Mini-series (complete):** a new row on Home, right after *Popular series*, and a new catalog in **Discover › Series**. It lists shows that are finished with a real ending (TMDB status *Ended*, not *Cancelled*), have a single season and at most 10 episodes. In Discover, the **Episodes** filter changes the limit to 6, 8, 12 or 15. Each poster shows the episode count next to the rating (for example *★ 7.9 · 8 ep*), and **Download season** on the title page downloads the whole series. Needs a TMDB API key in **Library account & NemeStreams**.

## 4.1

- **My Apps:** a new menu page with shortcuts to your other Android apps, for example Greek TV Lite. Add, remove and reorder them in **Settings › My Apps**, which lists every app installed on the device and has a search box. Select a tile to open the app (on Google TV boxes the TV version of the app opens). An app that is later uninstalled stays greyed out until you remove it. Home Assistant can open the My Apps page.
- **Hidden apps (4.1.1):** set a 4-digit PIN in **Settings › My Apps › Hidden apps**, then hide any of your apps with the crossed-eye button. Hidden apps disappear everywhere (the My Apps page, the settings lists, even the list of apps on the device) until the PIN is typed. Type it on the PIN pad (lock icon on My Apps), or press the 4 digits on the remote's number keys while on My Apps. They lock again when you press **Lock**, leave My Apps / Settings, open an app, or after 15 minutes. After 5 wrong tries the PIN pad waits 60 seconds. Only a salted hash of the PIN is stored. Removing the PIN makes every hidden app visible again.

## 4.0

- Select a title in **Discover** to preview its artwork and summary, open its trailer, save it to your library, or open the full title.
- Open a downloaded movie or episode's download options and select **Retry subtitle translation** to find the source again, translate it and check the timing against the copy on the device. Existing tracks remain available when a provider fails to finish. See the result in **Download activity**.
- For **Claude Pro**, select **Translate with Claude Pro** from a download's options. Attach the exported text in Claude, then import or paste the completed Greek SRT. Nemesis Player checks that the result matches the exported subtitle's cue timing and adds it as another track.

## 3.0 — the perfect-experience release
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
