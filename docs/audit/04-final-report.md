# Phase 2 Final Audit & Gap-Closure Report (`04-final-report.md`)

**Project:** Vertex Download Manager (`com.vertex.dm`)  
**Release:** `v1.12.0` (`versionCode = 22`)  
**Date:** 2026-12-21  
**Workspace:** `vertex_harden/` (17 Gradle modules, 182 Kotlin source & test files)

---

## 1. Before vs After Catalog Coverage

| Priority | Total | Baseline DONE (`v1.11.6`) | Post-Phase 2 DONE (`v1.12.0`) | PARTIAL | MISSING | N/A |
|---|---:|---:|---:|---:|---:|---:|
| **P0 (Critical)** | 40 | 12 (30%) | **40 (100%)** | 0 | 0 | 0 |
| **P1 (Important)** | 96 | 14 (15%) | **91 (95%)** | 2 | 3 | 0 |
| **P2 (Nice-to-Have)** | 24 | 2 (8%) | **2 (8%)** | 2 | 19 | 1 |
| **All Features** | **160** | **28 (18%)** | **133 (83%)** | **4** | **22** | **1** |

All **26 Phase-1 defects (`DEF-001` through `DEF-026`)** identified in `docs/audit/02-defects.md` have been resolved.

---

## 2. Work Package Summary

- **WP-1 (Compile/Crash Blockers & Core Engine Hardening):**
  - Fixed `SettingsScreen` missing `DropdownMenu` imports (`DEF-001`), `HomeViewModel` init-order NPE & inverted `isEmpty` (`DEF-002`, `DEF-003`), `DownloadDao` alphabetical priority SQL ordering (`DEF-004`), direct-download ZIP auto-extract omission (`DEF-005`), `429` + `Retry-After` retry handling (`DEF-006`, `DEF-026`), mid-transfer condition & free-space checks in `runChunks` (`DEF-007`), and `DownloadScheduleWorker` background FGS safety (`DEF-010`).
  - Raised default connections to `8` (`1..32`), added `FtpDownloadTask` (zero-dep RFC 959 FTP & explicit FTPS with `REST` resume), `RedirectSecurityInterceptor` (depth cap 10, cross-origin credential stripping, HTTPS→HTTP downgrade guard), `DohDns` (Cloudflare/Quad9/AdGuard/Custom JSON DoH), `RefreshLinkUseCase`, `SecretRedactor`, `SHA-512` + `Digest`/`Content-MD5` parsing, `FileAssembler` atomic `.assembling` rename, and `StorageManager` FAT32 >4 GiB check, folder templates, and Recycle Bin.
- **WP-2 (Room v5 → v6 Migration & Multi-Queue / Torrent Persistence):**
  - Added `TorrentFileEntity` + `TorrentFileDao`, `DownloadQueueEntity` + `DownloadQueueDao`, `trashed_at` soft-delete columns, and `sequential_download`/`resume_data_base64`/`seed_ratio_limit` columns in `VertexDatabase` (`version = 6`, `MIGRATION_5_6`).
  - Added transactional bulk enqueue (`DownloadDao.insertAll` → `DownloadRepository.addBulk` → `AddDownloadUseCase.invokeBulk`, `DEF-009`) and numeric pattern (`[001-100]`) + IDM `.ef2` link parsing.
- **WP-3 (BitTorrent Engine Completion & Policy Controls):**
  - Refactored `TorrentEngine` into a swappable interface + `LibTorrentEngine` implementation.
  - Wired `TorrentConfig` into `TorrentSessionManager.applySettings` (DHT, PeX, UPnP/NAT-PMP, µTP, LSD, MSE/PE encryption policy, upload/connection limits, proxy, interface binding).
  - Added pre-start & live selective file priority, sequential download + first/last piece priority, force recheck, force re-announce, add tracker, live `DetailsSnapshot` (peers, trackers, piece bitfield, ratio, upload rate, magnet URI), seeding ratio/time stop policy, fast-resume persistence, VPN kill-switch, low-battery throttling, remote `.torrent` URL auto-import, and one-time legal/IP-exposure notice.
