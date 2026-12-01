# Architecture

## 1. Overview

Vertex follows **Clean Architecture + MVVM** across 17 Gradle modules. The core
principle: **the download engine is a UI-free singleton whose only source of
truth is Room**; everything else — service, notifications, screens — observes
or commands it.

```
┌─────────────────────────────── app ────────────────────────────────┐
│  MainActivity · NavHost · Onboarding · QS Tile · About             │
└──────┬──────────────────────────────────────────────────────────────┘
       │
┌──────▼───────────────── feature:* (Compose UI + ViewModels) ──────┐
│  home · add-download · download-details · files · settings · browser │
└──────┬──────────────────────────────────────────────────────────────┘
       │ StateFlow in / events out
┌──────▼──────────────────────── core:data ──────────────────────────┐
│  Repositories (Download / Settings / Files / Torrent)             │
│  Use cases (Add, Observe, Control, Queue, Verify, Import, Torrent)  │
│  DeviceConditionsMonitor (network+battery) · EngineConfigSource    │
└──────┬──────────────────────────────┬──────────────────────────────┘
       │                              │
┌──────▼──────── core:downloader ─┐  ┌▼──────── service:download ───┐
│  DownloadEngine (queue pump)     │  │  DownloadService (FGS)       │
│  ChunkDownloadTask ×N (ranges)   │  │  Notifications (4 channels)  │
│  ChunkPlanner · RetryPolicy      │  │  BootReceiver (state fix)    │
│  TokenBucketRateLimiter          │  │  CleanupWorker (daily)       │
│  SpeedTracker · FileAssembler    │  └──────────────────────────────┘
└──────┬───────────────────────────┘
       │
┌──────▼──────────────────────── core:* infra ──────────────────────┐
│  database (Room) · torrent (jlibtorrent) · network (OkHttp+probe)  │
│  storage (SAF) · datastore · common                                  │
│  datastore (settings) · common (models/errors/utils)                │
└────────────────────────────────────────────────────────────────────┘
```

## 2. The download engine

`DownloadEngine` is a `@Singleton` with its own `SupervisorJob` scope.

**Lifecycle of a download:**
1. `AddDownloadUseCase` probes the link (GET `Range: bytes=0-0`), resolves the
   file name via `FileNameParser` (user input > Content-Disposition > URL path
   > MIME fallback, Unicode-safe), inserts a `QUEUED` row and calls
   `engine.enqueue(id)` plus `DownloadServiceController.ensureServiceRunning()`.
2. `pump()` (mutex-guarded) fills free slots from the Room queue ordered by
   `priority DESC, queue_order ASC`.
3. `runDownload(id)`:
   - **gates** — network policy (`NetworkPolicyEvaluator`), charging/battery
     rules, free-storage check. Blocked downloads move to `WAITING_*` and are
     re-evaluated whenever `EngineConditions` change;
   - **plans** — `ChunkPlanner` splits the byte range (skips split for small
     files / no-range servers / unknown sizes) and persists chunk rows;
   - **runs** — one `ChunkDownloadTask` per part in a child coroutineScope,
     each with its own retry loop. Reads are paced by
     `CompositeRateLimiter(global, perDownload)` token buckets;
   - **aggregates** — a 2 Hz ticker sums per-chunk progress into
     `StateFlow<Map<id, DownloadProgress>>` (with a 1 Hz Room flush and
     sparkline samples);
   - **assembles** — `FileAssembler` streams chunks into the resolved target
     (app dir / SAF), verifies size + optional checksum, writes
     history, cleans temp files.
4. Pause aborts registered OkHttp calls *before* cancelling coroutines, so
   sockets die instantly; chunk progress is flushed in the cancellation path.

**Resume correctness:** each chunk request carries `If-Range: <ETag>`. A `200`
answer means the server's copy changed → the engine resets all chunks once
(`SourceChanged`); a second occurrence fails the download.

**416 handling:** a `Range Not Satisfiable` surfaces as a typed error; already
complete chunks short-circuit before requesting.

## 3. Foreground service

`DownloadService` (type `dataSync`) exists to keep the process alive and to
mirror engine progress into notifications. It:
- starts foreground with a quiet keeper notification,
- updates per-download progress notifications (~throttled, `setOnlyAlertOnce`),
- handles intent actions from notification buttons and the QS tile,
- stops itself after 15 s with no active/waiting work.

Starting FGS from the UI is allowed (user-initiated). `BootReceiver`
deliberately does **not** start the service (Android 14/15 restricts dataSync
starts from `BOOT_COMPLETED`); it marks stale downloads `PAUSED`, and the next
app launch offers resume.

## 4. Storage strategy

| Target | Mechanism | Permission |
|---|---|---|
| Default | app-specific external `downloads/<category>/` | none |
| User folder | SAF `ACTION_OPEN_DOCUMENT_TREE` + persisted grant | none |

> Note: MediaStore destinations were removed in 1.12.0 — the code path was dead (never constructed). Downloads target the app dir or a user-picked SAF folder only.

Chunk `.part` files always live in `cache/parts/<id>/` (private), so an
interrupted merge can never corrupt the destination.

## 5. UI state modeling

Every screen follows the same contract:
- immutable `UiState` data class exposed as `StateFlow` via
  `stateIn(viewModelScope, WhileSubscribed(5s), initial)`,
- one-time effects (snackbars, navigation, clipboard) as `SharedFlow<Events>`,
- states cover Loading / Ready / Empty / Error; permission-dependent surfaces
  degrade gracefully (e.g., no notifications → downloads still run).

## 6. Dependency rule

`feature → core:data → {downloader, torrent, database, network, storage, datastore} → core:common`.
The service module depends on `core:data` only and is referenced by the app
manifest, never by features — which keeps the engine replaceable and the
feature modules thin.

## 7. Torrent foundation (Phase F1)

`core:torrent` is an isolated transport foundation around FrostWire jlibtorrent. It exposes metadata parsing, Magnet validation, safe torrent-path validation, and a single native `TorrentSessionManager` lifecycle wrapper. It does **not** start peer downloads from UI or `DownloadEngine` in F1.

The persistence boundary is a one-to-one `torrent_metadata` Room table keyed by the parent download id. The v4→v5 migration is additive and includes unique indexes for v1/v2 info-hashes so duplicate torrents are rejected transactionally.

F2 will add tracker/peer/piece orchestration and connect the persisted torrent records to the actual download engine.

## 8. Performance notes

- Throttled progress: engine emits at 2 Hz, notifications at ~1 Hz, DB flush at 1 Hz.
- Constant-memory: buffers are 8 KB–1 MB (configurable); assembly and hashing
  are streaming — 10 GB files never load into memory.
- `nonTransitiveRClass`, configuration cache and parallel build are enabled.
