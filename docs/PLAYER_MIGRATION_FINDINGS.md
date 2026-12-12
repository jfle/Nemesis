# Player migration: Phase 0 findings

Scope: map where Nemesis Player (v5.5.0, commit 56de689) depends on the Stremio account, per `PLAYER_MIGRATION.md` section 1. No code has been changed.

## Key finding: there is no stremio-core and no transport object

The app is native Kotlin. The UI is a local web app (`app/src/main/assets/web/app.js`, about 2,700 lines) served by `ApiServer.kt` inside the app. There is no wasm core, no `CoreTransport` and no `createTransport`. The doc's "transport shim" therefore maps onto one seam: the `LibraryAccount` class.

| Doc concept | Where it is in this app |
|---|---|
| Transport (`datastoreGet`) | `LibraryAccount.libraryItems()` (LibraryAccount.kt:91) |
| Transport (`datastorePut`) | `LibraryAccount.putLibraryItems()` (LibraryAccount.kt:108) |
| login / loginWithToken / logout | `LibraryAccount.login()`, `startLink()`, `finishLink()`, `logout()` (LibraryAccount.kt:25-89) |
| `libraryItem` documents | JSON kept in `History.items`, cached in `history.json` |
| Bitfield decode/encode | `History.decodeWatched` / `encodeWatched` (History.kt, companion object). Same format as doc 5.3.1 |
| getUser / saveUser (settings) | Not used. Settings live in `Config` and are synced between devices by Config Master (`ConfigReplication.kt`) |
| addonCollectionGet/Put | Not used. Addons and stream providers are local app config |
| Playback reporting | `History.reportWhilePlaying`, `reportPosition`, `markWatched`, `editItem` (History.kt) |

Because `History` consumes and produces Stremio-shaped `libraryItem` JSON, the shim goes inside `LibraryAccount`. `History`, the player activities and the web UI stay untouched in Phase 1.

## Account and token storage

- Credentials are stored in `Config` as `accountKey` and `accountEmail` (Config.kt:84, 165, 179, 224). Legacy key names are in Util.kt:161-163.
- `Config.sharedSnapshot` and the replication code do not strip `accountKey` (ConfigReplication.kt:268-271), so the Stremio token is replicated and written into settings backups. The Nemesis session tokens must be device-local and excluded from replication and backups (doc Appendix B).
- Every feature gate checks `cfg.accountKey != null` (History.kt, Browse.kt:376-384, ApiServer.kt:161, Core.kt:123). These need a "signed in to Nemesis server" equivalent.
- Dismissed titles are keyed by `accountEmail` (History.kt `dismissKey`). Re-key them by profile id.
- `network_security_config.xml` currently allows cleartext traffic everywhere. The doc requires restricting it to private LAN ranges.

## Web/API surface to replace

`ApiServer.kt` routes `/api/account/login`, `/logout`, `/link/start`, `/link/status` and `/api/account-library`. `app.js` renders the sign-in and "Connect your account" screens at about lines 2545-2700. Both become the server URL + QR pairing flow.

## Calls that stay on Stremio services (documented exceptions)

Cinemeta metadata (`EmbeddedMetadata.kt`), the OpenSubtitles Stremio proxy (`Subtitles.kt`) and addon/stream providers are not account calls and stay as-is.

## Gaps and risks

1. **No API contract available.** The doc says `openapi.yaml` in the server repo is the source of truth, and to stop if it is missing. It was not found in `D:\Nemesis-Server` or anywhere within three levels of D:\.
2. **The server on D: does not match the doc.** `D:\Nemesis-Server` is an unfinished build with `/v1/...` routes and Google sign-in. The doc describes a finished server with `/api/...` routes, device pairing and no Google sign-in. They look like different versions.
3. The doc names the package `gr.fletouris.stremiooffline`. The real package is `gr.fletouris.stremioffline`.
4. `History.itemFor()` fetches the whole library on every write (History.kt). That is acceptable against Stremio but too costly against a paged server, so it must read the cached snapshot instead.
5. Series watched state needs Cinemeta video ids to encode the bitfield. The app already has this path (`client.meta`).

## Proposed Phase 1 plan (once the contract is confirmed)

1. `NemesisClient`: base-URL list, endpoint race, Bearer auth, single-flight refresh, 429 backoff.
2. Pairing: device start, QR screen, poll, Keystore-backed token store (excluded from replication).
3. Replace `LibraryAccount` internals so `libraryItems()` builds Stremio-shaped items from the server and `putLibraryItems()` diffs into server calls.
4. Replace the account screens in the web UI and the `/api/account/*` routes.