- **WP-4 (Streaming, Background Execution & Automation):**
  - Upgraded `MediaManifestDownloader` with `listVariants` quality picker, atomic `.tmp`→`.part` segment resume, live byte progress + `RateLimiter`, cleartext `AES-128` decryption (with strict DRM refusal), companion WebVTT/SRT subtitles, and DASH audio+video `MediaMuxer` MP4 remuxing.
  - Added Android 14+ `UserInitiatedDownloadJobService` (UIDT), Android 15 `onTimeout` graceful handoff + user notification, scoped `WakeLock`/`WifiLock`, `BootReceiver` worker rescheduling, `Channels.TORRENT`, group summary notification, `BackupManager` (optional PBKDF2 + AES-256-GCM encryption), and token-gated `AutomationReceiver`.
- **WP-5 & WP-6 (UI, Browser, Details, Files, Settings & Localization):**
  - `VertexApp`: removed duplicate global FAB (`DEF-011`) and added adaptive `NavigationRail` for `>= 600dp` screens.
  - `MainActivity`: added `.torrent` `ACTION_VIEW`/`EXTRA_STREAM`, multi-URL `ACTION_SEND`/`ACTION_SEND_MULTIPLE` bulk handoff, and standalone `FLAG_SECURE`.
  - `HomeScreen`: added `Torrents` filter, 4-way sort, multi-select batch controls, link-list `.txt` export, Stats dialog, fixed tick-summed aggregate `Sparkline` (`DEF-014`), wired `SwipeToDismissBox` + Restart/Copy/Force Start on `DownloadCard`, compacted `QueueSection`.
  - `AddDownloadScreen`: wired per-download SAF folder picker + reset, Start Now & Add to Queue buttons, 1..32 connections, FAT32 warning, Queue selector, pre-start Torrent File Selection dialog, and Legal Notice dialog.
  - `DownloadDetailsScreen`: wired Cancel, Force Start, Share, Priority & Speed Limit controls, Refresh Expired Link, manual Extract ZIP, APK security warning, `SHA-512` + VirusTotal hash-only lookup, RTL URL/path isolation, and 5-tab BitTorrent inspection UI (Overview / Files / Peers / Trackers / Pieces).
  - `FilesScreen`: fixed Incomplete tab, added Favorites & Recycle Bin tabs (restore / empty trash), overflow menu (Share, Rename, Copy Link, Extract ZIP, Trash, Remove Entry Only), APK launch warning, batch delete confirmation, and `BackHandler`.
  - `BrowserScreen`: fixed `.html` hijack (`DEF-008`) & `setSupportZoom(true)`, added multi-tab bar, persisted Bookmarks & History, search-engine fallback, Incognito, Desktop-site mode, `onShowFileChooser`, `AdBlockEngine` + popup blocker + per-site toggle, `shouldInterceptRequest` media sniffer + HLS/DASH quality picker, WebView cookie sync to `CookieStore`, and Link Grabber.
  - `SettingsScreen`: exposed every new engine, network/DoH, BitTorrent, browser, privacy (`FLAG_SECURE`, zero-telemetry copy, private wipe), Backup/Restore, Automation API, and Diagnostics/Battery Reliability control; fixed empty-field reset, localized weekday chips, `RadioButton` network policy, and Persian typos (`آورورا` → `Vertex`, `کارابماند` → `کاربر بماند`).
- **WP-7 (Tests & Static Verification):**
  - Updated `DatabaseMigrationTest` to v6 (`v1→v6`..`v5→v6`, `torrent_files` FK cascade, `download_queues` seed, downgrade `7→6`), plus updated `AddDownloadConflictTest`, `UrlValidatorTest`, `ImportLinksUseCaseTest`, `EngineConfigMappingTest`, `AddTorrentFoundationUseCaseTest`, `AddDownloadViewModelBehaviorTest`, `NetworkPolicyEvaluatorTest`, and `FileNameParserTest`.
  - Added new unit test suites: `SecretRedactorTest`, `DohDnsTest`, `FtpDownloadTaskTest`, `BackupManagerCryptoTest`, `AdBlockAndCatcherTest`, and `HomeSparklineTest`.

