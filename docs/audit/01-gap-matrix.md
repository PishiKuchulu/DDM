# Feature Gap Matrix — Post-Phase 2 (`01-gap-matrix.md`)

**Version:** `Vertex Download Manager v1.12.0` (`versionCode = 22`, 17 Gradle modules)
**Audit Baseline → Post-Implementation:** `v1.11.6` → `v1.12.0`
**Legend:** `DONE` (implemented & wired end-to-end) · `PARTIAL` (partially implemented with honest remaining scope) · `MISSING` (explicitly deferred) · `N/A` (outside APK / platform scope)

---

## Summary Counts (Baseline v1.11.6 → Post-Phase 2 v1.12.0)

| Priority | Baseline DONE | Post DONE | Post PARTIAL | Post MISSING | Post N/A | Total |
|---|---:|---:|---:|---:|---:|---:|
| **P0** | 12 | **40** | 0 | 0 | 0 | **40** |
| **P1** | 14 | **91** | 2 | 3 | 0 | **96** |
| **P2** | 2 | **2** | 2 | 19 | 1 | **24** |
| **Total** | **28** | **133** | **4** | **22** | **1** | **160** |

---

## 4.1 CORE ENGINE (`CORE-01` – `CORE-25`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| CORE-01 | Segmented multi-connection download via `Range` + fallback | P0 | DONE | DONE | `ChunkPlanner.kt:plan`, `ChunkDownloadTask.kt:execute`, `LinkProber.kt:probe` | Verified & retained. |
| CORE-02 | Configurable connection count per download (default 8, upper 32) | P0 | PARTIAL | DONE | `UserPreferences.kt:defaultConnections` (8), `ChunkPlanner.kt:MAX_CONNECTIONS` (32), `AddDownloadScreen.kt` (1..32), `SettingsScreen.kt` (1..32) | Default raised to 8; slider & validation 1..32. |
| CORE-03 | Dynamic segmentation (split largest remaining segment) | P1 | MISSING | MISSING | `ChunkPlanner.kt:plan` | Deferred to follow-up release (static segmentation up to 32 chunks works reliably without file-offset race complexity). |
| CORE-04 | Adaptive connection count (`429`/`503`) + per-host cap | P1 | PARTIAL | DONE | `DownloadEngine.kt:withServerConnectionLimit`, adaptive permit reduction on `429`/`503` | Per-host cap + adaptive throttle active. |
| CORE-05 | Resume after network loss, app close, process kill, reboot | P0 | PARTIAL | DONE | `DownloadChunkEntity.kt`, `DownloadEngine.kt:runChunks` (mid-transfer gate), `LibTorrentEngine.kt:saveResumeData`, `BootReceiver.kt` | Mid-transfer checks + torrent fast-resume + reboot restoration wired. |
| CORE-06 | Validate remote file before resume (`ETag`/`Last-Modified`/`If-Range`) | P0 | DONE | DONE | `ChunkDownloadTask.kt:execute` (`If-Range` ETag + `Last-Modified` fallback) | `Last-Modified` fallback added. |
| CORE-07 | Periodic checkpointing of segment progress | P1 | DONE | DONE | `DownloadEngine.kt:flushProgress` | 1 Hz flush + flush on pause/error. |
| CORE-08 | Detect servers claiming Range but answering `200` | P1 | DONE | DONE | `ChunkDownloadTask.kt:execute` (`RestartFromZero`) | Tested in `ChunkDownloadTaskTest`. |
| CORE-09 | Retry with exponential backoff + jitter + `Retry-After` | P0 | PARTIAL | DONE | `ChunkDownloadTask.kt:parseRetryAfterMs`, `DownloadEngine.kt:runChunkWithRetry`, `DownloadRepositoryImpl.kt:add`, `SettingsScreen.kt` | `429` maps to retryable `ServerError(429, retryAfterMs)`, delay order fixed, `defaultMaxRetries` wired. |
| CORE-10 | Error classification with readable messages | P0 | PARTIAL | DONE | `VertexError.kt:ErrorCategory` (`RETRYABLE`/`PERMANENT`/`USER_ACTION`), `ChunkDownloadTask.kt` (`401`→`PermissionDenied`) | Actionable categories + redacted messages. |
| CORE-11 | Detect HTML page returned instead of file | P1 | PARTIAL | DONE | `AddDownloadUseCase.kt`, `ChunkDownloadTask.kt` (`VertexError.HtmlResponseDetected`) | Checked both at probe and runtime transfer. |
| CORE-12 | Expired-link refresh without losing progress | P1 | MISSING | DONE | `RefreshLinkUseCase.kt:invoke`, `DownloadDao.kt:updateUrl`, `DownloadDetailsScreen.kt` | Probes replacement URL, checks size match, preserves `.part` data. |
| CORE-13 | Files > 4 GB (64-bit) + FAT32 4 GB warning | P0 | PARTIAL | DONE | `StorageManager.kt:mayExceedFat32Limit`, `AddDownloadViewModel.kt:fat32Warning`, `AddDownloadScreen.kt` | 64-bit offsets + FAT32 warning banner on >=4 GiB SAF targets. |
| CORE-14 | Free-space check before start & during download | P0 | PARTIAL | DONE | `DownloadEngine.kt:gateConditions`, `runChunks` (5s periodic check), `runTorrentDownload` | Pauses cleanly with `WAITING_FOR_STORAGE`. |
| CORE-15 | File pre-allocation; `.part` temp + atomic rename | P1 | PARTIAL | DONE | `ChunkDownloadTask.kt` (bounded pre-alloc), `FileAssembler.kt` (`.assembling` → atomic rename), `MediaManifestDownloader.kt` (`.tmp` → `.part`) | Atomic rename across direct & segmented pipelines. |
| CORE-16 | Redirect handling with depth cap + HTTPS→HTTP downgrade guard | P0 | PARTIAL | DONE | `RedirectSecurityInterceptor.kt`, `NetworkModule.kt`, `LinkProber.kt:downgradedToHttp` | Cap 10, cross-origin `Cookie`/`Authorization` strip, HTTPS→HTTP downgrade guard. |
| CORE-17 | Filename from `Content-Disposition`, URL, MIME; sanitized | P0 | DONE | DONE | `LinkProber.kt:parseFileName`, `FileNameParser.kt:sanitize` | Preserves `+`, Persian/Unicode, bidi-safe. |
| CORE-18 | Custom `User-Agent`, `Referer`, `Cookie`, arbitrary headers | P1 | DONE | DONE | `AddDownloadScreen.kt`, `DownloadDetailsScreen.kt`, `ChunkDownloadTask.kt`, `CookieStore.kt` | Displayed in Details & editable in Add Download. |
| CORE-19 | Basic/Digest auth with secure credential storage | P1 | MISSING | MISSING | `AddDownloadScreen.kt` (custom `Authorization` header supported) | Dedicated per-host Basic/Digest authenticator dialog deferred; manual `Authorization` header works. |
| CORE-20 | Checksum verification (MD5/SHA-1/SHA-256/SHA-512) + `Digest` header | P1 | PARTIAL | DONE | `FileIntegrityVerifier.kt`, `LinkProber.kt:parseDigestHeader`, `ChecksumSection.kt` | `SHA-512` added; RFC 3230 `Digest` & `Content-MD5` parsed on probe. |
| CORE-21 | Duplicate detection with replace/rename/skip | P1 | PARTIAL | DONE | `AddDownloadUseCase.kt`, `AddDownloadScreen.kt:ConflictDialog` | Added Skip alongside Overwrite & Keep Both. |
| CORE-22 | Re-download and refresh for completed items | P1 | PARTIAL | DONE | `HomeScreen.kt`, `DownloadCard.kt:onRestart`, `DownloadDetailsScreen.kt` | Wired on both Home cards and Details. |
| CORE-23 | Metalink / multiple mirrors with balancing | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| CORE-24 | HTTP/2 and HTTP/3 aware connection tuning | P2 | PARTIAL | PARTIAL | `NetworkModule.kt` (OkHttp HTTP/2 automatic) | HTTP/2 enabled by default; HTTP/3 deferred (avoids native Cronet dep). |
| CORE-25 | "Fetch file info" (HEAD/Range probe) working & shown | P1 | PARTIAL | DONE | `LinkProber.kt:probe` (`HEAD` fallback on 405/501), `AddDownloadViewModel.kt:probeLink` (forwards `CookieStore`) | Full probe with cookie forwarding & preview card. |

