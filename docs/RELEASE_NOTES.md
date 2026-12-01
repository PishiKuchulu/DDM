# Dragon Download Manager — 1.12.0

## Rebrand
- Renamed Vertex Download Manager to Dragon Download Manager (DDM). Application ID `com.vertex.dm` and all package names are unchanged.
- New dragon launcher icon, adaptive-icon foreground/monochrome art and splash art.
- App name, widget title and Quick Settings tile label updated in English and Persian (brand name kept in English in Persian strings).

## Release signing
- `app/build.gradle.kts` now reads release signing from `keystore.properties` at the repo root when that file exists; without it the release build still configures, unsigned.
- Only `keystore.properties.example` (placeholder values) is committed. No keystore, password or `.p12` is in the repo.

## Fixes
- Settings now expose the default max-retries control (0–20), wired to `setDefaultMaxRetries`.
- Removed the dead analytics and crash-reporting switches: no such SDK exists and the app collects no analytics and sends no crash reports. (DataStore keys left in place.)
- App lock: unlock requires a 6-digit minimum PIN, matching the 6–12 creation policy; five consecutive wrong PINs trigger a lockout starting at 30 seconds and doubling up to 5 minutes.
- Files: torrent result directories now open as folders and delete recursively; open/share/delete failures are shown in a snackbar instead of being swallowed.
- Widget pause/resume action now uses `getForegroundService` on API 26+ instead of `getService`.
- Removed the no-op `LaunchedEffect` in the browser and the unused `autoStart` state/setter in Add Download.

## Verification
- Static source review completed. Local Gradle verification is blocked for this agent (build execution belongs to the coordinator); therefore this checkpoint is **not** marked BUILD_VERIFIED by this workspace.
- 229 `@Test` methods present in the source tree (counted by grep); execution pending.

# Dragon Download Manager — 1.10.0

## Phase F2 — BitTorrent Download Engine
- Activated jlibtorrent-backed torrent execution for `.torrent` and Magnet sources.
- Added tracker/DHT/peer/piece execution through libtorrent.
- Added live torrent progress, peer count and rate limiting.
- Added pause/resume/cancel integration with the existing download queue.
- Added scoped-storage publication for completed multi-file torrent directories.
- Added explicit F2 boundaries; file selection, seeding policy and crash-safe resume-data persistence remain later phases.



## Phase F1 — Torrent Foundation

- Added isolated `core:torrent` module backed by FrostWire jlibtorrent 2.0.12.9.
- Added `.torrent` metadata parsing and Magnet URI validation.
- Added BitTorrent v1/v2 info-hash metadata models.
- Added torrent path traversal/absolute-path validation and metadata/file-count limits.
- Added single native torrent session lifecycle boundary for F2.
- Added Room v4→v5 migration with durable torrent metadata and unique info-hash indexes.
- Added transactional torrent repository and F1 import use case.
- Existing `DownloadEngine` explicitly rejects `TORRENT` records until F2 instead of accidentally probing Magnet/torrent URIs as HTTP downloads.
- No peer/DHT/tracker download implementation is claimed in F1.

### Verification

Static source review completed. Local Gradle verification is blocked in this environment because the Gradle distribution host is unreachable; therefore this checkpoint is **not** marked BUILD_VERIFIED by this workspace.
# Release Notes — 1.3.1 Production Hardening

## Security
- Replaced plaintext proxy-password persistence with Android Keystore-backed AES-GCM encryption.
- Added one-time migration of legacy plaintext proxy passwords; migration removes the credential if secure storage cannot be established.
- Keystore credentials are intentionally not user-authentication-bound so background downloads can authenticate without an interactive prompt.
- Credential values are never logged.

## Repository hygiene
- Removed `PFP_UIUX_INTEGRATION*.json` and `project_inventory.json` from the application source tree. These were generator/inspection artifacts, not runtime assets.
- Kept the human-maintained `design-system/` and documentation as the durable UI/UX contract.

## UI/UX
- Retains the PFP-derived design-system baseline and UI/UX Pro Max principles: semantic tokens, restrained visual hierarchy, 48dp touch targets, explicit states, RTL-safe layout, and accessible status communication.

## Verification
- Static security audit and repository hygiene checks are included in this release.
- Full Gradle compilation/device verification must be run in an Android environment with the project wrapper and SDK available.


## v1.4.0 — Phase A Core Download Expansion

- Added non-DRM HLS VOD (`.m3u8`) support with master playlist variant selection, segment concurrency and ordered assembly.
- Added static non-DRM DASH (`.mpd`) SegmentTemplate support with initialization/media assembly.
- Added persistent daily download scheduling with weekday selection, cross-midnight windows, optional Wi-Fi gating and WorkManager wake-up.
- Extended duplicate URL detection to completed downloads.
- Added Room migration v2→v3 for persisted download pipeline kind.
- Live/DRM media is rejected explicitly rather than downloaded as a corrupt manifest/file.

Build/runtime verification remains an environment-dependent compliance item and is not claimed by this source-only delivery.
