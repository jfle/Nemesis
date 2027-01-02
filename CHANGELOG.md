# Changelog

Download releases from [GitHub Releases](https://github.com/jfle/Nemesis/releases).

## 6.28.0

- **Search 2.0 has a new look.** The best suggestion fills the top of the page, with up to five more below it. Move along them and the picture, story and reason change straight away. Press OK to play or see more.
- **Moods are picture cards.** Each one has its own colour and icon, and shows a title that fits the mood.
- **Larger portraits** for your actors and directors.

## 6.27.0

- **A simpler Search 2.0.** Moods come first, filters stay folded until you need them, and the page shows suggestions straight away.
- **Your people: actors and directors.** See the ones you watch most, keep favourites, and open their unwatched titles or full filmography. You can also filter by director. Requires AtlasMedia Server 1.28.0.
- **The clock can be set with the remote.** Up and Down now reach every clock setting, and the selection stays in place after a change. New installations dim the clock after 15 minutes and let the TV sleep 15 minutes later. You can choose 5 minutes to 2 hours, or Never.
- **The on-screen keyboard opens in both searches.** The app no longer closes it by taking the focus back.

## 6.26.0

- Home and Search 2.0 now share personalized recommendations with reasons in Greek. Viewing and feedback refresh the picks without moving your selection. Requires AtlasMedia Server 1.27.0 for the full experience.
- The original Search remains available, and looking up a title directly still works even if it is not a recommendation.

## 6.25.0

- **Streams of another title are left out.** The player compares the year, and for series also the country in the file name, with the title you chose. Top Gear no longer offers Top Gear US, and a new film no longer offers an older one with a similar name.
- **HD labels are checked against the age of a show.** Sport, talk, reality and documentary series recorded before 2006 are ranked as SD whatever the label says, and streams marked as upscaled move down.
- **Up to 1080p, the subtitles inside the video are translated first.** Ready subtitles in your language still come first. In 4K, subtitles found online are translated first, as before.

## 6.24.2

- **The server now tells the player when to sync.** The check every minute is gone. AtlasMedia Server already reports each change over an open connection, and the player syncs when it does, when you return to the app and when it reconnects. If the server stays silent for 70 seconds, the player reconnects.
- **A failed sync is repeated.** The player tries again after a few seconds until it has the newest state.

## 6.24.1

- **What you watched on another device shows up sooner.** After standby the player could keep showing an older episode or position. It now reconnects to AtlasMedia Server when you return to the app and when the network comes back, and checks for changes every minute while it is on screen.
- **An unreachable server no longer counts as a successful sync.** The player used to wait up to five minutes before trying again.
- **Movies show the newest position.** A newer position from another device replaces the one saved on this device.

## 6.24.0

- **Let the AI choose, in Search 2.0.** A new panel at the top of the page picks titles you have not watched, based on what you watch and like, and says why. Choose "Choose for me" or a mood such as something light, something tense or a movie for tonight. It needs AtlasMedia Server 1.26.0 with an AI provider.
- **Your taste, in Search 2.0.** The page shows the styles you watch most and your favourite actors in each. Choose an actor to see titles you have not watched, rated 7 or higher. When there are few, it also shows titles rated 6 or higher, then other styles. It needs AtlasMedia Server 1.26.0.

## 6.23.0

- **Search 2.0, next to the existing Discover and Search.** One field finds titles, people, genres and categories, and filters can be combined by service, year and rating. The page opens with suggestions of titles you have not watched, each with a reason. Your answers (I like it, Not interested, Already watched) shape later suggestions, and any combination of filters can be saved as a row. It needs AtlasMedia Server 1.25.0.

## 6.22.5

- **Pages no longer refresh when you close a video.** Home, My Library and the movie and series pages used to redraw several times after playback. They now update in place, and only the parts that changed.
- **Closing a video returns to its movie or series page.** Episodes started from a launch link, matched local files and "Open with" could leave you on another page. An extra Back press while the player is closing no longer leaves the page either.

## 6.22.3

- **"Find subtitles" explains when nothing was found online.** When the online subtitle search returns no subtitles for the title, the dialog now says so instead of showing only the built-in translation action. If the search itself failed, it says that and the Refresh button can retry.

## 6.22.2

- **Discover recommends what to watch next from your viewing history.** "Best match" is now the first sort for movies and series. It ranks catalog titles by the genres of up to 12 recently finished titles in your account and shows why each one was picked ("Similar to ..."). Signing in and finishing a movie or episode enables it; otherwise catalog order is kept.
- **New Discover filters.** Mood (light, exciting, thoughtful, dark), runtime for movies, episode length for series, and under "More filters" seasons (1, 2–3, 4+) and completion (ended, ongoing). Watched titles are hidden by default with a "Hide watched" toggle. Titles missing the data a filter needs are left out and counted on the page.
- New labels are translated into Greek.

## 6.22.1

- **Embedded subtitle translation keeps reading ahead.** The player scans the full MKV text track in the background, starting near your playback position. It sends small batches for translation without waiting for playback to catch up, handles streams that ignore range requests, and reports permanent translation errors instead of retrying them.
- **Smoother stream startup in Media3.** Network streams buffer longer before playback starts and no longer switch display refresh rate after the first picture appears. This may add a few seconds before the video starts.

## 6.22.0

- **The player controls hide by themselves after playback resumes.** In Media3 they stayed on screen when something other than a button on them resumed the video, such as Home Assistant after a speaker announcement. They now hide 6 seconds after playback resumes, however it was resumed.
- **Liquid glass transparency goes up to 100%.** Above 70% the menus, bars and player controls fade out completely at 100%. Cards, fields and buttons keep a faint background, and the text on the player controls has a soft shadow so it stays readable over bright video. Settings up to 70% look the same as before.
- **New automatic subtitle order**, shown here for Greek: Greek subtitles inside the video, Greek subtitles found online, online subtitles in any language translated to Greek, and only then the subtitles inside the video translated to Greek. Downloads follow the same order. If the first part of an online translation fails three times, the next source is tried.

## 6.21.6

- **Config Master no longer copies the Home Assistant address and access token.** A master with an old token could replace the working token on its followers during a sync. Both now stay on the device where they were entered, and followers ignore them if an older Config Master still sends them. The Home Assistant device name is still shared, and each device's own encrypted backup still contains its credentials.
- **A Home Assistant token that stopped working is no longer sent over and over.** After Home Assistant rejects it once, the player stops using it, and a player connected through AtlasMedia Server removes it together with the address. Sensors and controls keep working through the server without a token.
- Clearing the Home Assistant server address in Settings now also removes the saved access token.

## 6.21.5

- When Greek is unavailable, try other embedded text languages if the preferred track fails. Keep online alternatives in other languages even when many releases share one language.

## 6.21.4

- Try available Greek subtitles, including other releases that pass playback checks, before translating English. Downloads also check for saved and embedded subtitles first.

## 6.21.3

- Check translation availability off the UI thread. Try translating built-in subtitles before falling back to English, including when a download has only a saved source subtitle. Keep explicit subtitle choices.

## 6.21.2

- **Config Master now applies shared settings on every automatic follower sync, not only when pressing “Download latest server settings”.** While the follower also keeps its own device-backup sync, each pull now fetches and applies the master's shared snapshot (skipped when unchanged). This makes replicated Xiaomi mappings, glass transparency/colour, screen saver, Home Assistant device name, Home button/Back behaviour and My Apps visibility switches update automatically.

## 6.21.1

- **Config Master now also replicates Xiaomi remote mappings, glass transparency/colour, screen saver settings, Home Assistant device name, Home button/Back behaviour and My Apps page visibility switches.** These were previously device-only and are now included in the shared settings snapshot; followers apply them immediately on the next sync (`window.settingsChanged` refreshes the open Settings/Remote page and interface/glass styling) and remote-service changes re-audit or disable the accessibility service. Follower TVs still need the one-time accessibility permission (`RemoteWatcher` enabled / `ACCESS_RESTRICTED_SETTINGS` allowed) before remote mappings work. Download folder, Wi-Fi access point lock and static language metadata remain device-only.

## 6.21.0

- **The library is cached on the player and updates incrementally.** AtlasMedia Server 1.19.0 adds `GET /api/sync/library`: the first sync stores the full library, watch history and continue-watching on the device; later online syncs send only changed items, removals and changed history with a `since` cursor. The player keeps its translated library snapshot, raw server state, episode lists and metadata on disk, so reopening the app does not redownload the whole library.
- **The Library works while AtlasMedia Server is offline.** Unreachable-server syncs fall back to the saved library instead of failing; the Library page reuses saved card details (episode counts, next episode, progress) from disk and refreshes only what changed. Background refreshes no longer invalidate or redraw the library when the documents are identical, so scrolling stays smooth while the change feed or periodic checks run. Old servers without the sync endpoint still use the previous full endpoints.
- **Downloaded subtitles use the same flow as online subtitles.** When a download finishes, its subtitles now follow the online order: release-matched OpenSubtitles tracks with the same timing checks and SplitSync alignment, then an AI translation through the same translation cache as online playback (including a translated built-in MKV track when needed), and finally a source-language fallback. The post-download timing check no longer fetches a second set of subtitles.
- **Embedded/online subtitle translation no longer stops midway.** A failed or incomplete translation batch is now split in half on the player (recursively down to single lines), transient network/server errors are retried with backoff instead of ending the run, and built-in MKV subtitle translation keeps its pending cues, retries failed batches and reopens a dropped video stream at the current position. The AI translation progress is also reported during offline downloads.

## 6.20.0

- **One liquid glass system instead of four competing layers.** Settings › General › Liquid glass transparency (0–70 %) and Liquid glass color now drive every surface from the same `glass.js` formulas: overlays (action sheets, drawer, toast, native dialogs) use a three-stop overlay tint, chrome (header, navigation rail, settings tabs bar, pill buttons) uses a two-stop chrome tint, and content (settings cards, fields, controls, tiles) uses a card gradient with a readable floor. 0 % is fully solid for overlays and chrome and near-opaque for content; 70 % is clear with a comfortable content floor. Light-theme cards now respond to the slider instead of being pinned at one alpha, and TV/wide use the same material with only a lighter TV blur.
- **Correct, readable glass in both themes.** Media overlays keep light ink and dark scrims in the light theme (home hero, poster captions/badges, title page); the episodes panel over title artwork keeps a readability scrim. In the dark theme, a light custom glass colour is normalised toward a deeper shade of the same hue as the glass becomes solid, so white text and muted descriptions stay readable at 0 % while the chosen tint is kept at high transparency. Glass and theme rows stack their controls under the description, so long labels no longer squeeze into a narrow column. Settings cards no longer use live blur on any device.
- **Adaptive navigation that is easy with a remote.** On TV and widescreen the menu is now a persistent floating glass rail with Home, Library, Discover, Search, Downloads, Local, My Apps and Settings pinned at the bottom. ArrowLeft from the content edge focuses the active rail item, Up/Down moves between destinations, Right returns to the exact control you came from, and Enter opens the page. On phones and tablets the drawer scrolls correctly (short screens hide the key guide) and the Menu button is an icon-only circle integrated into the header; title-page Back never sits under it. Greek labels are translated for both modes, including the accessible Menu/Close button names.
- **Settings navigation fits.** The ten Settings categories wrap into a visible pill cloud instead of a clipped horizontal strip, and D-pad navigation moves between wrapped rows and content correctly. Title-page details and episodes panels now keep column navigation when side by side and revert to ordinary rows when stacked.
- **Native player chrome and dialogs follow the same material.** Player bars, preparation checklist, subtitle/appearance menus and every `AlertDialog` (stream picker, audio tracks, playback, subtitles, update/repair prompts) now use the shared `GlassMaterial` overlay/chrome formulas. Android status/navigation bars and the WebView canvas follow the light or dark interface theme (`#EEF0FA` / `#060711`), and the stale missing service-worker registration was removed from the browser interface.
- **Built-in subtitle translation no longer stops midway on a bad provider reply.** AtlasMedia Server 1.18.3 now retries an incomplete or malformed provider batch on the same provider by splitting it into smaller batches (down to single lines) before failing over, and ignores a stale per-profile provider with the same id as the add-on's server key, which previously caused a 401 after any primary hiccup. The Player's final automatic retry now waits 15 seconds as well (1, 3, 8 and 15 s), so a long embedded subtitle translation keeps filling in instead of ending with "Translation stopped".
- **The Liquid glass transparency slider no longer traps the remote.** Left/Right still adjust the percentage; Up/Down now leave the slider for the row above or below (the colour swatches, or back to it) instead of being swallowed by the slider.
- **Builds on the accessibility reboot-persistence work:** RemoteWatcher restore after reboot/update (`WRITE_SECURE_SETTINGS` + `LaunchOnBoot`), the in-app ADB repair button, Home-screen role detection with Home/Back handling, and the ADB repair status flow.
- **Verified:** `node --test tools/ui-mock/glass.test.js` (9 pass), `GlassMaterialTest` (9 pass), `tools/ui-mock/ui-check.js` (315 pass), `tools/ui-mock/keys.js` (all pass), `testDebugUnitTest` + `compileDebugKotlin` + `assembleRelease`, and on the living MiTV at 1920×1080 (Greek, uiZoom 70, custom glass tint at 0 % and 70 %).

## 6.19.1

- **Wi-Fi access point lock status now reflects an approved suggestion even when Android hides the connected SSID/BSSID.** Apps without a location grant cannot read the current Wi-Fi name or access point from Android; an approved suggestion that is present is now shown as **Lock active** instead of being misreported as waiting for the access point. Live BSSID/RSSI details still show when Android permits reading them.

## 6.19.0

- **Wi-Fi access point lock (optional, device only).** Settings → General now has a **Wi-Fi access point lock** section: enter the Wi-Fi network name (SSID), the access point BSSID (for example a mesh node such as `F4:2D:06:7F:E1:28`) and the Wi-Fi password, then switch **Lock Wi-Fi to one access point** on or off. While on, AtlasMedia Player adds an Android `WifiNetworkSuggestion` pinned to that BSSID, so the TV only associates with the chosen access point for that network and stops roaming to other nodes.
- Android always prefers a saved network over an app suggestion, so for the lock to take effect the saved copy of that network must be forgotten in Android Wi-Fi settings (the section has a one-tap **Open Android Wi-Fi settings** button) and the AtlasMedia Player network suggestion must be approved once on the TV. The section shows live status (locked BSSID/RSSI, waiting for approval, saved-network conflict, or error). Turning the lock off removes the suggestion; re-add the network in Wi-Fi settings to connect normally again. Suggested networks use a private (random) Wi-Fi MAC address.
- Implementation: new `WifiPinner.kt` with a startup/60 s watchdog, `GET/POST /api/wifi/lock` and `POST /api/wifi/lock/settings`, Keystore-sealed password in device-only `Config` (`wifiLockEnabled`, `wifiLockSsid`, `wifiLockBssid`, `wifiLockPassword`, excluded from Config Master and `/api/config`), `ACCESS_WIFI_STATE`/`CHANGE_WIFI_STATE` permissions, en/el Settings text. `compileDebugKotlin`, `testDebugUnitTest`, `node --check` pass; on-device verification pending.

## 6.18.0

- **The new home-screen features can now be changed later in Settings.** All four switches start on, so existing 6.17.0 behaviour is unchanged, and are stored on this device only.
- **Settings › General › Home button and Back:** turn off **Home button opens the Home page** to keep the page you are viewing when Home is pressed while AtlasMedia Player is the home app. Turn off **Back at the top level stays on AtlasMedia Player** to let Back leave the app from the Home page.
- **Settings › My Apps › My Apps page:** **Show Recent apps** and **Show All apps** control whether the new Recent apps and All apps sections appear on the My Apps page. The Reboot, Restart and Google Play Store tiles and your configured My Apps are always shown.

## 6.17.0

- **AtlasMedia Player can now replace the home screen.** It declares the Android TV Home intent, and Settings › General has a new **Home screen** section showing the current home app with a one-tap **Use AtlasMedia Player as your home screen** flow (opens Android's Home-app role chooser; falls back to Home app settings). Pressing Home returns to AtlasMedia's home page and closes menus/sheets; when AtlasMedia is the default Home app, Back at the root stays on AtlasMedia instead of exiting.
- **All apps and Recent apps on My Apps.** The My Apps page now has a **Recent apps** row (apps opened from AtlasMedia, newest first) and an **All apps** section listing every installed launchable app, with hidden apps still protected by the PIN. Added `/api/apps/launch` and per-app recent tracking; the default Reboot, Restart and Google Play Store tiles and your configured My Apps stay as before.
- The existing Xiaomi remote config already handles the Home/Back keys: leaving them on Default returns to AtlasMedia once it is the home app, or Home can be mapped directly to AtlasMedia Player.

## 6.16.0

- **Checklist no longer reports subtitles that never appear.** Built-in image subtitles (PGS, VobSub, DVB) and forced, signs, songs or commentary tracks are no longer chosen as the automatic full subtitle. The checklist waits until the chosen built-in track is actually selected; if it is not, it falls back to online or translated subtitles instead of starting the video empty.
- **Liquid glass settings and more transparent menus.** Settings › General now has **Liquid glass transparency** and **Liquid glass color** (presets plus a custom colour picker). The tint and transparency apply to the floating header, the left overlay menu, action sheets, dialogs, toast, tabs, cards, My Apps tiles and native player chrome/menus. Menus and the left overlay are noticeably more transparent by default with live frosted blur on TV.
- **Checklist matches the glass interface.** The preparation checklist uses the same frosted glass panel, glass status circles and accent spinner as the rest of the app.
- **Xiaomi remote buttons are easier to find.** They now have their own **Xiaomi remote** tab in Settings, next to General (the Settings › General link and `#/remote-buttons` page still work). All six buttons and the service switch are right there.
- **TV navigation moves to the next row's left icon.** On pages that are not split into side-by-side columns, Down and Up now land on the leftmost control of the next or previous row, including new rows in the Library grid; title-page panels keep column navigation only when they really sit side by side.

## 6.15.0

- **A new glass interface.** Translucent frosted glass across every overlay and menu: a floating glass header, frosted navigation drawer and menu pill, glass action sheets and dialogs, glass menu rows with icon tiles, glass toast, tabs, chips, inputs, cards and My Apps tiles. Native player controls now float on rounded glass bars, subtitle menus are translucent glass with background blur, and all player dialogs share a glass theme. TV boxes keep live blur on overlays and menus while large content cards stay light on the GPU.
- **Remap Xiaomi remote buttons.** Choose what the Netflix, Prime Video, YouTube, Apps, Back and Home buttons do: keep the original action, do nothing, or open an installed app. Find it under Settings › General › Remap Xiaomi Remote Buttons, with a Remote button service switch that turns accessibility off and keeps it off across restarts. Mapped launches wait for key release so stock apps never open first.
- **Player logs upload.** Player diagnostic journals are sent to AtlasMedia Server for the server log view.

## 6.13.0

- **Embedded subtitle translation no longer stops partway through a video.** Reading the video's own subtitles for translation now reconnects and resumes when the stream drops or a range request fails, and a translation batch that hits a temporary network or server error is retried instead of ending the whole translation. The translated part stays available while the rest catches up.
- **New buttons on My Apps, on by default:** **Reboot** (restarts the whole media player), **Restart** (closes all other running apps, except Google and system apps, and opens AtlasMedia Player again) and **Google Play Store**. Reboot opens the system power menu and chooses Restart; allow AtlasMedia Player in Settings › Accessibility once (and allow restricted settings for the sideloaded app if Android asks).

## 6.12.1

- **The keyboard only opens when you ask for it on a TV.** Moving focus onto a text field with the remote no longer pops up the Android keyboard. Press OK/Enter on the field to open it; leaving the field closes it. Touch devices keep the usual tap-to-type behaviour.
- **Navigation sounds.** A short, soft tone follows focus from one option or title to another, and a distinct gentle rising two-note chime plays when OK opens the focused item. Turn them off under Settings → General → Navigation sounds.
- **Better rating filters.** Minimum-rating filters and "Highest rated" now require enough votes for the rating (300/500/1000 votes for movies and 80/150/300 for series at 6+/7+/8+), so a title rated 10 by a handful of people no longer tops the list.
- **Categories settings fit again.** The Titles, Edit and Delete buttons stay on one wrapped row instead of collapsing, with Greek translations for more category descriptions.

## 6.11.3

- **The Library tab stops getting slower as the library grows.** The poster grid threw itself away and rebuilt every card, off-screen posters included, each time a filter changed, the change feed fired or the tab was opened again — and it kept rebuilding more of the library every time. It now starts from the first screen when a filter changes, keeps your place on a refresh, skips the rebuild when the library data has not changed, and stops painting artwork that is off screen.
- **AtlasMedia no longer competes with the app in front of it.** The main page is paused while another app is on screen — a video player, or Greek TV Lite opened from My Apps — and resumed when you come back, instead of keeping its renderer, animations and poster textures alive in the background on 2 GB boxes.

## 6.10.1

- **Fixed play, pause, download, resume on high-bitrate streams.** The Media3 buffer limit was being filled by already-played video, leaving less than half a second ahead. 2 GB TV boxes now keep no back buffer and have a 96 MB forward buffer.

## 6.10.0

- **Translation settings live on AtlasMedia Server.** Provider keys and their order are set once on the server and used by every client. This device only chooses when to translate: Automatic, Only when I ask, or Off. Nothing about providers is stored on the device any more, and any old `ai-providers.json` is removed.
- The translation provider editor and the "Test provider" button are gone from Settings > AI subtitles; the page shows the providers the server will use, in order, and links to the server's web player.
- **Smoother high-bitrate playback on 2 GB TV boxes** such as the Xiaomi Mi Box S 2nd gen. Media3 keeps a shorter, byte-capped forward buffer there, MPV lowers its demuxer cache and drops late frames, and VLC gets a deeper network and file cache. Larger devices keep the previous buffers.

## 6.9.0

- **Nemesis Player is now AtlasMedia Player**, with a new logo of the Titan Atlas carrying the sky. It works with AtlasMedia Server (formerly Nemesis Server).
- This is an in-place update: same app, same settings, downloads, pairing and Home Assistant entities. Release files are now named `AtlasMediaPlayer-x.y.z.apk`.

## 6.8.0

- Screen saver. After a few minutes without input it shows backdrops from Continue watching, upcoming episodes and your library. Press OK to open the title on screen, or any other key to return to where you were.
- A video left paused for 3 minutes is covered by its backdrop with the paused position and the time left. Press OK to resume.
- Burn-in protection: text and the clock move every minute, the screen fades to a dim wandering clock after 30 minutes, and the screen may sleep an hour later. Downloads keep running.
- Settings › General › Screen saver: on or off, delay, content (smart, library only or clock only), dim and sleep times. On by default on TVs. On phones and tablets it is off by default, and the screen now locks normally while you browse.

## 6.7.0

- Library opens from local history during background sync. Watched separates completed movies and series from Remaining.
- Player reporting includes subtitle selection, sync and update health. Active and paused playback renew their state every 15 seconds.
- Signed updates retry failed transfers, verify the release digest and signer, and check the installed build after restart. Android confirmation still applies.

## 6.5.0

Home Assistant controls and browsing now use the paired connection to AtlasMedia Server 1.6.0 on the home network. The Integrations page shows connection status. Existing optional sensor reporting continues in the background.

## 6.4.0

Use the shared AIOStreams source from AtlasMedia Server 1.5.0 when configured. Existing local sources remain available as a fallback. Browse Library, Discover, seasons and episodes from the Home Assistant media player.

## 6.3.0

- **Set up AIOStreams from the player.** Enter the address of any AIOStreams instance under Settings › AtlasMedia Server & stream source and choose **Set up AIOStreams here**: its setup page opens in the player, and when you press Install there AtlasMedia saves the install link by itself. Pasting the link (or scanning a QR code to set it up on a phone) still works.
- **Stream rules apply to AIOStreams results too.** AtlasMedia reads the facts AIOStreams reports for each stream (cached state, quality, 3D, HDR/Dolby Vision, codec, group) as well as the file name. Exclusions (instant only, CAM/TS, TV, DVD, REMUX, 3D, Dolby Vision, HDR, HEVC, AV1, blocked groups, left-out words) are always enforced, even when nothing else is left; "When no stream passes" now only relaxes the limits (resolution, size, required words, audio).
- **Categories are all your own.** The fixed built-in categories are gone. A player without categories gets the former ones once as ordinary categories you can edit or delete. Each category has a **Titles** page to search for and add titles, or remove them.
- **Server found automatically.** The player finds the AtlasMedia Server add-on next to Home Assistant on your network and connects with one tap. Once paired, the server's remote (HTTPS) address and its certificate are added by themselves.
- **Media3 is the default player.** Existing settings switch to Media3 once; you can still choose another player.
- **Preferred source languages only set the order.** When none of them has a subtitle, any other language is still used, shown and (for downloads) saved for translation.
- **Local AI model switch.** Turn the local model on or off. When on, it is always tried first, above the AI providers.
- NeMetaData is now called **MetaData TMDB**.

## 6.2.1

- AtlasMedia Player is now licensed under the **GNU GPL version 3 or later**. Third-party licenses and an additional permission for the Google Cast libraries are in THIRD_PARTY_NOTICES.md and ship with the app.
- **TMDB credit**: Settings › About and the catalog settings show the TMDB logo and notice ("This product uses the TMDB API but is not endorsed or certified by TMDB").

## 6.2.0

- **AIOStreams is the stream source.** AtlasMedia now connects to one AIOStreams instance instead of mixing several stream add-ons itself. Set up your add-ons and debrid service in AIOStreams and paste its install link under Settings › AtlasMedia Server & stream source. If you had several stream add-ons, only the first is kept: replace it with your AIOStreams link.
- The import of AIOStreams export files is removed; paste the instance's install link instead.

## 6.1.1

AtlasMedia follows the Stremio add-on model: it ships no content sources or unofficial sign-ins. Stream add-ons and aggregators are added from each add-on's own install link.

- **Stream providers come only from install links you add.** Importing a stream-source export adds the manifest addresses it contains. Entries that only hold service credentials are no longer turned into add-on links; open that add-on's own configure page and paste the install link it gives you.
- **Stream aggregators such as AIOStreams are supported.** Paste the install link of the AIOStreams instance you configured; it works like any other stream add-on next to your existing ones.
- **AI translation uses official API keys.** The built-in ChatGPT plan and Grok plan sign-ins are removed, along with the sign-in tokens they stored. Add an OpenAI or xAI API key instead. "Own server (OpenAI-compatible)" now also accepts plain http on your home network.

## 6.1.0: first public release

AtlasMedia Player is the media player built for Home Assistant homes. Highlights of this first public release:

- **AtlasMedia Server pairing** by QR code: library, continue watching, watched episodes, resume points, watchlist, favorites, ratings, calendar and new-episode alerts, synced live across every screen, with automatic home and remote addresses.
- **Home Assistant integration**: sensors with MQTT discovery, `nemesis_playback`, `nemesis_media` and `nemesis_activity` events, and `nemesis://` links to open or play any title.
- **Three playback engines** (Media3, VLC, mpv) with automatic fallback, FFmpeg audio decoders, frame-rate matching, tunneled 4K HDR, intro skipping and casting.
- **Discover and NemeStreams**: regional catalogues, endless browsing, and ranked streams with Stream rules.
- **Downloads** with Smart Downloads, Prepare for trip, Wi-Fi only, overnight hours, storage limit and simultaneous downloads.
- **Subtitles** matched to your release, synced to the speech, and translated from any language by up to 10 AI providers.
- **Local files and SMB shares**, **set up from your phone**, **Config Master**, **My Apps**, dark and light themes.
- **First start follows your device** for language, subtitle language and catalogue region, and **in-app updates** come from signed releases.

See the [README](README.md) for every feature.
