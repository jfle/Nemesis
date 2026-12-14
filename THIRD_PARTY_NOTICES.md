# Third-party notices

AtlasMedia Player is licensed under the GNU General Public License, version 3 or (at your option) any later version. See [LICENSE](LICENSE).

## Additional permission (GPL-3.0 section 7)

As an additional permission under section 7 of the GNU GPL version 3, you may link or combine AtlasMedia Player with the Google Play services Cast libraries (`com.google.android.gms:play-services-cast-framework`) and the Android platform and AndroidX libraries, and convey the result, even though those libraries are not under the GPL. The terms of the GPL continue to apply to AtlasMedia Player itself.

## Libraries included in the app

| Component | License |
|---|---|
| AndroidX Core, AppCompat (`androidx.core`, `androidx.appcompat`) | Apache-2.0 |
| AndroidX Media3: ExoPlayer, UI, HLS, DASH, OkHttp data source | Apache-2.0 |
| Media3 FFmpeg decoder (`org.jellyfin.media3:media3-ffmpeg-decoder`), with FFmpeg | GPL-3.0 (FFmpeg: LGPL-2.1+ / GPL) |
| LibVLC for Android (`org.videolan.android:libvlc-all`) | LGPL-2.1+ (see `app/src/main/assets/licenses/LibVLC.txt`) |
| libmpv for Android (`dev.jdtech.mpv:libmpv`), with mpv | MIT (wrapper); mpv LGPL-2.1+ / GPL-2.0+ |
| Google Play services Cast framework | Android SDK license (proprietary; see the additional permission above) |
| OkHttp (`com.squareup.okhttp3:okhttp`) | Apache-2.0 |
| Kotlin standard library, kotlinx.coroutines | Apache-2.0 |
| NanoHTTPD (`org.nanohttpd:nanohttpd`) | BSD-3-Clause |
| jcifs-ng (`eu.agno3.jcifs:jcifs-ng`) | LGPL-2.1 |
| Eclipse Paho MQTT v3 client (`org.eclipse.paho.client.mqttv3`) | EPL-2.0 / EDL-1.0 (BSD-3-Clause), used under EDL-1.0 |
| ZXing core (`com.google.zxing:core`) | Apache-2.0 |
| Silero VAD model (`silero_vad.bin`) | MIT |
| Interface wording from stremio-translations | MIT (see `app/src/main/assets/licenses/translations.txt`) |

Full license texts ship in the app under `assets/licenses/` and are available from each project.

## Data and services

- **TMDB.** This product uses the TMDB API but is not endorsed or certified by TMDB. Film and series metadata and images come from [The Movie Database](https://www.themoviedb.org). The TMDB logo is a trademark of TMDB.
- **JustWatch.** Streaming availability is provided by [JustWatch](https://www.justwatch.com) through TMDB.
- **Cinemeta.** Catalogue data without a TMDB key comes from the public Cinemeta service.
