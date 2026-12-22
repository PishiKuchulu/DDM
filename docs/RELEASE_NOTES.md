# Vertex Download Manager — 1.12.0 (Feature Gap Closure)

## Highlights
- **Core Engine & Protocols:** Raised connections to 1–32 (default 8), added zero-dependency FTP/FTPS with `REST` resume, expired-link refresh without losing partial progress, `429` + `Retry-After` handling, adaptive connection throttling, runtime HTML-response detection, mid-transfer network/battery/storage gating, redirect security (depth cap, cross-origin credential stripping, HTTPS→HTTP downgrade guard), RFC 3230 `Digest` & `SHA-512` verification, FAT32 >4 GiB warning, and atomic assembly.
- **BitTorrent Completion:** Swappable `TorrentEngine` interface + `LibTorrentEngine`, pre-start & live selective file priority, sequential + first/last piece priority, force recheck & re-announce, add tracker, 5-tab Torrent Details UI (Overview/Files/Peers/Trackers/Pieces), seeding ratio/time stop policy, DHT/PeX/UPnP/µTP/LSD & MSE/PE encryption settings, VPN kill-switch, fast-resume persistence, remote `.torrent` URL auto-import, and one-time legal/IP-exposure notice.
- **Streaming & Browser:** Multi-tab built-in browser with persisted bookmarks & history, search fallback, incognito, desktop mode, file upload, host-based AdBlock + popup blocker, `shouldInterceptRequest` media sniffer, HLS/DASH quality picker, WebView cookie forwarding, Link Grabber, cleartext AES-128 HLS decryption (with strict DRM refusal), companion subtitles, and DASH A+V MP4 `MediaMuxer` remuxing.
- **Files, Background, Privacy & Automation:** Multiple named queues, transactional bulk enqueue with `[001-100]` numeric patterns & IDM `.ef2` import, folder organization templates, Recycle Bin (soft-delete, restore, 30-day auto-purge), manual & auto ZIP extract, APK launch security warning, VirusTotal SHA-256 hash-only lookup, Android 14+ UIDT `JobService`, Android 15 `onTimeout` graceful handoff, scoped `WakeLock`/`WifiLock`, DoH DNS (Cloudflare/Quad9/AdGuard/Custom), standalone `FLAG_SECURE`, `SecretRedactor`, encrypted Backup/Restore (PBKDF2 + AES-256-GCM), token-gated Tasker/Automate Intent API, adaptive tablet `NavigationRail`, and full EN/FA parity.
- **Database:** Non-destructive Room v5 → v6 migration (`torrent_files`, `download_queues`, Recycle Bin & torrent columns) with full v1→v6 migration tests.

### Verification
- `tools/phase_e_static_audit.py`: **PASS**.
- Deep static validator (XML, 100% EN↔FA parity, balanced Kotlin syntax, internal import & string-resource resolution across 182 Kotlin files): **PASS**.
- Gradle compile/test execution is **BLOCKED_BY_ENVIRONMENT** (Android SDK not installed on this workstation); run `./gradlew testDebugUnitTest assembleDebug` on Android SDK 35 CI before publishing.

---

# Vertex Download Manager — 1.10.0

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
