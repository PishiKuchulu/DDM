## Phase A capabilities

Dragon Download Manager v1.4.0 adds HLS VOD, static DASH, persistent scheduling and completed-URL duplicate detection. Media downloads are non-DRM VOD only; live and encrypted/DRM manifests are rejected explicitly.

# Dragon Download Manager

A production-grade Android download manager: **multi-part parallel downloading, resumable transfers, queue management, foreground-service background downloads, and a privacy-first design** — built entirely with Kotlin, Jetpack Compose and Material 3.

![minSdk](https://img.shields.io/badge/minSdk-26%20(Android%208.0)-blue)
![targetSdk](https://img.shields.io/badge/targetSdk-35-green)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.20-purple)
![Compose](https://img.shields.io/badge/Compose-BOM%202024.09-4285F4)
![Tests](https://img.shields.io/badge/tests-509%20(506%20passing%2C%203%20skipped)-brightgreen)
![Version](https://img.shields.io/badge/version-1.12.6-orange)

> **v1.12.6 —** Launcher icon crop fixed for real: the 1.12.1 re-frame fit the art inside the 66dp *square*, but launchers mask with a *circle* — bright art still reached 166px from center (safe circle is 132px), so wing/tail/arrow tips were cut. The adaptive foreground and monochrome are now scaled to 53% (farthest bright pixel 117px, zero bright pixels outside the safe circle, measured). Legacy mipmap icons are unchanged. If the old icon persists after install, remove it from the home screen and re-add it — launchers cache icons. See `docs/RELEASE_NOTES.md`.

> **v1.12.5 —** Forensic audit fix wave (prompt edition 0): all 7 HIGH and 42 of 44 MEDIUM findings fixed — queue/Details pause & cancel now work, redirect-target SSRF closed, PIN lockout persisted, torrent honours the proxy (DHT toggle + upload cap in Settings), auto-resume honoured at startup, storage gate fixed, plus engine/repository/ViewModel/torrent test coverage (509 unit tests, Kover wired). See `docs/RELEASE_NOTES.md`.

> **v1.12.4 —** Atelier theme ported from Anvex (warm Paper/Ink schemes, Vazirmatn font bundled under SIL OFL 1.1, six accent dots in Settings → General, Atelier radii 12/16/20/28/36 and type scale). Layouts, navigation, icons, launcher icon and splash are untouched.

> **v1.12.3 —** User-selectable cache location (Settings → Battery &amp; storage): Internal (default), External app-private cache, or a Custom storage volume (e.g. SD card) chosen from the volumes the OS exposes. Governs chunk `.part` files and torrent work dirs (incl. `resume.dat`); final download destinations and updater APK staging are unchanged. Applies to new downloads/torrents; idle cache migrates best-effort on switch, running downloads keep their folder.

> **v1.12.2 —** Torrent completeness (per-file selection/priorities, seeding with ratio/time limits, fast-resume data, manual trackers), per-download speed limit editable from Details, and an in-app updater ported from Anvex (GitHub Releases, mandatory `.sha256` sidecar, same-signer verification, per-ABI asset picking). Settings stays an accordion, now with Torrent and Update sections.

> **v1.12.1 —** Launcher icon art re-framed inside the launcher safe zone (square fit — later measured insufficient, the circular mask still cut the art; properly fixed in 1.12.6) with the adaptive background matched to the art; Settings is now an accordion (each section expands/collapses on tap, General open by default, several sections may be open at once, typed-but-unsaved text survives collapsing a section).

> **v1.12.0 — Dragon Download Manager (rebrand of Vertex Download Manager).** New name and dragon launcher icon, release-signing wiring via `keystore.properties`, a max-retries control in Settings, app-lock attempt throttling (6-digit minimum, lockout backoff), torrent-folder open/delete in Files, and a foreground-service start for the widget action. Dead analytics/crash switches were removed: the app collects no analytics and sends no crash reports. **Build/runtime verification is intentionally pending for this source checkpoint.** See `docs/RELEASE_NOTES.md`.

---

## Features

### Download engine
- **Multi-connection downloads** — files split into parallel chunks when the server supports HTTP `Range` (up to 16 connections; auto-fallback to a single stream otherwise)
- **Full resume support** — survives network loss, app kill, process death and reboot via `If-Range`/`ETag` validation and persistent chunk metadata
- **Smart retry** — exponential backoff with jitter; permanent errors (expired links, invalid URLs) fail fast
- **Speed control** — per-download and global limits via a token-bucket algorithm, persisted across restarts
- **Integrity verification** — size check plus optional MD5 / SHA-1 / SHA-256 checksums; temp parts are only deleted after verification
- **Queue scheduler** — priorities (High/Normal/Low), max-concurrent setting, auto-start next, drag-to-reorder
- **Proxy support** — system / no proxy / manual HTTP, HTTPS (CONNECT) and SOCKS5, with optional authentication; applies to new connections instantly
- **BitTorrent (F2)** — `.torrent` and Magnet execution through FrostWire jlibtorrent, DHT/tracker/peer handling, pause/resume/cancel, rate limiting, live progress and secure export to the configured destination; selective file priority, seeding policy and fast-resume persistence remain later phases

### Conditions & automation
- **Network awareness** — Wi-Fi / cellular / roaming / metered policies, auto pause + auto resume
- **Battery & storage gates** — pause on low battery, only-while-charging mode, minimum free storage threshold
- **Process-death recovery** — Room is the source of truth; interrupted downloads are restored on next launch
- **Daily cleanup worker** — orphan `.part` files are removed automatically

### UI (Compose + Material 3)
- Home dashboard: aggregate speed meter + sparkline, searchable downloads, status filters, queue with drag-reorder
- Add-download: link probe preview (name/size/type/resumability), bulk import (paste / .txt), advanced options (headers, UA, referrer, checksum, constraints)
- Details: progress ring, per-chunk visualization, speed graph, error log, checksum verification
- Files: category chips, search, 4-way sort, list/grid, multi-select batch delete
- Built-in browser with a compliant direct-file link catcher
- Full settings suite, onboarding, About/Legal
- **Dynamic color, light/dark/OLED themes, full RTL (English + Persian), accessibility labels**

### Background & notifications
- Foreground service (`dataSync` type) with grouped progress notifications and pause/resume/cancel actions
- Quick Settings tile (pause all / resume all), launcher shortcuts
- Share-sheet target and `ACTION_VIEW` http/https handling

### Privacy & compliance
- No ads, no trackers, no analytics unless explicitly enabled
- Scoped storage only — app dir / SAF; **`MANAGE_EXTERNAL_STORAGE` is never requested** (MediaStore destinations were removed in 1.12.0 — the code path was dead)
- Never reads the clipboard in the background
- No DRM circumvention, no paywall bypass, no unauthorized access. Torrent support is implemented in staged phases; the current F2 engine handles active torrent execution while selective file priority, seeding policy and fast-resume persistence remain later phases.

---

## Tech stack

| Concern | Choice |
|---|---|
| Language | Kotlin 2.0.20 |
| UI | Jetpack Compose, Material 3, dynamic color |
| Architecture | Clean Architecture + MVVM, 17 Gradle modules |
| Async | Coroutines + Flow (StateFlow/SharedFlow) |
| DI | Hilt (incl. HiltWorker) |
| Persistence | Room (downloads, chunks, history) + DataStore (settings) |
| Networking | OkHttp (range requests, redirects, TLS) |
| Background | Foreground service (dataSync) + WorkManager (cleanup) |
| Build | Gradle Kotlin DSL + version catalog, AGP 8.6.1 |

---

## Build & run

**Requirements:** Android Studio Ladybug (or newer), JDK 17, Android SDK 35.

1. Open the project root in Android Studio and let it sync.
2. Run the `app` configuration on a device/emulator (minSdk 26).
3. Debug APK from the CLI:
   ```bash
   ./gradlew assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
   ```
   The official Gradle wrapper (`gradlew`, `gradlew.bat`,
   `gradle-wrapper.jar`) is committed for Gradle 8.10.2 — no extra setup
   beyond JDK 17 and the Android SDK is required.

**Unit & integration tests (JVM, no device needed):**
```bash
./gradlew testDebugUnitTest     # 229 test methods present; execution pending
```
Covers: URL validation, formatting, filename parsing/sanitization (incl. Persian), MIME/category mapping, chunk planning, retry policy, token-bucket limiter, speed tracker, network policy evaluation, bulk import — plus **real-HTTP MockWebServer integration tests** for `ChunkDownloadTask` (206 resume, misaligned ranges, 200-on-range, 416 semantics, redirects, truncation) and `LinkProber` (probing strategy, `Content-Disposition` RFC 5987, error mapping).

**Static analysis:**
```bash
./gradlew :app:lintDebug
```

**Instrumented tests (device required):**
```bash
./gradlew connectedAndroidTest
```

---

## Module map

```
app/                     MainActivity, navigation, onboarding, QS tile, About, resources (EN/FA)
core/
  common/                Shared models, error hierarchy, utils, policy evaluator
  designsystem/          DDM theme, colors, typography, reusable components
  database/              Room entities, DAOs, database
  datastore/             Settings DataStore
  network/               OkHttp clients, link prober, connectivity monitor
  storage/               Scoped-storage targets (app/SAF), filename parser,
                         MIME mapper, checksum verifier
  downloader/            THE ENGINE: chunk tasks, planner, retry, rate limiting,
                         speed tracking, assembler, queue pump
  torrent/               BitTorrent F1 foundation: metadata, Magnet validation,
                         native libtorrent session lifecycle boundary
  data/                  Repositories, use cases, device conditions monitor
service/download/        Foreground service, notifications, boot receiver, cleanup worker
feature/
  home/                  Dashboard
  add-download/          Add / bulk import flow
  download-details/      Details + checksum
  files/                 Library / file manager
  settings/              Settings
  browser/               Built-in link-catcher browser
```

Data flow: **UI → ViewModels → Use cases → Repositories → (Engine + Room) → OkHttp/Storage**. The engine is UI-independent and fully unit-testable in isolation.

---

## Localization

English (default) and Persian (`values-fa`) ship in v1. All user-facing strings live in resources; layouts use start/end everywhere, so adding a new locale requires only a new `values-<tag>/strings.xml` set.

---

## Current staged limitations

- Browser link catching works for direct file URLs and WebView download events; it intentionally does not sniff protected streams.
- Selective torrent file priority, seeding policy and crash-safe libtorrent fast-resume persistence are planned for later torrent phases.
- Per-category remembered folders are not persisted yet — a single default folder applies.
- Instrumented (on-device) tests beyond the launch smoke test are still to be expanded; the JVM suite covers engine semantics in depth.

## License & compliance

Licensed under the MIT License — see `LICENSE`. Keep the compliance notes in `docs/PRIVACY_POLICY.md` in sync with any changes.

## UI/UX design system
The UI is implemented against `design-system/MASTER.md` with page overrides under `design-system/pages/`. The design system is a human-maintained product specification; generator/validator JSON artifacts are intentionally not shipped in the production source tree.

## Security
Proxy passwords are encrypted at rest with an AES-256-GCM data key held by Android Keystore. Credentials are never written as plaintext to DataStore and are never included in logs or diagnostics. If a legacy plaintext credential is found during startup and Keystore encryption is unavailable, it is removed rather than retained insecurely. See `docs/SECURITY.md`.


## v1.10.2 Product Behavior Update
- Downloads never start merely because the app opens.
- New links and imported torrents are queued/paused until the user explicitly starts them.
- Default download destination is configured once in Settings and shown on Add Download.
- Add Download and Home UI updated with queue-first UX and persistent Add Download action.
- Built-in browser no longer uses a hard-coded third-party homepage.


## Security hardening — v1.11.6
- App-lock PIN creation requires 6–12 digits.
- PIN salt/verifier are encrypted with a dedicated Android Keystore AES-256-GCM key.
- Legacy plaintext PIN records are migrated once and removed from DataStore.
- Legacy HTTP downloads are supported intentionally; the Add Download UI warns when an `http://` URL is used.
- Android backup/transfer excludes app-private files, database, shared preferences and external storage to keep download metadata and credentials local.
- Build and runtime verification remain pending until the planned final verification pass.


### v1.11.6 follow-up hardening

- App-private file opening now uses `FileProvider` content URIs in both Files and Download Details.
- History retention remains fully exposed through Settings and is connected to cleanup behavior.
- Legacy unused `startDownloadsWithoutConfirmation` state was removed rather than exposed as a non-functional control.
- `FLAG_SECURE` protects the UI while App Lock is active.
- Embedded WebView disables local file/content access, file-origin universal access, mixed content, and enables Safe Browsing.
- Build/runtime verification remains pending for this source package.