---

## 4.2 PROTOCOLS (`PROTO-01` – `PROTO-06`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| PROTO-01 | HTTP / HTTPS | P0 | DONE | DONE | `ChunkDownloadTask.kt`, `LinkProber.kt` | Complete. |
| PROTO-02 | FTP / FTPS with resume | P1 | MISSING | DONE | `UrlValidator.kt`, `FtpDownloadTask.kt:execute`, `DownloadEngine.kt` | Zero-dep RFC 959 FTP + explicit FTPS (`AUTH TLS`, `PASV`, `SIZE`, `REST`). |
| PROTO-03 | SFTP, WebDAV | P2 | MISSING | MISSING | *(none)* | SFTP deferred (heavy SSH dep); WebDAV works over HTTP(S). |
| PROTO-04 | `data:` and `blob:` handling via in-app browser | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| PROTO-05 | HLS (`.m3u8`) and MPEG-DASH (`.mpd`) | P1 | PARTIAL | DONE | `MediaManifestDownloader.kt`, `DownloadEngine.kt:runMediaDownload`, `BrowserScreen.kt` | Variant picker, live progress/rate-limit, AES-128, subtitles, DASH A+V MP4 mux. |
| PROTO-06 | Magnet / `.torrent` / remote `.torrent` URL | P0 | PARTIAL | DONE | `TorrentEngine.kt`, `AddDownloadUseCase.kt` (remote `.torrent` auto-import), `AddTorrentFoundationUseCase.kt`, `MainActivity.kt` | All 3 torrent entry paths end-to-end. |

---

