# Testing

## 1. Automated tests

Run JVM unit + integration tests:
```bash
./gradlew testDebugUnitTest
```

**Current test suite (v1.11.6):** 35 test files across `:app`, `:core:*`, and `:feature:*` (32 JVM unit/integration test files + 3 Android instrumented test files), including regression coverage for `AUD-001`–`AUD-033` (Room v1–v5 migrations, SAF delete safety, torrent export traversal, bounded `.torrent` reads, DASH/ISO-8601 parsing, ZIP SAF/ratio guards, VPN metered policy, Windows reserved filename stems, and magnet routing). Historical v1.2.0 verified baseline was 110 tests, 0 failures; run a fresh Android SDK 35 CI pass to verify the full v1.11.6 suite.

| Module | Test | Covers |
|---|---|---|
| core:common | `UrlValidatorTest` | normalization, scheme/host validation, extraction from free text |
| core:common | `TimeUtilsTest` | byte/speed/ETA/duration formatting |
| core:common | `NetworkPolicyEvaluatorTest` | Wi-Fi-only, roaming, offline, per-download override decisions |
| core:storage | `FileNameParserTest` | priority order, sanitization, Persian names, dedupe, reserved names, path-traversal neutralization, extension-preserving truncation |
| core:storage | `MimeTypeMapperTest` | ext↔MIME↔category mapping, inference from MIME, registered-MIME regression guards |
| core:downloader | `ChunkPlannerTest` | split rules: unknown size, no-range, small files, balance, caps |
| core:downloader | `RetryPolicyTest` | retryable vs permanent, exponential backoff bounds |
| core:downloader | `TokenBucketRateLimiterTest` | unlimited passthrough, monotonic-nanos refill, virtual-time throttling, composite |
| core:downloader | `SpeedTrackerTest` | rolling-window speed, pruning, restart, sparkline bound, tiny-interval safety |
| core:downloader | `ChunkDownloadTaskTest` **(MockWebServer, real HTTP)** | 206 happy path & resume-at-offset, misaligned `Content-Range`, 200-on-range → restart, 416 on resume vs fresh, 5xx/404 error mapping, truncated body → `ConnectionReset`, over-long body capped, chunked/unknown size to EOF, redirect with `Range` preserved, short-circuit when complete, header/`If-Range` passthrough, stale-byte truncation |
| core:network | `LinkProberTest` **(MockWebServer, real HTTP)** | `Range: bytes=0-0` strategy, sizes from `Content-Range`/`Content-Length`, quoted + RFC 5987 UTF-8 `Content-Disposition` (incl. Persian), 404/500 mapping, 416 tolerance |
| core:data | `ImportLinksUseCaseTest` | bulk validation, dedupe, txt bytes parsing |
| core:common | `ProxySettingsTest` | proxy config usability rules (host/port validation per mode) |
| core:network | `DynamicProxySelectorTest` | SYSTEM defers to default selector, NONE forces direct, MANUAL HTTP/HTTPS→`Proxy.Type.HTTP`, SOCKS5→`SOCKS`, invalid-config fallback, live setting changes |
| core:data | `EngineConfigMappingTest` | pins the settings→engine mapping: max concurrent, speed limit, network policy, battery/charging gates, auto-retry, auto-resume, conflict policy, timeouts, buffer |
| core:data | `AddDownloadConflictTest` | ASK policy → `FileExists` result; resolved OVERWRITE/AUTO_RENAME persisted per-download; global policies stored directly |
| core:storage | `UniqueFileNameTest` | AUTO_RENAME dedupe rule: extension survival, counters, dotfiles, extension-less names |

All tests are deterministic: they use MockWebServer, temporary folders and
virtual coroutine time — **no external network resources are contacted**.

Static analysis:
```bash
./gradlew :app:lintDebug    # verified: 0 errors
```

Instrumented (device/emulator):
```bash
./gradlew connectedAndroidTest
```
- `MainActivityLaunchTest` — launch smoke test + bottom navigation visibility.

## 2. Manual test checklist

### Network policies
- [ ] Set *Wi-Fi only*, start a download on cellular → status becomes **Waiting for Wi-Fi**
- [ ] Switch to Wi-Fi → download auto-resumes
- [ ] Airplane mode mid-download → **Waiting for network**, resume on reconnect
- [ ] Roaming (or simulated) with *Any except roaming* → paused

### Interruptions
- [ ] Kill the app process mid-download → relaunch shows it **Paused** with correct progress; resume continues from the same bytes
- [ ] Reboot mid-download → app opens with the download paused (no ghost "downloading"); resume works
- [ ] Pause → notification shows Paused with Resume action; tapping resumes
- [ ] Cancel → temp parts are removed (check `cache/parts`)

