# Phase 0 — Project Reconnaissance (`Vertex Download Manager v1.11.6`)

**Repository Root:** `vertex_harden/` (`com.vertex.dm`, `versionCode = 21`, `versionName = "1.11.6"`)
**Governance / Foundation Artifacts Found:**
- `design-system/MASTER.md` + `design-system/pages/*.md` (UI/UX Pro Max baseline: cool teal tokens, 4dp spacing, 48dp touch targets, queue-first Home, RTL/LTR bidirectional, no decorative blobs/gradients).
- `docs/PFP_PRODUCTION_COMPLIANCE.md` (PFP v5.4.0 compliance rules: no PFP JSON artifacts in production tree, no plaintext secrets, honest verification labeling).
- `tools/phase_e_static_audit.py` (static validator checking forbidden JSON artifacts, encrypted proxy password write path, constant-time PIN verifier comparison — currently `PHASE_E_STATIC_AUDIT=PASS`).

---

## 1. Module / Package Map and Dependency Graph (17 Gradle Modules)

```
:app (com.vertex.dm)
 ├── :service:download (com.vertex.dm.service.download)
 │    └── :core:common, :core:database, :core:data, :core:downloader
 ├── :feature:home (com.vertex.dm.feature.home)
 ├── :feature:add-download (com.vertex.dm.feature.adddownload)
 ├── :feature:download-details (com.vertex.dm.feature.details)
 ├── :feature:files (com.vertex.dm.feature.files)
 ├── :feature:settings (com.vertex.dm.feature.settings)
 ├── :feature:browser (com.vertex.dm.feature.browser)
 │    └── all features depend on :core:common, :core:designsystem, :core:data (+ :core:network/:core:storage where needed)
 └── :core:data (com.vertex.dm.core.data)
      ├── api(:core:common)
      ├── api(:core:database)      ──► api(:core:common)
      ├── api(:core:datastore)     ──► impl(:core:common)
      ├── api(:core:network)       ──► api(:core:common)
      ├── api(:core:storage)       ──► api(:core:common)
      ├── api(:core:torrent)       ──► api(:core:common)
      └── api(:core:downloader)    ──► api(:core:common), impl(:core:database, :core:network, :core:storage, :core:datastore, :core:torrent)
```

`:core:designsystem` depends only on `api(:core:common)` and Material 3 / Compose BOM.

---

## 2. Tech Stack (`gradle/libs.versions.toml`, `app/build.gradle.kts`, `settings.gradle.kts`)

| Layer | Technology / Version |
|---|---|
| Build / Language | Gradle wrapper `8.10.2`, AGP `8.6.1`, Kotlin `2.0.20`, KSP `2.0.20-1.0.25`, JVM target `17` |
| SDK Targets | `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35` |
| UI | Jetpack Compose BOM `2024.09.03`, Material 3, Navigation Compose `2.8.2`, SplashScreen `1.0.1` |
| DI | Hilt `2.52`, Hilt Navigation Compose `1.2.0`, Hilt Work `1.2.0` |
| Persistence | Room `2.6.1` (`VertexDatabase` schema `v5`, `exportSchema = true`, KSP `room.schemaLocation`), DataStore Preferences `1.1.1` |
| Networking | OkHttp `4.12.0` (`@ProbeClient` + `@DownloadClient`, `DynamicProxySelector`, `DynamicProxyAuthenticator`) |
| BitTorrent | FrostWire `jlibtorrent:2.0.12.9` + Android native libs (`arm`, `arm64`, `x86`, `x86_64`) via `https://dl.frostwire.com/maven` |
| Media / Muxing | Pure Kotlin `MediaManifestDownloader` (raw byte concatenation — no `MediaMuxer` / FFmpeg / Media3) |
| Image Loader | None (vector icons & Material icons only) |
| Background | Foreground `Service` (`dataSync`), WorkManager `2.9.1`, `ConnectivityManager.NetworkCallback` |
| Security | `androidx.biometric:1.1.0`, Android Keystore AES-256-GCM (`EncryptedSecretStore`), PBKDF2WithHmacSHA256 (`PinCredentialStore`) |
| Testing | JUnit `4.13.2`, Truth `1.4.4`, MockK `1.13.12`, Turbine `1.1.0`, Robolectric `4.13`, OkHttp `MockWebServer`, Room Testing, Espresso `3.6.1` |

---

## 3. Entry Points & Exported Components (`app/src/main/AndroidManifest.xml`)

