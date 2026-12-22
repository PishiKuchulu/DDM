# Phase 1 — Prioritized Implementation Plan (`03-plan.md`)

Work packages are ordered strictly: **P0 gaps & critical/build defects first**, then **P1 high-value gaps**, then **P2 quick wins**. Every work package includes engine + data + UI + EN/FA localization + tests.

---

## WP-1 — Critical Bug & Build Stabilization (P0 Blockers)
- **Targets:** `DEF-001`, `DEF-002`, `DEF-003`, `DEF-004`, `DEF-005`, `DEF-006`, `DEF-007`, `DEF-009`, `CORE-02`, `CORE-06`, `CORE-09`, `CORE-10`, `CORE-13`, `CORE-14`, `CORE-15`, `CORE-16`, `CORE-17`, `SEC-01`, `SEC-02`, `SEC-04`, `SEC-06`
- **Scope:**
  1. Fix missing `DropdownMenu`/`DropdownMenuItem` imports in `SettingsScreen.kt` (`DEF-001`).
  2. Fix `HomeViewModel` init-order NPE (`DEF-002`) and inverted `HomeUiState.isEmpty` (`DEF-003`).
  3. Fix `DownloadDao` SQL priority ordering (`CASE priority WHEN 'HIGH' THEN 3 ...`, `DEF-004`).
  4. Wire `autoExtractArchives` into `DownloadEngine.finishDownload` (`DEF-005`).
  5. Upgrade `ChunkDownloadTask` & `VertexError`: `429` + `Retry-After` parsing, `401` → `PermissionDenied`, HTML-instead-of-file runtime detection (`CORE-11`), `TlsError` (`NET-05`), `ErrorCategory`, `Last-Modified` fallback for `If-Range`, pre-allocation (`CORE-15`), `MAX_CONNECTIONS = 32` / default `8` (`CORE-02`).
  6. Add mid-transfer `gateRuntimeConditions` + free-space check in `DownloadEngine.runChunks` (`DEF-007`, `CORE-14`), adaptive concurrency throttle on `429`/`503` (`CORE-04`), and fix retry delay ordering (`DEF-026`).
  7. Add `SecretRedactor` (`SEC-06`), HTTPS→HTTP downgrade & cross-origin header stripping interceptor (`CORE-16`, `SEC-04`), Unicode bidi/deceptive double-extension sanitization (`SEC-01`), canonical path guard in `StorageManager.prepareTarget` (`SEC-02`), and FAT32 >4 GiB check (`CORE-13`).
  8. Add transactional bulk insert (`DownloadDao.insertAll` + `DownloadRepository.addBulk`, `DEF-009`, `QUEUE-05`) and numeric pattern expansion + IDM `.ef2` support in `ImportLinksUseCase` (`INTEG-05`, `AUTO-05`).
- **Risks:** `ChunkDownloadTask` signature/error changes must preserve existing `ChunkDownloadTaskTest` contracts.
- **Acceptance tests:** Unit tests for `SecretRedactor`, `FileNameParser` double-ext/RLO, `ChunkDownloadTask` (`429` + `Retry-After`, `401`, HTML detection), `ImportLinksUseCase` numeric patterns, `DownloadDao` priority order.

---

