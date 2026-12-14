# AtlasMedia client: portable design

Goal: Android first, with Windows and web players possible later without rewriting the server logic.

## Layers

1. **Contract**: `docs/nemesis-openapi.yaml` (copied from the server repo, 234a7d6). It is the single source of truth. A web or TypeScript player generates its client from this file.
2. **`:nemesis-core`** (new Gradle module, pure Kotlin/JVM, no `android.*` imports): the server client and the logic that must behave identically on every platform.
   - Base-URL handling (path-prefix safe joins), endpoint race, `/health` and `/api` probing keyed by `instanceId`.
   - Device pairing: start, poll with `interval` and 429 back-off, single-use token handling.
   - Token lifecycle: single-flight refresh at about 80% of TTL and on 401, refresh-token rotation, error-code handling.
   - Library item translation and the watched-bitfield codec (moved out of `History.kt`), so Android, Windows (JVM) and any Kotlin/JS target share one implementation.
   - Write-path diffing, progress coalescing and the queued outbox for changes made while the server is unreachable.
3. **Platform ports** (interfaces in core, implemented per platform):
   - `HttpTransport` (Android/Windows: OkHttp; web: `fetch`)
   - `TokenStore` (Android: Keystore; Windows: DPAPI/Credential Locker; web: IndexedDB with a non-extractable key)
   - `Clock`, `Logger` (never logs tokens or ingress URLs)
4. **`:app`** (Android): ports, the QR pairing screen, `LibraryAccount` rewired onto core, and the web UI served from `assets/web`.

## Why this fits Windows and web

- The existing player UI is already a web app (`assets/web`). With the server on the contract, it can later run in a browser or a desktop shell, talking to the server directly with the same pairing flow.
- JSON handling in core uses a portable parser, not `org.json` from Android.

## Decisions to keep stable

- Tokens are keyed by `(instanceId, profileId)`, never by URL.
- Session tokens are never part of Config Master replication or backups.
- Addon URLs and debrid keys never go to the server.