| Component | Symbol | `exported` | Trigger / Role |
|---|---|---|---|
| Application | `app/.../VertexApplication.kt:VertexApplication` | — | `@HiltAndroidApp`, `Configuration.Provider` (`HiltWorkerFactory`), creates channels, schedules `CleanupWorker` + `DownloadScheduleWorker`, runs `restoreState(false)` |
| Activity | `app/.../MainActivity.kt:MainActivity` | `true` | `singleTask`; `MAIN/LAUNCHER`, `ACTION_VIEW` (`http`, `https`, `magnet`), `ACTION_SEND`/`ACTION_SEND_MULTIPLE` (`text/plain`), notification routes, app shortcuts (`xml/shortcuts.xml`) |
| Service (FGS) | `service/download/.../DownloadService.kt:DownloadService` | `false` | `foregroundServiceType="dataSync"`; mirrors `DownloadEngine.progress` and Room outcomes into notifications, handles `ACTION_*` commands, 15s idle stop, API 34/35 `onTimeout` |
| QS Tile Service | `app/.../tile/VertexTileService.kt:VertexTileService` | `true` | Protected by `BIND_QUICK_SETTINGS_TILE`; toggles `ACTION_PAUSE_ALL` / `ACTION_RESUME_ALL` |
| BroadcastReceiver | `service/download/.../receiver/BootReceiver.kt:BootReceiver` | `false` | `BOOT_COMPLETED` → `DownloadRepository.restoreInterrupted()` (no FGS launch) |
| AppWidgetProvider | `app/.../widget/VertexDownloadWidget.kt:VertexDownloadWidget` | `false` | `APPWIDGET_UPDATE` + `WIDGET_REFRESH`; hides filename when App Lock active |
| Worker (Periodic) | `service/download/.../work/CleanupWorker.kt:CleanupWorker` | — | Daily orphan `cacheDir/parts/<id>` cleanup, history retention pruning, deleted-file sync |
| Worker (OneTime) | `core/data/.../scheduler/DownloadScheduleWorker.kt:DownloadScheduleWorker` | — | Wakes download service at scheduled window start |
| ContentProvider | `androidx.core.content.FileProvider` | `false` | `${applicationId}.fileprovider`, `grantUriPermissions="true"`, paths in `xml/file_paths.xml` (`downloads/` only) |
| ContentProvider | `androidx.startup.InitializationProvider` | `false` | Disables default `WorkManagerInitializer` (`tools:node="remove"`) |

---

## 4. Data Model & Coded Download State Machine

### Room Tables (`VertexDatabase`, v5)
1. `downloads` (`DownloadEntity.kt`): 37 columns including `url`, `download_kind` (`DIRECT|HLS|DASH|TORRENT`), `status`, `priority` (TEXT `LOW|NORMAL|HIGH`), `queue_order`, `save_location_uri`, `final_file_uri`, `total_bytes`, `downloaded_bytes`, `conflict_policy`, `checksum_*`, `e_tag`, `last_modified`, `archive_extracted`, `is_hidden`, `is_deleted`, `error_log`.
2. `download_chunks` (`DownloadChunkEntity.kt`): FK `CASCADE` to `downloads(id)`, byte ranges (`startByte`, `endByte`, `downloadedBytes`), `temp_file_path`, `eTag`.
3. `download_history` (`DownloadHistoryEntity.kt`): Completed library metadata (`filePath`, `fileName`, `fileSize`, `category`, `mimeType`, `completedAt`, `openedAt`, `favorite`, `sourceUrl`).
4. `torrent_metadata` (`TorrentMetadataEntity.kt`): PK/FK `CASCADE` `download_id` → `downloads(id)`, unique indices on `info_hash_v1` & `info_hash_v2`, `metadata_state`, `torrent_name`, `total_size_bytes`, `file_count`, `piece_length_bytes`, `piece_count`, `is_private`, `trackers_json`, `source_uri`.

### Actual Coded State Machine (`DownloadStatus` + `DownloadEngine`)
```
[AddDownloadUseCase / AddTorrentFoundationUseCase]
  ├─ autoStart=false ──► PAUSED
  └─ autoStart=true  ──► QUEUED
                           │
                      pump() slot free
                           ▼
                       PREPARING
             ┌─────────────┼──────────────┐
        gate blocked   probe/runtime   gates pass
             │            error           │
             ▼                            ▼
       WAITING_FOR_*                 DOWNLOADING
   (NETWORK/WIFI/STORAGE/       ┌─────────┼──────────┐
    BATTERY/SCHEDULE)        pause()  error/expire  done
             │                  │         │          │
   conditionsNowAllow()         ▼         ▼          ▼
     & autoResume=true       PAUSED    FAILED /   PREPARING (assemble)
             │                         EXPIRED       │
             └──► QUEUED                             ▼
                                                 COMPLETED
  (cancel() on non-terminal ──► CANCELED; restart() on any ──► QUEUED)
```
*Note: `DownloadStatus.CORRUPTED` is defined in the enum but never assigned anywhere.*