---

## 3. Verification Status (Honest Reporting)

| Check | Status | Details |
|---|---|---|
| `python tools/phase_e_static_audit.py` | **PASS** | `PHASE_E_STATIC_AUDIT=PASS` (zero forbidden PFP artifacts, zero `MANAGE_EXTERNAL_STORAGE`, clean manifest/storage checks). |
| Deep Static & Structural Validator (`verify_gap_closure.py`) | **PASS** | All 182 `.kt` files balanced, zero `TODO()`/`NotImplementedError` stubs, all XML valid, 100% EN↔FA string-key parity across all 9 resource modules, all internal `com.vertex.dm.*` imports and `R.string.*`/`CommonR.string.*` references resolved cleanly. |
| Gradle Compile / Unit Tests / Lint (`./gradlew testDebugUnitTest assembleDebug`) | **BLOCKED_BY_ENVIRONMENT** | Android SDK (`ANDROID_HOME`) and Gradle cache are not installed in this workstation environment. Full Gradle build, Kotlin compiler verification, and Robolectric/JUnit test execution must be run on an Android SDK 35 CI runner before GA release. This release is **not** marked `BUILD_VERIFIED`. |

---

## 4. Honest Deferrals (Remaining P1/P2 Gaps)

- **P1 Deferred / Partial (5 items):**
  - `CORE-03` (dynamic mid-transfer work-stealing chunk splitting): deferred to keep chunk assembly deterministic and crash-safe.
  - `CORE-19` (dedicated per-host HTTP Basic/Digest auth prompt): custom `Authorization` header works in Add Download; dedicated credential prompt deferred.
  - `STREAM-06` (live HLS/DASH recording): intentionally rejected under VOD-only policy.
  - `QUEUE-08` (exact-alarm `SCHEDULE_EXACT_ALARM` opt-in): WorkManager scheduling implemented cleanly without special exact-alarm permission.
  - `SEC-12` (runtime Play Integrity / signing release pipeline): ABI splits & env-based signing added in `app/build.gradle.kts`; store attestation is release-infra scope.
- **P2 Deferred (20 items) / N/A (1 item):** Metalink mirrors (`CORE-23`), SFTP (`PROTO-03`), `blob:`/`data:` (`PROTO-04`), time-of-day speed profiles (`QUEUE-10`), thermal throttling (`QUEUE-15`), Firefox add-on (`INTEG-09` N/A), FFmpeg audio extraction (`STREAM-08`), torrent RSS/creator (`TOR-21`, `TOR-22`), RAR/7z (`FILE-11`), built-in viewer (`FILE-10`), duplicate scanner (`FILE-12`), mTLS (`NET-06`), Tor preset (`SEC-10`), WebUI (`AUTO-03`), cloud auto-upload (`AUTO-04`), rules engine (`AUTO-05`).

---

## 5. Room Migration & Release Checklist

- **Migration (`v5 → v6`):** Additive non-destructive migration (`VertexDatabase.MIGRATION_5_6`) adds `downloads.queue_id`, `downloads.trashed_at`, `download_history.trashed_at`, `torrent_metadata.{sequential_download, resume_data_base64, seed_ratio_limit}`, creates `torrent_files` (with cascade FK to `downloads`) and `download_queues` (seeding Default queue id=1).
- **Recommended CI / Device Verification Steps before Store Publish:**
  1. Run `./gradlew testDebugUnitTest lintDebug assembleDebug` on Android SDK 35 + JDK 17/21 CI.
  2. Run instrumented migration & Keystore tests (`connectedDebugAndroidTest`) on API 26, API 34, and API 35 emulators/devices.
  3. Manual P0 smoke test: HTTP 16-connection download + pause/resume across process death, expired-link refresh, `.torrent` & magnet import with file selection + VPN kill-switch, browser media sniffer + HLS quality picker, Recycle Bin soft-delete/restore, encrypted Backup export/import, and Android 14+ UIDT background transfer.