### Multi-part & resume
- [ ] Large file from a range-supporting server → details screen shows N part bars advancing independently
- [ ] Server without ranges → single connection, still completes
- [ ] Restart on a completed item → re-downloads from zero
- [ ] Duplicate URL while active → "already downloading" message

### Storage
- [ ] Default location saves into app downloads dir per category
- [ ] SAF folder pick persists across restarts
- [ ] Fill storage near threshold → download moves to **Waiting for storage**
- [ ] Delete file from Files → entry and file both gone

### Files & names
- [ ] Duplicate filename → auto-rename `file (1).ext` per conflict policy
- [ ] Persian/Unicode filename downloads and displays correctly
- [ ] Search filters, sort each of name/date/size, list/grid toggle
- [ ] Multi-select → batch delete

### Notifications
- [ ] Android 13+: deny POST_NOTIFICATIONS → downloads still work, no crash
- [ ] Notification buttons: pause, resume, cancel all function
- [ ] Many concurrent downloads → grouped, not spammy

### Battery
- [ ] Low battery (or threshold raised) → **Waiting for battery**; plug in → resumes
- [ ] Only-while-charging enabled → pauses when unplugged

### UX / a11y / i18n
- [ ] Dark mode + OLED theme + dynamic color
- [ ] Persian locale: full RTL mirroring, Persian strings everywhere
- [ ] TalkBack: actionable controls have labels
- [ ] Large font scale: no clipped text on cards
- [ ] Quick Settings tile pauses/resumes
- [ ] Share a link from Chrome → Vertex appears in share sheet with prefilled URL
- [ ] App shortcuts work from launcher long-press

### Integrity
- [ ] Provide a correct SHA-256 → verification passes; wrong value → mismatch warning, temp parts retained until user decision

## 3. Test philosophy

The engine's decision logic (planning, retry, limiting, gating, naming) is
pure Kotlin and covered by fast JVM tests; the IO-heavy paths (OkHttp, Room,
MediaStore) are exercised by the manual checklist above. Integration tests
with MockWebServer are a natural Phase 2 addition (`testImplementation
mockwebserver`) for 206/416/redirect matrix coverage.

## Theme verification matrix (baseline v1.2.0)

The theme pipeline is: Settings chip → `SettingsViewModel` → DataStore
(`theme_mode`) → `MainActivity` collection → `VertexTheme(mode, useDynamicColor,
reduceMotion)` → Material components + system bars. Selection applies on the
next recomposition frame (no restart) and is restored from DataStore after
app restart, process death and reboot.

For each of LIGHT / DARK / OLED run through:

| Check | LIGHT | DARK | OLED |
|---|---|---|---|
| Launch (splash already uses correct scheme) |   |   |   |
| Home list, empty state, download cards |   |   |   |
| Add-download screen + advanced options + dialogs |   |   |   |
| Details screen, chunk map, menus |   |   |   |
| Files screen, filters, multi-select |   |   |   |
| Settings incl. proxy card, text fields |   |   |   |
| Browser (WebView background bridge) |   |   |   |
| Bottom sheets / snackbars |   |   |   |
| Status & nav bar icon contrast | dark icons | light icons | light icons |
| Background is true black (`#000000`) | n/a | n/a | ✔ required |
| Restart app → theme persists |   |   |   |
| Kill process → relaunch → theme persists |   |   |   |

OLED-specific contrast: body text `#E0E3E3` on `#000000` ≈ 15.8:1, secondary
text `#B8B8B8` on `#000000` ≈ 9.9:1 — both far above WCAG AA (4.5:1).

## Settings behavior verification (baseline v1.2.0)

Every switch below is wired UI → DataStore → engine; the mapping is pinned by
`EngineConfigMappingTest` and behavior tests:

| Setting | Real effect |
|---|---|
| Max simultaneous downloads | engine scheduler slot count |
| Global speed limit (KB/s) | token-bucket limiter applied to every chunk |
| Auto-retry | off → 0 chunk retries; on → per-download max with backoff |
| Auto-resume | off → WAITING_* stays parked until manual resume |
| Connect/read timeout | per-download derived OkHttp clients |
| Network policy | Wi-Fi-only / roaming gate via `NetworkPolicyEvaluator` |
| Battery threshold / charging-only | engine condition gates |
| File-exists reaction | AUTO_RENAME dedupe / OVERWRITE / ASK dialog; answer persisted per download |
| Completed-notification auto-dismiss | `NotificationCompat.setTimeoutAfter` |
| History retention | daily cleanup prunes old entries |
| Remove deleted files | daily cleanup probes file existence |
| Proxy | `DynamicProxySelector` on both OkHttp clients |
| Reduce motion | progress animations snap |