---

## 5. End-to-End Download Flow

1. **UI Action**: `AddDownloadScreen` → `AddDownloadViewModel.submit()` → `AddDownloadUseCase.invoke(request)` (or `onTorrentImported` → `AddTorrentFoundationUseCase.importTorrent`).
2. **Use Case**: Normalizes URL (`UrlValidator`), checks duplicates, routes `magnet:` to `AddTorrentFoundationUseCase`, probes HTTP links via `LinkProber`, checks `doNotDownloadWebPages` and `ConflictPolicy.ASK`, calls `DownloadRepositoryImpl.add()`.
3. **Repository & Service**: Inserts `DownloadEntity` into Room; when started/resumed, calls `DownloadServiceController.ensureServiceRunning()` (`startForegroundService(DownloadService)`) and `DownloadEngine.enqueue/resume(id)`.
4. **Engine**: `DownloadEngine.pump()` checks `maxConcurrentDownloads` and launches `runDownload()` → `gateConditions()` → `runTorrentDownload()` | `runMediaDownload()` | `planAndInsertChunks()` + `runChunks()` → `finishDownload()` (`FileAssembler.assemble` → `StorageManager` → `historyDao.insert` → `chunkDao.deleteForDownload`).
5. **Observation & Notification**: `DownloadEngine.progress` (`StateFlow`) + `DownloadDao.observeAll()` feed both `DownloadService` (throttled active/paused/completed/failed notifications + `WIDGET_REFRESH` broadcast) and `DownloadRepositoryImpl.observeDownloads()` (`combine(Room, engine.progress)`) → ViewModels → Compose UI.

---

## 6. Manifest Permissions (`app/src/main/AndroidManifest.xml`)

| Permission | Reason / Usage |
|---|---|
| `INTERNET` | HTTP/HTTPS/HLS/DASH/BitTorrent transfers and built-in WebView |
| `ACCESS_NETWORK_STATE` | `ConnectivityNetworkMonitor` (`NetworkCallback`, metered/roaming/Wi-Fi detection) |
| `FOREGROUND_SERVICE` | Required for foreground `DownloadService` |
| `FOREGROUND_SERVICE_DATA_SYNC` | Android 14+ typed foreground service declaration for `dataSync` |
| `POST_NOTIFICATIONS` | Android 13+ runtime permission for progress/completion/error notifications |
| `RECEIVE_BOOT_COMPLETED` | `BootReceiver` restores interrupted downloads to `PAUSED` after reboot |

*`MANAGE_EXTERNAL_STORAGE` is intentionally NOT declared.*

---

## 7. Build Health & Environment Status

- **Local Toolchain Check (2026-12-21):**
  - OpenJDK `25.0.4.1` found at `C:\Program Files\Android\Android Studio\jbr\bin\java.exe`.
  - **Android SDK (`ANDROID_HOME` / `ANDROID_SDK_ROOT`) is NOT installed** on disk, and `~/.gradle` cache does not exist.
  - Therefore, Gradle compilation (`assembleDebug`, `lintDebug`, `testDebugUnitTest`, `connectedAndroidTest`) is **`BLOCKED_BY_ENVIRONMENT`** in this shell and cannot be executed locally.
- **Static Checks Executed:**
  - `python tools/phase_e_static_audit.py` → `PHASE_E_STATIC_AUDIT=PASS`.
  - XML parsing (40/40 files valid) and Kotlin delimiter balance (162/162 files balanced).
- **Known Static Compile/Runtime Blockers Found During Recon (to fix first in Phase 2):**
  1. **Compile error**: `feature/settings/.../SettingsScreen.kt:832,834` uses `DropdownMenu` & `DropdownMenuItem` without importing them.
  2. **Guaranteed runtime crash (NPE)**: `feature/home/.../HomeViewModel.kt:84,118-119` references `searchQuery` and `filter` in `combine(...)` before those properties are initialized.
  3. **Critical UI bug**: `feature/home/.../HomeViewModel.kt:61-63` `HomeUiState.isEmpty` logic is inverted (returns `true` when downloads exist!).
  4. **Queue sorting bug**: `core/database/.../DownloadDao.kt:36,48` sorts TEXT `priority` (`HIGH`/`NORMAL`/`LOW`) with `ORDER BY priority DESC` → produces `NORMAL > LOW > HIGH`.