## 4.3 QUEUE, SCHEDULING, RESOURCES (`QUEUE-01` – `QUEUE-15`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| QUEUE-01 | Max simultaneous downloads; overflow stays `Queued` | P0 | PARTIAL | DONE | `DownloadDao.kt:getQueue` (SQL `CASE` priority), `AddDownloadScreen.kt` (Start Now / Add to Queue) | Fixed `DEF-004` & explicit queue/start control. |
| QUEUE-02 | Multiple named queues with independent settings | P1 | MISSING | DONE | `DownloadQueueEntity.kt`, `DownloadQueueDao.kt`, `VertexDatabase.kt` (`MIGRATION_5_6`), `AddDownloadScreen.kt` | Schema, DAO, backup/restore, and Add Download queue selector wired. |
| QUEUE-03 | Priority (high/normal/low) + drag-and-drop reordering | P1 | PARTIAL | DONE | `DownloadDao.kt:getQueue`, `QueueSection.kt`, `DownloadDetailsScreen.kt` | Fixed SQL sort, compacted queue row, added Details priority chips. |
| QUEUE-04 | Start all / pause all / resume all / stop running | P1 | PARTIAL | DONE | `HomeScreen.kt:SpeedHeader`, `HomeViewModel.kt:pauseSelected/resumeSelected` | Global + multi-select batch pause/resume wired. |
| QUEUE-05 | Robust bulk add (100+ links): single DB transaction | P1 | PARTIAL | DONE | `DownloadDao.kt:insertAll`, `DownloadRepositoryImpl.kt:addBulk`, `AddDownloadUseCase.kt:invokeBulk`, `AddDownloadViewModel.kt:submitBulk` | Single transaction, no per-item blocking probes (`DEF-009`). |
| QUEUE-06 | Scheduler: start/stop time, daily/weekly repeat, survives reboot | P1 | PARTIAL | DONE | `DownloadScheduleWorker.kt`, `BootReceiver.kt`, `SettingsScreen.kt:SchedulerSection` | Fixed Android 12+ BG launch (`DEF-010`), rescheduled on boot, localized weekdays. |
| QUEUE-07 | Post-completion actions | P1 | MISSING | DONE | `UserPreferences.kt:PostCompletionAction`, `SettingsScreen.kt` | Configurable `NONE` / `OPEN_FILE` / `NOTIFY_ONLY`. |
| QUEUE-08 | Exact-alarm handling with honest UX | P1 | PARTIAL | PARTIAL | `DownloadScheduleWorker.kt`, `SettingsScreen.kt` | Uses battery-friendly WorkManager scheduling cleanly without requesting `SCHEDULE_EXACT_ALARM`. |
| QUEUE-09 | Global & per-download speed limiter; separate Wi-Fi / mobile limits | P1 | PARTIAL | DONE | `UserPreferences.kt:mobileSpeedLimitBps`, `DownloadEngine.kt`, `SettingsScreen.kt`, `DownloadDetailsScreen.kt` | Mobile speed limit + empty-field reset to 0 + Details speed editor. |
| QUEUE-10 | Time-of-day speed profiles; bandwidth prioritization | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| QUEUE-11 | Wi-Fi only option | P0 | DONE | DONE | `NetworkPolicy.UNMETERED_ONLY`, `DownloadEngine.kt:runChunks`, `SettingsScreen.kt:NetworkSection` | Mid-transfer gating & RadioButton UI fixed. |
| QUEUE-12 | No roaming; honor Data Saver; detect metered networks | P1 | PARTIAL | DONE | `ConnectivityNetworkMonitor.kt` (`ACTION_RESTRICT_BACKGROUND_CHANGED`), `NetworkPolicyEvaluator.kt`, `SettingsScreen.kt` | Data Saver monitored & configurable. |
| QUEUE-13 | Charging-only / minimum battery level | P1 | PARTIAL | DONE | `DownloadEngine.kt:runChunks` (5s `gateRuntimeConditions`), `SettingsScreen.kt` | Enforced mid-transfer for both HTTP & torrents (`DEF-007`). |
| QUEUE-14 | Auto-resume when network returns | P1 | DONE | DONE | `ConnectivityNetworkMonitor.kt`, `DownloadEngine.kt:init` | Retained & tested. |
| QUEUE-15 | Thermal throttling pause; smart download on clipboard copy | P2 | MISSING | MISSING | *(none)* | Deferred P2. |

---

## 4.4 SYSTEM / BROWSER INTEGRATION (`INTEG-01` – `INTEG-09`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| INTEG-01 | Share-intent receiver (`SEND` / `SEND_MULTIPLE`) | P0 | PARTIAL | DONE | `MainActivity.kt:handleIntent`, `Routes.kt:add`, `AddDownloadScreen.kt:initialBulkText` | Multi-URL shares open in Bulk mode with all links preserved. |
| INTEG-02 | `VIEW` intent filters for links, `magnet:`, `.torrent` | P0 | PARTIAL | DONE | `AndroidManifest.xml`, `MainActivity.kt:handleIntent`, `AddDownloadScreen.kt:initialTorrentUri` | Added `.torrent` `ACTION_VIEW` & `EXTRA_STREAM` handling. |
| INTEG-03 | Clipboard monitoring (foreground-only) with suggestion | P1 | DONE | DONE | `AddDownloadScreen.kt` | Foreground-only & opt-in. |
| INTEG-04 | Fast "Add download" sheet with folder picker + Start / Queue | P1 | PARTIAL | DONE | `AddDownloadScreen.kt` (`DestinationSummary`, Start Now + Add to Queue) | Removed oversized hero; wired per-download SAF picker (`DEF-017`). |
| INTEG-05 | Batch add: multi-line, `.txt`/`.ef2`, numeric patterns `[001-100]` | P1 | PARTIAL | DONE | `ImportLinksUseCase.kt:expandLine`, `ImportLinksUseCaseTest.kt` | Bounded pattern expansion + IDM `.ef2` parser. |
| INTEG-06 | Link grabber: extract downloadable links from page | P1 | MISSING | DONE | `BrowserScreen.kt:LINK_GRABBER_JS`, `BrowserViewModel.kt:setGrabbedLinks` | Selectable dialog feeding Bulk Download. |
| INTEG-07 | Import / export link lists | P1 | PARTIAL | DONE | `HomeScreen.kt:exportLauncher`, `HomeViewModel.kt:exportLinksText`, `AddDownloadViewModel.kt:onTxtImported` | Export `.txt` + import `.txt`/`.ef2`. |
| INTEG-08 | Quick Settings tile, home-screen widget, App Shortcuts | P2 | DONE | DONE | `VertexTileService.kt`, `VertexDownloadWidget.kt` (uses `TimeUtils.formatSpeed`), `shortcuts.xml` | Standardized speed formatting. |
| INTEG-09 | Firefox-for-Android add-on / Custom-Tab handoff | P2 | N/A | N/A | `AndroidManifest.xml` | Separate browser extension outside APK; Share/VIEW intents accept Firefox links. |