## WP-2 — Background Execution, UIDT Jobs, Notifications & Network Policies (P0/P1)
- **Targets:** `BG-01`, `BG-02`, `BG-03`, `BG-05`, `BG-06`, `BG-07`, `BG-08`, `BG-09`, `NOTIF-01`, `NOTIF-04`, `NOTIF-05`, `NOTIF-06`, `QUEUE-06`, `QUEUE-07`, `QUEUE-08`, `QUEUE-09`, `QUEUE-12`, `NET-01`, `NET-02`, `NET-03`, `NET-05`, `DEF-010`
- **Scope:**
  1. Declare `RUN_USER_INITIATED_JOBS` and `WAKE_LOCK` in `AndroidManifest.xml`; implement `UserInitiatedDownloadJobService` (API 34+ UIDT `JobService` calling `setNotification`, `setEstimatedNetworkBytes`, DB-backed persistence, graceful `onStopJob`) + `DownloadServiceController` scheduling UIDT on API 34+ with `DownloadService` FGS fallback (`BG-01`).
  2. Add timeout notification with one-tap Resume on Android 15 `onTimeout` (`BG-03`).
  3. Add scoped `WakeLock` + `WifiLock` in `DownloadService` only while `activeCount > 0` (`BG-08`).
  4. Reschedule `DownloadScheduleWorker` + `CleanupWorker` in `BootReceiver` (`BG-05`) and handle Android 12+ `ForegroundServiceStartNotAllowedException` gracefully (`BG-06`, `DEF-010`).
  5. Upgrade `DownloadNotifications`: add ETA to `activeNotification` (`NOTIF-01`), add `TORRENT` channel (`NOTIF-04`), post real `setGroupSummary(true)` notification (`NOTIF-05`), honor completion sound/vibration settings (`NOTIF-06`).
  6. Add Data Saver awareness in `ConnectivityNetworkMonitor` & `NetworkPolicyEvaluator` (`QUEUE-12`), `CELLULAR_ONLY` policy (`NET-03`), separate mobile speed limit (`QUEUE-09`), post-completion action (`QUEUE-07`), RFC 8484 DoH DNS (`DohDns`, `NET-02`), and SOCKS5 `Authenticator` (`NET-01`).
- **Acceptance tests:** Unit tests for `NetworkPolicyEvaluator` (Data Saver, `CELLULAR_ONLY`), `DohDns` wire parsing, `DownloadNotifications` ETA/channels/group summary.

---

## WP-3 — Room v5→v6 Migration & Complete BitTorrent Subsystem (P0/P1)
- **Targets:** `TOR-01`, `TOR-02`, `TOR-03`, `TOR-04`, `TOR-05`, `TOR-06`, `TOR-08`, `TOR-09`, `TOR-11`, `TOR-12`, `TOR-13`, `TOR-14`, `TOR-15`, `TOR-16`, `TOR-17`, `TOR-18`, `TOR-21`, `TOR-23`, `TOR-24`, `PROTO-06`, `INTEG-02`, `QUEUE-02`, `FILE-06`
- **Scope:**
  1. Room **v5 → v6 migration** (`MIGRATION_5_6` in `VertexDatabase.kt` + migration test in `DatabaseMigrationTest.kt`):
     - New `torrent_files` table (`download_id` FK CASCADE, `file_index`, `path`, `size_bytes`, `priority`, `selected`, `renamed_path`).
     - New `download_queues` table (`id`, `name`, `max_concurrent`, `speed_limit_bps`, `wifi_only`, `is_default`) + `downloads.queue_id` column (`INTEGER NOT NULL DEFAULT 1`).
     - Add `downloads.trashed_at` (`INTEGER DEFAULT NULL`) for Recycle Bin (`FILE-06`).
     - Add `torrent_metadata.sequential_download` (`INTEGER NOT NULL DEFAULT 0`), `torrent_metadata.resume_data_base64` (`TEXT DEFAULT NULL`), `torrent_metadata.seed_ratio_limit` (`REAL NOT NULL DEFAULT 0.0`).
  2. Extract `interface TorrentEngine` + `LibTorrentEngine` implementation (`TOR-01`); configure ABI splits in `app/build.gradle.kts`.
  3. Extend `TorrentEngine` & `TorrentSessionManager` with:
     - `TorrentSettings` (`SettingsPack`: DHT, PeX, UPnP/NAT-PMP, µTP, LSD, encryption `DISABLED|PREFERRED|FORCED`, global down/up/connections/peers, SOCKS5/HTTP proxy, interface binding, IP filter).
     - Per-file selection & priorities (`IGNORE|NORMAL|HIGH|MAX`), sequential download + first/last piece priority, force recheck, tracker add/remove/re-announce, live peers/trackers/pieces-bitfield snapshot, seeding with ratio/time stop caps & upload limit, fast-resume persistence, VPN kill-switch (`TOR-17`), private-torrent enforcement (`TOR-18`), battery connection throttling (`TOR-23`).
  4. Add `.torrent` HTTP URL auto-import (`TOR-02`, `PROTO-06`) and `ACTION_VIEW` `.torrent` intent filter (`INTEG-02`).
  5. Add one-time Torrent Legal & IP-Exposure Notice dialog (`TOR-24`).
