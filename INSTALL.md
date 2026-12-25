# Installing AtlasMedia Player

This guide takes you from a fresh TV box or tablet to a fully set-up AtlasMedia Player in about 15 minutes.

**You need:** [AtlasMedia Server](https://github.com/jfle/Nemesis-Server/blob/main/INSTALL.md) running on Home Assistant for library and watch-history sync (about 10 minutes to set up), and an Android TV / Google TV box or stick, or an Android tablet or phone, running Android 10 or later on an ARM processor (almost every device sold since 2019). A phone or computer on the same Wi-Fi makes setup much easier.

- [1. Download the APK](#1-download-the-apk)
- [2. Install it](#2-install-it)
- [3. First launch and permissions](#3-first-launch-and-permissions)
- [4. Connect to AtlasMedia Server](#4-connect-to-atlasmedia-server)
- [5. Set up from your phone or computer](#5-set-up-from-your-phone-or-computer)
- [6. Add streams, catalogues and subtitles](#6-add-streams-catalogues-and-subtitles)
- [7. Optional extras](#7-optional-extras)
- [8. Home Assistant sensors and control (optional)](#8-home-assistant-sensors-and-control-optional)
- [9. Updating](#9-updating)
- [Troubleshooting](#troubleshooting)

---

## 1. Download the APK

Open the [latest release](https://github.com/jfle/Nemesis/releases/latest) and download **`AtlasMediaPlayer-x.y.z.apk`** (for example `AtlasMediaPlayer-6.2.1.apk`). One APK works on every supported device.

## 2. Install it

Pick the method that fits your device.

### Android tablet or phone

1. Open the release page in the device's browser and tap the APK to download it.
2. Open the downloaded file. Android asks you to allow installing apps from your browser: tap **Settings**, switch on **Allow from this source**, then go back.
3. Tap **Install**.

### Android TV / Google TV box, with the Downloader app (no computer needed)

1. On the TV, install **Downloader** from the Google Play Store.
2. Go to **Settings › Apps › Security & restrictions › Unknown sources** (on some boxes: **Settings › Device preferences › Security & restrictions**) and allow **Downloader**.
3. Open Downloader, type the APK's address from the release page, and select **Go**.
4. When the download finishes, select **Install**. You can then let Downloader delete the APK file to free space.

### Android TV / Google TV box, from a computer with ADB

1. On the TV, open **Settings › Device preferences › About**, and select **Android TV OS build** 7 times to enable developer options.
2. In **Settings › Device preferences › Developer options**, switch on **USB debugging** (on Google TV also **Network debugging** / **Wireless debugging**) and note the box's IP address.
3. On the computer, with [Android platform tools](https://developer.android.com/tools/releases/platform-tools) installed:

   ```
   adb connect <box-ip>:5555
   adb install -r AtlasMediaPlayer-6.2.1.apk
   ```

   Accept the debugging prompt on the TV the first time. `-r` also updates an existing installation without losing your settings.

## 3. First launch and permissions

Open **AtlasMedia Player** from the apps row. On the first start Android may ask for:

| Permission | Why AtlasMedia asks | Needed? |
|---|---|---|
| **All files access** | Saves downloads in a normal folder in internal storage, so you can also see them in a file manager | Yes, for downloads |
| **Notifications** | Shows download progress and new-episode alerts | Recommended |
| **Ignore battery optimisation** | Keeps downloads running with the screen off | Recommended |

Two more are only requested if you turn on Home Assistant activity reporting (step 7): **notification access** (*Media watcher*, to see what other apps are playing) and **accessibility** (*Remote watcher*, to report remote and touch activity). AtlasMedia never reads what you type.

## 4. Connect to AtlasMedia Server

Your library, watch history, resume points, watchlist, favorites and ratings live on your own AtlasMedia Server, so every device in the house shares them.

1. Open **Settings › AtlasMedia Server & stream source**.
2. Enter your Home Assistant machine's address on your home network, for example `192.168.1.10` or `homeassistant.local`. Port `8787` is added for you.
3. The TV shows a QR code and a code such as `WXYZ-4821`. Scan the QR code with a phone that is signed in to Home Assistant and approve, or open the **AtlasMedia** panel in Home Assistant on any device, where the waiting TV is listed, and select **Approve**. On a tablet you can approve on the same device.
4. The TV shows your profile name and syncs. Titles that exist on the server only by a TMDB id without an IMDb id are counted under **Sync**.

**Away from home:** if your server has remote access (Home Assistant Cloud, or a DynDNS name / public IP with its HTTPS port), the player learns the remote address when it pairs and switches to it on its own when the home address doesn't answer. You can also add an address under **Settings › AtlasMedia Server & stream source › Add another address for this server**. If the remote address uses a self-signed certificate, the player shows its fingerprint once: compare it with the one in the server console before you trust it.

## 5. Set up from your phone or computer

Typing long links and API keys with a remote is no fun, so do it from a phone or computer instead:

1. On the TV, open **Settings › General**. You'll see a QR code, an address such as `http://192.168.1.38:7710` and a 6-digit code.
2. **Phone:** scan the QR code with the camera. **Computer:** open the address in a browser and type the code.
3. You now have every settings screen on your phone or computer, with a real keyboard. Changes apply to the TV straight away.

The code changes after each use and every 10 minutes, only devices on your home network can connect, and API keys are never shown in the browser. Signed-in browsers are listed on the TV and can be signed out there. You can switch the feature off on the TV.

## 6. Add streams, catalogues and subtitles

All of this is in **Settings › AtlasMedia Server & stream source** and **Settings › Subtitles**.

### Stream source (required)

AtlasMedia Player ships without any content or stream providers; you bring your own **AIOStreams** instance.

- Enter the address of an AIOStreams instance (self-hosted or a public instance you trust) under **Stream source**.
- On the device, choose **Set up AIOStreams here**: the instance's setup page opens in the player. Add the stream add-ons and debrid service you use there and press **Install** at the end; AtlasMedia saves the install link by itself. Or set it up on a phone (scan the QR code) and paste the **install link**, then press **Test source**.
- AIOStreams combines your add-ons; AtlasMedia applies your **Stream rules** to every result it returns (exclusions such as CAM, 3D and instant-only are always enforced) and ranks the rest.

Then open **Settings › Stream rules** to decide which streams you want to see (for example *instant (cached) only*, no cinema recordings, maximum file size, audio languages).

### MetaData TMDB (recommended)

- Add a **TMDB API key** or read access token ([free from themoviedb.org](https://www.themoviedb.org/settings/api)) for TMDB charts, regional streaming-service catalogues, localized titles and the complete mini-series row.
- Set your **country** and **metadata language**.

Without a TMDB key, default catalogues and episode information still work.

### Subtitles

- In **Settings › Subtitles**, choose your subtitle language (it starts as your device's language), the languages you prefer to translate from, and how subtitles look.
- OpenSubtitles works immediately, with no account needed.
- To use AI translation when no subtitle exists in your language, open **AI subtitles** and add a provider (DeepSeek, Gemini, another cloud provider, or a local model running on a computer on your network). You can add up to 10 and set their order; **Translation history** shows what each run used.

## 7. Optional extras

### Local files and libraries

Play your own videos from the device, a USB drive, an SD card or a shared folder on a PC or NAS.

1. Open **Local** in the menu and select **Add library**.
2. Give it a name and choose what it **contains**: movies, series, or both.
3. Choose the **location**:
   - **This device, USB drive or SD card:** pick the storage, then open folders until you reach the one with your videos. AtlasMedia needs **All files access** for this; it asks if it doesn't have it yet.
   - **Network share (PC or NAS):** enter the computer's name or address (for example `192.168.1.20` or `NAS`), select **Connect**, and pick the shared folder and sub-folder. Enter a user name and password if the share needs them (leave them empty for guest access). The password is stored only on this device.
4. Select **Save and scan**. Films and series appear with posters as they're recognised.

AtlasMedia reads titles from file and folder names, so names like `The.Matrix.1999.1080p.mkv`, `Show.S01E02.mkv` or `Show/Season 1/02 - Title.mkv` work best. If a title is wrong, open it and select **Fix match**; files that couldn't be matched are listed under **Other videos** and still play. Select a library's name on the Local page to **browse its folders**, **scan again**, edit it or remove it (removing a library never deletes your files).

To share a folder from Windows: right-click the folder › **Properties › Sharing › Share…**, add your user, and use your Windows user name and password in AtlasMedia.

### More extras

- **Download folder and quality:** **Settings › Downloads**. *Best for this device* is the default and picks what your screen and decoders can really show.
- **Smart Downloads:** in the Downloads tab, switch on automatic download of the next episode (and optionally delete watched ones).
- **My Apps:** **Settings › My Apps** adds your other Android apps to the AtlasMedia menu. Set a 4-digit PIN there to hide apps until the PIN is entered.
- **Dedicated TV:** **Settings › General** has *Open AtlasMedia Player at startup* and *Pin AtlasMedia Player to the screen*.
- **Several devices? Use Config Master.** On one device open **Settings › General › Config Master** and select **Make this the Config Master**. On every other device, select the discovered Config Master (or type its IP), enter its pairing key and select **Enroll this device**. Each device then keeps an encrypted backup of its settings on the Config Master, including Home Assistant credentials, translation providers and sign-ins, and can restore it later.

## 8. Home Assistant sensors and control (optional)

**Paired with AtlasMedia Server?** You can skip this section. The sensors and controls reach Home Assistant through the paired connection, so no access token is needed.

Without the server, AtlasMedia Player can publish sensors for every device and send events that your automations can use. These need an access token on each device; Config Master does not copy it.

1. In Home Assistant, open your **profile › Security** and create a **long-lived access token**.
2. In AtlasMedia, open **Settings › Integrations › Home Assistant** and enter:
   - **Server address**, for example `http://homeassistant.local:8123`
   - **Access token** (stored only on this device)
   - **Device name**, for example `Living Room TV`. Sensor names are built from it.
3. Select **Send test event** to check the connection.
4. To report activity in other apps and remote use, allow the *Media watcher* and *Remote watcher* when Android asks.

**Sensors** created for a device called *Living Room TV*:

| Entity | State |
|---|---|
| `sensor.living_room_tv_playback_status` | `playing`, `paused` or `stopped` |
| `sensor.living_room_tv_current_title` | Title on screen (poster during playback) |
| `sensor.living_room_tv_foreground_app` | App in the foreground |
| `sensor.living_room_tv_last_remote_or_touch_activity` | Time of the last remote or touch input |
| `image.living_room_tv_current_media_poster` | Current poster (needs MQTT discovery) |

Sensors follow the device name, not the IP address, so they keep working when the box gets a new address.

**Events:** `nemesis_playback`, `nemesis_media` and `nemesis_activity`. Example automation trigger:

```yaml
triggers:
  - trigger: event
    event_type: nemesis_playback
    event_data:
      state: playing
```

**Home Assistant controls:** Pair with AtlasMedia Server 1.6 or newer on the home network. Settings › Integrations shows the connection status. The media player uses the paired connection for browsing and control. Optional MQTT sensors and artwork are configured automatically when the server supplies a broker.

**Control from Home Assistant:** Play, Pause and Stop work through the Android TV integration. To start a specific title, open `nemesis://play/movie/<imdb-id>` or `nemesis://play/series/<imdb-id>:<season>:<episode>` on the device.

## 9. Updating

Open **Settings › About** and select **Check for updates** (or switch on automatic updates). AtlasMedia downloads the new release from GitHub and Android asks you to confirm the update. Your settings, sign-ins and downloads are kept. No GitHub account or token is needed.

You can also install a newer APK over the old one with any method from step 2 (with ADB, use `adb install -r`).

## Troubleshooting

| Problem | What to try |
|---|---|
| **"App not installed"** | Make sure the APK finished downloading, and that the device runs Android 10 or later on ARM. Updates must come from this project's releases, which are all signed with the same key. |
| **No streams found** | Check that your AIOStreams link is saved under Stream source and that AIOStreams returns playable HTTP streams (a debrid service is needed for most add-ons). Open the stream picker: it shows how many streams your Stream rules left out. |
| **Downloads stop with the screen off** | Allow *Ignore battery optimisation* for AtlasMedia in Android settings. |
| **Subtitles out of sync** | Downloaded titles are synced automatically after the download finishes. While watching, use **Subtitles › Timing** to nudge by ±0.5 s; it's remembered for that title. |
| **Phone setup page doesn't open** | The phone must be on the same Wi-Fi as the TV. Select **New code** on the TV and try again. |
| **Can't pair / QR code opens a sign-in page** | Open the **AtlasMedia** panel in Home Assistant instead; the waiting device is listed there. The TV must reach the server on port 8787 on your home network. |
| **Library empty after pairing** | Open **Settings › AtlasMedia Server & stream source** and check **Sync**. The first sync of a large library takes a minute. |
| **Home Assistant sensors don't update** | Use **Send test event** in Settings › Integrations, check the token, and make sure the device name hasn't changed. |

Still stuck? Open **Settings › About › Error log** for the last 200 diagnostic events, and include them when you report a problem.