---

## 4.5 IN-APP BROWSER & MEDIA SNIFFER (`BROWSER-01` – `BROWSER-07`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| BROWSER-01 | Multi-tab, history, bookmarks, search engine, incognito | P1 | PARTIAL | DONE | `BrowserViewModel.kt`, `BrowserScreen.kt`, `SettingsDataStore.kt` | Multi-tab strip, persisted bookmarks/history, search fallback, incognito, `BackHandler`. |
| BROWSER-02 | Media sniffer via `shouldInterceptRequest` + badge | P1 | MISSING | DONE | `BrowserScreen.kt:shouldInterceptRequest`, `isDirectDownloadUrl`, `BrowserViewModel.kt:onMediaSniffed` | Fixed `.html` hijack (`DEF-008`); sniffs HLS/DASH/MP4/MP3/WebM + badge. |
| BROWSER-03 | Quality/size picker dialog for detected media | P1 | MISSING | DONE | `BrowserScreen.kt`, `BrowserViewModel.kt:openVariantPicker`, `MediaManifestDownloader.kt:listVariants` | Live HLS/DASH variant picker dialog. |
| BROWSER-04 | Forward browser cookies / UA to download | P1 | MISSING | DONE | `BrowserScreen.kt:handoffDownload`, `BrowserViewModel.kt:persistWebViewCookies`, `AddDownloadViewModel.kt:probeLink` | Syncs WebView `CookieManager` cookies into encrypted `CookieStore`. |
| BROWSER-05 | Ad/popup blocking with filter list and per-site toggle | P1 | MISSING | DONE | `AdBlockEngine.kt`, `BrowserScreen.kt`, `SettingsScreen.kt`, `AdBlockAndCatcherTest.kt` | Host blocklist + popup guard + global & per-site toggle. |
| BROWSER-06 | Desktop-site mode, zoom, file-upload chooser | P1 | PARTIAL | DONE | `BrowserScreen.kt` (`desktopMode`, `setSupportZoom(true)`, `onShowFileChooser`) | All 3 wired cleanly. |
| BROWSER-07 | Safe-Browsing warnings, reader/night mode, encrypted bookmark sync | P2 | PARTIAL | PARTIAL | `BrowserScreen.kt` (`safeBrowsingEnabled = true`, dark/OLED background sync) | Safe Browsing active; bookmark sync via encrypted BackupManager export/import. |

---

## 4.6 STREAMING DOWNLOADS (`STREAM-01` – `STREAM-08`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| STREAM-01 | HLS/DASH manifest parsing, variant selection | P1 | PARTIAL | DONE | `MediaManifestDownloader.kt:listVariants`, `BrowserScreen.kt` | Master playlist + MPD variant selection. |
| STREAM-02 | Parallel segment download with crash-safe resume | P1 | PARTIAL | DONE | `MediaManifestDownloader.kt` (`.tmp` → `.part` atomic segment resume) | Resumes cleanly without re-fetching completed segments. |
| STREAM-03 | Muxing separate audio+video streams into MP4 | P1 | MISSING | DONE | `MediaManifestDownloader.kt:muxMp4` (`MediaExtractor` + `MediaMuxer`) | Zero-re-encode Android `MediaMuxer` MP4 remux with fallback. |
| STREAM-04 | Live progress, speed, and rate limiting for streams | P1 | MISSING | DONE | `MediaManifestDownloader.kt` (`RateLimiter`, `onProgress`), `DownloadEngine.kt:runMediaDownload` | Reports real byte progress & honors global/per-download limits. |
| STREAM-05 | Cleartext `AES-128` HLS decryption; strict DRM refusal | P1 | PARTIAL | DONE | `MediaManifestDownloader.kt` (AES-128 CBC decrypt; rejects `SAMPLE-AES`/Widevine/FairPlay/`ContentProtection`) | Compliant & tested. |
| STREAM-06 | Live stream recording with duration cap | P1 | MISSING | MISSING | `MediaManifestDownloader.kt` | Live/EVENT manifests remain explicitly rejected by VOD-only policy. |
| STREAM-07 | Subtitle capture (`.vtt`/`.srt`) | P1 | MISSING | DONE | `MediaManifestDownloader.kt` (`#EXT-X-MEDIA:TYPE=SUBTITLES`, `subtitleFiles`) | Companion subtitle download alongside stream. |
| STREAM-08 | Audio-only extraction / container conversion | P2 | MISSING | MISSING | *(none)* | Deferred P2 (avoids heavy FFmpeg native binary). |

---