- **Acceptance tests:** `DatabaseMigrationTest` v1..v5 → v6, `TorrentSettings` mapping tests, `TorrentFileDao` & `DownloadQueueDao` tests.

---

## WP-4 — Streaming (HLS/DASH) & FTP/FTPS + Core Engine Enhancements (P1)
- **Targets:** `STREAM-01`, `STREAM-02`, `STREAM-03`, `STREAM-04`, `STREAM-05`, `STREAM-07`, `PROTO-02`, `CORE-11`, `CORE-12`, `CORE-19`, `CORE-20`, `CORE-21`, `CORE-25`
- **Scope:**
  1. `MediaManifestDownloader`: expose `listVariants`, atomic `.tmp -> .part` segment writes, live download byte progress + speed + `RateLimiter`, AES-128 (`METHOD=AES-128`) decryption while strictly refusing DRM (`SAMPLE-AES`/Widevine/FairPlay), subtitle track download (`.vtt`/`.srt`), and Android `MediaExtractor`+`MediaMuxer` MP4 remux + DASH separate audio+video muxing (`STREAM-01..05, 07`).
  2. `FtpDownloadTask`: lightweight RFC 959 FTP/FTPS (`AUTH TLS`, `PASV`, `REST`, `SIZE`) with resume support (`PROTO-02`).
  3. `RefreshLinkUseCase` + `DownloadDao.updateUrl` (`CORE-12`), `LinkProber` `HEAD` fallback + `Digest`/`Content-MD5` parsing + `CookieStore` forwarding (`CORE-20`, `CORE-25`), `SHA-512` support (`CORE-20`), origin Basic auth (`CORE-19`).

---