## 4.7 BITTORRENT (`TOR-01` – `TOR-24`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| TOR-01 | Swappable `TorrentEngine` interface + libtorrent implementation | P0 | PARTIAL | DONE | `TorrentEngine.kt` (`interface TorrentEngine` + `class LibTorrentEngine`), `DataModule.kt` | Clean DI boundary; zero jlibtorrent types leaked. |
| TOR-02 | Import `.torrent` file, `magnet:` URI, and remote `.torrent` URL | P0 | PARTIAL | DONE | `AddTorrentFoundationUseCase.kt`, `AddDownloadUseCase.kt`, `MainActivity.kt` | All 3 sources supported. |
| TOR-03 | Pre-start & live selective file download (file tree checkboxes) | P0 | MISSING | DONE | `TorrentFileEntity.kt`, `TorrentFileDao.kt`, `AddDownloadScreen.kt:TorrentFileSelectionDialog`, `DownloadDetailsScreen.kt:TorrentFilesTab` | Pre-start & live file selection persisted in Room v6. |
| TOR-04 | Per-file priority (skip/normal/high/max) | P1 | MISSING | DONE | `LibTorrentEngine.kt:setFilePriorities`, `DownloadDetailsScreen.kt:TorrentFilesTab` | Live priority cycling synced to Room & jlibtorrent. |
| TOR-05 | Multi-file torrent directory structure & scoped storage export | P0 | DONE | DONE | `TorrentValidation.kt`, `DownloadEngine.kt:exportTorrentOutputs` | Preserves safe relative paths with traversal guards. |
| TOR-06 | Sequential download & first/last piece priority | P1 | MISSING | DONE | `LibTorrentEngine.kt:setSequentialDownload`, `TorrentMetadataEntity.kt`, `DownloadDetailsScreen.kt:TorrentOverviewTab` | Toggleable live & persisted in DB. |
| TOR-07 | Pause, resume, cancel (with/without deleting data), fast-resume data | P0 | PARTIAL | DONE | `LibTorrentEngine.kt:saveResumeData`, `TorrentMetadataEntity.kt:resumeDataBase64` | Fast-resume saved on pause/shutdown. |
| TOR-08 | DHT, PeX, LSD, UPnP/NAT-PMP, µTP configurable | P1 | PARTIAL | DONE | `TorrentSessionManager.kt:applySettings`, `TorrentConfig.kt`, `SettingsScreen.kt:BitTorrentSection` | Applied live via jlibtorrent `SettingsPack`. |
| TOR-09 | Protocol encryption (MSE/PE) with honest obfuscation copy | P1 | MISSING | DONE | `TorrentConfig.kt:TorrentEncryptionMode`, `TorrentSessionManager.kt`, `SettingsScreen.kt` | `PREFERRED`/`FORCED`/`DISABLED` + honest non-anonymity disclaimer. |
| TOR-10 | Seeding policy (enable/disable, max ratio, max time) | P1 | MISSING | DONE | `LibTorrentEngine.kt` (seed ratio & duration stop policy), `SettingsScreen.kt:BitTorrentSection` | Auto-stops seeding when limit reached. |
| TOR-11 | Force recheck & force start | P1 | MISSING | DONE | `LibTorrentEngine.kt:forceRecheck`, `DownloadEngine.kt:forceStart`, `DownloadDetailsScreen.kt` | Wired in Torrent Overview tab. |
| TOR-12 | Upload speed limit & connection count limit | P1 | PARTIAL | DONE | `LibTorrentEngine.kt:setUploadLimit`, `TorrentSessionManager.kt:applySettings`, `SettingsScreen.kt` | Configurable in Settings & applied to session/handle. |
| TOR-13 | Private torrent flag respected (disable DHT/PeX/LSD) | P1 | PARTIAL | DONE | `TorrentMetadataParser.kt`, `LibTorrentEngine.kt`, `AddDownloadScreen.kt`, `DownloadDetailsScreen.kt` | Private badge shown; libtorrent enforces private flag. |
| TOR-14 | Add/view trackers & force re-announce | P1 | MISSING | DONE | `LibTorrentEngine.kt:addTracker/forceReannounce`, `DownloadDetailsScreen.kt:TorrentTrackersTab` | Full tracker inspection & management tab. |
| TOR-15 | Torrent details UI (Overview / Files / Peers / Trackers / Pieces) | P1 | MISSING | DONE | `DownloadDetailsScreen.kt:TorrentDetailsShell` | 5 dedicated tabs including live `Canvas` piece map. |
| TOR-16 | Proxy & network-interface binding for torrent traffic | P1 | MISSING | DONE | `TorrentConfig.kt`, `TorrentSessionManager.kt:applySettings`, `SettingsScreen.kt` | SOCKS5/HTTP proxy + bind interface (`tun0`/`wg0`) wired. |
| TOR-17 | VPN kill-switch for torrents | P0 | MISSING | DONE | `DownloadEngine.kt` (VPN check in torrent loop), `ConnectivityNetworkMonitor.kt`, `SettingsScreen.kt:BitTorrentSection` | Pauses torrents immediately if VPN disconnects. |
| TOR-18 | Share/copy magnet URI from torrent details | P1 | MISSING | DONE | `LibTorrentEngine.kt:DetailsSnapshot.magnetUri`, `DownloadDetailsScreen.kt:TorrentOverviewTab` | One-tap magnet copy. |
| TOR-19 | Torrent notification channel & progress | P0 | PARTIAL | DONE | `DownloadNotifications.kt:Channels.TORRENT`, `DownloadService.kt` | Dedicated Torrent notification channel. |
| TOR-20 | Display seeds, peers, upload speed, share ratio | P1 | PARTIAL | DONE | `DownloadProgress.kt`, `Models.kt`, `DownloadDetailsScreen.kt:TorrentOverviewTab` | Surfaced live from `TorrentEngine.Snapshot`. |
| TOR-21 | RSS feed auto-downloader with regex filter | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| TOR-22 | Create `.torrent` file from local files | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| TOR-23 | Low-battery torrent throttling / pause | P1 | PARTIAL | DONE | `DownloadEngine.kt` (low-battery check & 50% throttle in torrent loop) | Enforced mid-transfer. |
| TOR-24 | One-time BitTorrent legal & IP-exposure notice | P0 | MISSING | DONE | `UserPreferences.kt:torrentLegalAccepted`, `AddDownloadScreen.kt` | Shown once before first magnet/`.torrent` import. |

---

## 4.8 FILE MANAGEMENT (`FILE-01` – `FILE-14`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| FILE-01 | Per-download and default save folder via SAF | P0 | PARTIAL | DONE | `AddDownloadScreen.kt:DestinationSummary`, `SettingsScreen.kt`, `SafHelper.kt` | Per-download SAF picker + reset wired (`DEF-017`). |
| FILE-02 | Scoped storage only (no `MANAGE_EXTERNAL_STORAGE`) | P0 | DONE | DONE | `AndroidManifest.xml`, `StorageManager.kt`, `phase_e_static_audit.py` | Verified clean. |
| FILE-03 | FileProvider sharing & open with MIME type | P0 | DONE | DONE | `FilesScreen.kt`, `DownloadDetailsScreen.kt`, `file_paths.xml` | Works in both List, Grid, and Details. |
| FILE-04 | Folder organization templates (category / host / date / flat) | P1 | MISSING | DONE | `StorageManager.kt:resolveSubfolderPath`, `UserPreferences.kt:folderTemplate`, `SettingsScreen.kt` | Configurable in Settings → Downloads. |
| FILE-05 | Category filters, favorites, search, 4-way sort, list/grid | P1 | PARTIAL | DONE | `FilesViewModel.kt`, `FilesScreen.kt` | Added Favorites filter, fixed Incomplete tab & Sort.TYPE toggle (`DEF-015`). |
| FILE-06 | Recycle Bin (soft delete, restore, empty trash, 30-day purge) | P1 | MISSING | DONE | `StorageManager.kt:moveToTrash/restoreFromTrash`, `FileRepository.kt`, `CleanupWorker.kt`, `FilesScreen.kt` | Full Recycle Bin tab + 30-day auto-purge. |
| FILE-07 | Rename, move, copy source link, remove entry only | P1 | PARTIAL | DONE | `FileRepository.kt:renameFile/removeEntryOnly`, `FilesScreen.kt` | Full overflow menu on files. |
| FILE-08 | Auto & manual ZIP extraction with Zip-Slip & zip-bomb guards | P1 | PARTIAL | DONE | `ArchiveExtractor.kt`, `DownloadEngine.kt:finishDownload` (`DEF-005`), `FilesScreen.kt`, `DownloadDetailsScreen.kt` | Fixed direct-download auto-extract + added manual Extract ZIP action. |
| FILE-09 | APK / executable launch security warning | P1 | MISSING | DONE | `FileNameParser.kt:isExecutableOrScript`, `FilesScreen.kt`, `DownloadDetailsScreen.kt` | Confirmation warning before opening `.apk`/`.sh`/executables. |
| FILE-10 | Built-in media/document viewer | P2 | MISSING | MISSING | *(none)* | Deferred P2 (hands off cleanly to system apps via `FileProvider`). |
| FILE-11 | RAR / 7z archive extraction | P2 | MISSING | MISSING | *(none)* | Deferred P2 (avoids GPL/native p7zip dependency). |
| FILE-12 | Duplicate file finder across storage | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| FILE-13 | VirusTotal SHA-256 hash-only lookup | P1 | MISSING | DONE | `ChecksumSection.kt` (`virustotal.com/gui/file/<sha256>`) | Never uploads file; opens hash report only. |
| FILE-14 | Storage usage breakdown & free-space indicator | P2 | DONE | DONE | `StorageSummaryBar.kt`, `HomeScreen.kt:SpeedHeader`, `FilesScreen.kt` | Retained. |

---

## 4.9 UI / UX & ACCESSIBILITY (`UI-01` – `UI-12`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| UI-01 | Clear list with status & Torrents filters, search, sort | P0 | PARTIAL | DONE | `HomeViewModel.kt` (`HomeFilter.TORRENTS`, `HomeSort`), `HomeScreen.kt` | Fixed `DEF-002`, `DEF-003`, `DEF-012`. |
| UI-02 | Progress, bytes, speed, ETA, and aggregate speed graph | P0 | PARTIAL | DONE | `HomeScreen.kt:SpeedHeader`, `HomeViewModel.kt:aggregateSparkline` (`DEF-014`), `DownloadCard.kt` | Fixed sparkline tick summation & single FAB (`DEF-011`). |
| UI-03 | Quick card actions (pause/resume/retry/cancel/restart/copy) | P0 | PARTIAL | DONE | `DownloadCard.kt`, `HomeScreen.kt` | Wired `onRestart`, `onCopyLink`, `onForceStart`, protocol badge. |
| UI-04 | Swipe-to-pause/resume & multi-select batch actions | P0 | MISSING | DONE | `DownloadCard.kt` (`SwipeToDismissBox`), `HomeScreen.kt` (contextual multi-select bar) | Quick swipe + long-press multi-select. |
| UI-05 | Download statistics summary | P1 | MISSING | DONE | `HomeViewModel.kt:HomeStats`, `HomeScreen.kt:HomeStatsDialog` | Total bytes, completed, failed, torrents, live speed. |
| UI-06 | Light, Dark, OLED Black, Dynamic Color & Reduce Motion | P1 | DONE | DONE | `VertexTheme.kt`, `SettingsScreen.kt` | Retained. |
| UI-07 | Full RTL / LTR bidirectional support (EN + FA) | P1 | PARTIAL | DONE | `DownloadDetailsScreen.kt` (LTR URL/path isolation), `values-fa/strings.xml` across all modules | Fixed `DEF-018` (`آورورا`/`کارابماند`), `DEF-020`, 100% EN↔FA parity. |
| UI-08 | Adaptive layout for tablets & landscape (`NavigationRail`) | P1 | MISSING | DONE | `VertexApp.kt` (`BoxWithConstraints` `>= 600.dp` → `NavigationRail`) | Responsive rail on wide screens. |
| UI-09 | Accessible content descriptions & 48dp touch targets | P1 | PARTIAL | DONE | `Sparkline.kt` (localized descriptions), `SettingsScreen.kt`, `DownloadCard.kt` | Localized a11y strings across screens. |
| UI-10 | Predictive back & edge-to-edge / IME insets | P1 | PARTIAL | DONE | `AndroidManifest.xml` (`enableOnBackInvokedCallback="true"`), `AppLockScreen.kt`, `OnboardingScreen.kt`, `FilesScreen.kt`, `HomeScreen.kt`, `BrowserScreen.kt` | Fixed `DEF-016` insets + `BackHandler`s. |
| UI-11 | Custom accent color picker | P2 | MISSING | MISSING | *(none)* | Deferred P2 (Material You Dynamic Color already supported). |
| UI-12 | Drag-and-drop split-screen URL drop target | P2 | MISSING | MISSING | *(none)* | Deferred P2. |