## WP-5 — UI/UX Polish, Compact Density, Browser Upgrade, Files & Details (P0/P1)
- **Targets:** `UI-01`, `UI-02`, `UI-03`, `UI-04`, `UI-05`, `UI-07`, `UI-08`, `UI-09`, `UI-10`, `UI-11`, `FILE-01`, `FILE-04`, `FILE-05`, `FILE-06`, `FILE-08`, `FILE-09`, `FILE-13`, `INTEG-01`, `INTEG-04`, `INTEG-06`, `INTEG-07`, `BROWSER-01..06`, `DEF-008`, `DEF-011..020`
- **Scope:**
  1. **Shell & Adaptive (`VertexApp`)**: Remove duplicate global FAB (`DEF-011`), switch to `NavigationRail` on `width >= 600.dp` (`UI-08`), declare `android:enableOnBackInvokedCallback="true"` (`UI-10`), fix `AppLockScreen`/`OnboardingScreen` insets (`DEF-016`).
  2. **Home (`HomeScreen`)**: Compact `TopAppBar` with toggleable search + sort + multi-select bulk actions + link export (`INTEG-07`), streamlined `SpeedHeader` with fixed aggregate sparkline (`DEF-014`) + Statistics sheet (`UI-05`), `TORRENTS` filter chip (`UI-01`), wire `onRestart`/`onCopyLink` + transport kind badges + swipe-to-pause/resume (`UI-03`, `UI-04`), compact `ReorderableQueueRow`.
  3. **Add Download (`AddDownloadScreen`)**: Remove oversized hero (`DEF-013`), wire per-download SAF folder picker (`FILE-01`, `DEF-017`), explicit **"Start now"** and **"Add to queue"** actions (`INTEG-04`), queue selector (`QUEUE-02`), scrollable `CategoryChips`, FAT32 >4 GiB warning (`CORE-13`), pre-start torrent file-selection sheet (`TOR-03`), legal notice gate (`TOR-24`), Skip option on `ConflictDialog` (`CORE-21`), and multi-URL `ACTION_SEND_MULTIPLE` bulk handoff (`INTEG-01`).
  4. **Details (`DownloadDetailsScreen`)**: Wire Cancel, Share, Refresh Expired Link (`CORE-12`), Priority/Speed-limit edit, custom headers view, `SHA-512` + VirusTotal hash-only link (`FILE-13`), manual Extract ZIP, APK security warning (`FILE-09`, `SEC-07`), and full **Torrent Detail Tabs** (Overview, Files with selection/priority, Peers, Trackers with add/re-announce, Pieces map, Force Recheck, Force Start, Sequential toggle, Share Magnet — `TOR-03, 04, 06, 11, 14, 15, 20`).
  5. **Files (`FilesScreen`)**: Fix `FilesFilter.INCOMPLETE` (`DEF-015`), add Favorites & Recycle Bin tabs/restore (`FILE-06`), add overflow menu (Open with APK warning, Share, Rename, Copy link, Extract ZIP, Delete to trash / permanently), fix batch delete confirmation & real snackbar count, add `BackHandler`.
  6. **Browser (`BrowserScreen`)**: Fix `.html` hijack (`DEF-008`), add multi-tab bar, bookmarks, history, search-engine fallback, incognito toggle, desktop mode, `AdBlockEngine` host/popup filter with per-site toggle, `shouldInterceptRequest` media sniffer + Detected Media quality-picker sheet (`BROWSER-02..03`), Link Grabber sheet (`INTEG-06`), cookie/Referer/UA forwarding (`BROWSER-04`), file upload chooser (`BROWSER-06`), and `BackHandler`.

---

## WP-6 — Complete Settings, Diagnostics, Backup/Restore, Automation & Localization (P0/P1)
- **Targets:** `SET-01`, `SET-02`, `AUTO-01`, `AUTO-02`, `SEC-09`, `SEC-10`, `SEC-11`, `BG-07`, `DEF-018`, `DEF-019`, `DEF-020`, `DEF-025`
- **Scope:**
  1. Complete `SettingsScreen`: expose `defaultMaxRetries`, mobile speed limit, Data Saver toggle, filename template, completion sound/vibration, post-completion action, DoH DNS selector, `blockCleartextHttp`, standalone `FLAG_SECURE`, cookie count/clear, complete **Torrent Settings** section (DHT/PeX/UPnP/µTP/LSD/encryption w/ honest copy/seeding/ratio/time/upload limit/connections/VPN kill-switch/interface), **Browser Settings** (adblock, default search engine), **Backup & Restore** (`AUTO-01`), **Tasker/Automate Intent API** token & toggle (`AUTO-02`), and **Diagnostics & Background Reliability Guide** (`SET-02`, `BG-07`, permission status, battery optimization + OEM guides, storage status, redacted diagnostic export, Reset all settings).
  2. Fix all Persian translations (`آورورا` → `Vertex`, `کارابماند` → `کاربر بماند`, `%` formatting), eliminate all hardcoded English strings across modules, and isolate LTR URLs/paths/metrics in RTL (`DEF-018`..`020`).

---

## WP-7 — Verification, Final Audit Update, Changelog & Repackaging
- Run `tools/phase_e_static_audit.py`, XML/Kotlin/EN-FA key-parity validators, and all unit/build checks possible in environment (recording environment limits honestly).
- Update `docs/audit/01-gap-matrix.md` with post-implementation statuses & evidence.
- Write `docs/audit/04-final-report.md` and update `docs/RELEASE_NOTES.md`, bump `versionName = "1.12.0"` (`versionCode = 22`), and package `VertexDownloadManager-v1.12.0-GapClosure.zip`.