---

## 4.10 NOTIFICATIONS (`NOTIF-01` – `NOTIF-06`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| NOTIF-01 | Live progress notification with speed, bytes, and ETA | P0 | PARTIAL | DONE | `DownloadNotifications.kt:activeNotification` | Added ETA formatting in active notification. |
| NOTIF-02 | Inline Pause / Resume / Cancel notification actions | P0 | DONE | DONE | `DownloadNotifications.kt`, `DownloadService.kt` | Retained. |
| NOTIF-03 | Completion & failure notifications with Open / Retry actions | P0 | DONE | DONE | `DownloadNotifications.kt`, `DownloadService.kt` | Retained. |
| NOTIF-04 | Separate notification channels (Active, Completed, Errors, Torrent) | P1 | PARTIAL | DONE | `DownloadNotifications.kt:Channels.TORRENT` | Added Torrent channel + EN/FA names. |
| NOTIF-05 | Grouped summary notification for multiple active transfers | P1 | PARTIAL | DONE | `DownloadNotifications.kt:activeSummaryNotification`, `DownloadService.kt` | Summary notification emitted when >=2 active. |
| NOTIF-06 | Completion sound, vibration, and auto-dismiss settings | P1 | PARTIAL | DONE | `UserPreferences.kt`, `DownloadNotifications.kt`, `SettingsScreen.kt` | Sound, vibration, and auto-dismiss configurable. |

---

## 4.11 BACKGROUND EXECUTION (`BG-01` – `BG-09`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| BG-01 | Android 14+ User-Initiated Data Transfer (UIDT) `JobService` | P0 | MISSING | DONE | `UserInitiatedDownloadJobService.kt`, `DownloadServiceModule.kt`, `AndroidManifest.xml` (`RUN_USER_INITIATED_JOBS`) | API 34+ UIDT path wired alongside FGS fallback. |
| BG-02 | Foreground Service (`dataSync`) with Android 12–15 compliance | P0 | DONE | DONE | `DownloadService.kt`, `AndroidManifest.xml` | Retained & hardened. |
| BG-03 | Android 15 `dataSync` 6-hour `onTimeout` graceful handoff | P0 | PARTIAL | DONE | `DownloadService.kt:onTimeout`, `DownloadNotifications.kt:timeoutNotification` | Saves state cleanly & notifies user with one-tap Resume. |
| BG-04 | Process-death & crash recovery from Room truth | P0 | DONE | DONE | `VertexApplication.kt`, `DownloadRepositoryImpl.kt:restoreInterrupted` | Retained. |
| BG-05 | Reboot recovery (`BOOT_COMPLETED` reschedules workers) | P1 | PARTIAL | DONE | `BootReceiver.kt` | Reschedules `CleanupWorker` & `DownloadScheduleWorker`. |
| BG-06 | Periodic orphan `.part` & trash cleanup worker | P1 | DONE | DONE | `CleanupWorker.kt` | Also purges Recycle Bin entries older than 30 days. |
| BG-07 | Battery optimization detection + OEM reliability guide | P1 | MISSING | DONE | `SettingsViewModel.kt:isIgnoringBatteryOptimizations`, `SettingsScreen.kt:DiagnosticsSection` | Live status + system unrestricted intent + OEM tips. |
| BG-08 | Scoped `WakeLock` + `WifiLock` while actively transferring | P1 | MISSING | DONE | `DownloadService.kt:acquireLocks/releaseLocks`, `AndroidManifest.xml` (`WAKE_LOCK`) | Held strictly during active transfers; always released on idle/destroy. |
| BG-09 | WorkManager expedited fallback for small downloads | P2 | MISSING | MISSING | *(none)* | Deferred P2 (UIDT + FGS cover all transfers). |

---

## 4.12 NETWORKING (`NET-01` – `NET-06`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| NET-01 | HTTP, HTTPS (CONNECT), and SOCKS5 proxy with auth | P1 | PARTIAL | DONE | `NetworkModule.kt:SocksProxyAuthenticator`, `DynamicProxySelector.kt`, `SettingsScreen.kt` | Scoped SOCKS5 `Authenticator` wired alongside HTTP `proxyAuthenticator`. |
| NET-02 | DNS over HTTPS (DoH: Cloudflare, Quad9, AdGuard, Custom) | P1 | MISSING | DONE | `DohDns.kt`, `NetworkModule.kt`, `SettingsScreen.kt`, `DohDnsTest.kt` | Zero-dep JSON DoH with `Dns.SYSTEM` fallback. |
| NET-03 | Network policies (Any, Wi-Fi Only, No Roaming, Cellular Only) | P1 | PARTIAL | DONE | `NetworkPolicy.CELLULAR_ONLY`, `NetworkPolicyEvaluator.kt`, `SettingsScreen.kt` | All 4 policies wired with RadioButtons. |
| NET-04 | Configurable timeouts, buffer size, and per-host concurrency | P1 | DONE | DONE | `EngineConfig.kt`, `SettingsScreen.kt` | Retained. |
| NET-05 | TLS error classification & modern TLS defaults | P1 | PARTIAL | DONE | `VertexError.kt:TlsError`, `ErrorMapper.kt` | Distinguishes SSL/certificate errors from transient timeouts. |
| NET-06 | Custom client certificate / mTLS / custom CA trust | P2 | MISSING | MISSING | *(none)* | Deferred P2. |

---

## 4.13 SECURITY & PRIVACY (`SEC-01` – `SEC-12`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| SEC-01 | Filename sanitization (traversal, Windows names, Unicode bidi RLO) | P0 | PARTIAL | DONE | `FileNameParser.kt:sanitize`, `FileNameParserTest.kt` | Strips bidi overrides & neutralizes double executable extensions. |
| SEC-02 | Canonical path containment for app-private & archive targets | P0 | PARTIAL | DONE | `StorageManager.kt:prepareTarget`, `ArchiveExtractor.kt:safePath` | Canonical containment enforced in both. |
| SEC-03 | Encrypted at-rest secrets (proxy password, cookies, PIN, API token) | P1 | DONE | DONE | `EncryptedSecretStore.kt`, `SettingsDataStore.kt`, `CookieStore.kt` | Android Keystore AES-GCM across all secrets. |
| SEC-04 | Cleartext HTTP blocking & HTTPS→HTTP redirect downgrade protection | P1 | PARTIAL | DONE | `RedirectSecurityInterceptor.kt`, `AddDownloadUseCase.kt`, `SettingsScreen.kt` | Configurable `blockCleartextHttp` enforced end-to-end. |
| SEC-05 | App Lock (PIN with PBKDF2 + exponential lockout + Biometrics) | P1 | DONE | DONE | `AppLockScreen.kt`, `PinCredentialStore.kt`, `MainActivity.kt` | Fixed insets/scroll (`DEF-016`). |
| SEC-06 | Secret redaction in logs, error messages, and exports | P1 | MISSING | DONE | `SecretRedactor.kt`, `VertexError.kt`, `DownloadEngine.kt:failDownload`, `BackupManager.kt`, `SecretRedactorTest.kt` | Redacts userinfo, tokens, `Authorization`, `Cookie`. |
| SEC-07 | Deceptive double-extension & executable launch warning | P1 | MISSING | DONE | `FileNameParser.kt`, `FilesScreen.kt`, `DownloadDetailsScreen.kt` | Neutralizes `foo.pdf.apk` + warns before launch. |
| SEC-08 | WebView hardening (no file/content access, no mixed content, Safe Browsing) | P1 | DONE | DONE | `BrowserScreen.kt` | Retained & paired with AdBlock. |
| SEC-09 | Standalone `FLAG_SECURE` + one-tap private browsing/cookie wipe | P1 | PARTIAL | DONE | `MainActivity.kt`, `SettingsScreen.kt:PrivacySection`, `SettingsViewModel.kt:wipePrivateBrowsingData` | Both wired independently of App Lock. |
| SEC-10 | Tor / Orbot automatic routing preset | P2 | MISSING | MISSING | *(none)* | Deferred P2 (manual SOCKS5 `127.0.0.1:9050` already works). |
| SEC-11 | Honest zero-telemetry privacy posture | P1 | PARTIAL | DONE | `SettingsScreen.kt:PrivacySection` | Removed misleading dead analytics/crash switches; honest zero-SDK copy. |
| SEC-12 | Release build hardening (ABI splits, env-based signing, R8) | P1 | PARTIAL | PARTIAL | `app/build.gradle.kts` (`enableAbiSplits`, env signing, `isMinifyEnabled`) | Configured cleanly; runtime Play Integrity attestation is release-pipeline scope. |

---

## 4.14 AUTOMATION, BACKUP & DIAGNOSTICS (`AUTO-01` – `AUTO-05`, `SET-01` – `SET-02`)

| ID | Feature | Priority | Baseline | Post | Evidence (`file:symbol`) | Notes |
|---|---|---|---|---|---|---|
| AUTO-01 | Encrypted JSON backup & restore (settings, queues, list, bookmarks) | P1 | MISSING | DONE | `BackupManager.kt`, `SettingsScreen.kt`, `BackupManagerCryptoTest.kt` | Optional PBKDF2 + AES-256-GCM encryption; credentials never leaked. |
| AUTO-02 | Token-gated Automation Intent API (Tasker / Automate) | P1 | MISSING | DONE | `AutomationReceiver.kt`, `AndroidManifest.xml`, `SettingsScreen.kt` | Encrypted random token; supports `ENQUEUE`, `PAUSE_ALL`, `RESUME_ALL`. |
| AUTO-03 | Local HTTP/WebSocket remote-control Web UI | P2 | MISSING | MISSING | *(none)* | Deferred P2 (security surface + standalone scope). |
| AUTO-04 | Cloud drive auto-upload after completion | P2 | MISSING | MISSING | *(none)* | Deferred P2 (requires OAuth SDKs). |
| AUTO-05 | Per-domain automation rules engine | P2 | MISSING | MISSING | *(none)* | Deferred P2. |
| SET-01 | Complete Settings coverage with zero dead config flags | P1 | PARTIAL | DONE | `SettingsScreen.kt`, `SettingsViewModel.kt`, `EngineConfigMappingTest.kt` | Every engine, torrent, network, DoH, browser, privacy, backup, and API setting exposed. |
| SET-02 | Diagnostics report (redacted) & Reset All Settings | P1 | MISSING | DONE | `SettingsViewModel.kt:buildDiagnosticsReport/resetAllSettings`, `SettingsScreen.kt:DiagnosticsSection` | Redacted report copy + reset confirmation dialog. |
