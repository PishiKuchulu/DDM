# Testing

## 0. Baseline (1.12.5 test wave, 2026-12-03)

- **509 unit tests (`@Test`) in 81 test files** (HEAD `db2b89d`, 1.12.4: 350
  tests in 52 files; this wave added 159 — Test Agent 1: 150, Test Agent 2: 9).
  Counted by regex `@Test\s+fun` over `**/src/test/**/*.kt`.
- **Per-module results from the 2026-12-03 runs** (JUnit XMLs, `--no-build-cache`,
  each task EXECUTED — see §1.1). The final full-suite run is
  `./gradlew testDebugUnitTest`; its per-module tallies replace the
  targeted-run numbers below where they differ.

| Module | Tests | Passed | Failed | Skipped | Notes |
|---|---|---|---|---|---|
| core:common | 83 | 83 | 0 | 0 | |
| core:downloader | 111 | 111 | 0 | 0 | 407 test fixed + re-verified 2026-12-03 (was 110/111) |
| core:storage | 46 | 46 | 0 | 0 | SAF tests fixed + re-verified 2026-12-03 (was 45/46) |
| core:data | 38 | 37 | 1 | 0 | soft-delete re-add fails — main-source bug, §4.1 |
| core:database | 12 | 12 | 0 | 0 | |
| core:datastore | 38 | 38 | 0 | 0 | isolation fix 2026-12-03 (was 36/38) |
| core:network | 33 | 33 | 0 | 0 | |
| core:torrent | 52 | 52 | 0 | 0 | |
| core:designsystem | 11 | 8 | 0 | 3 | VertexThemeTest @Ignored — needs a device, §4.4 |
| feature:files | 10 | 5 | 5 | 0 | last completed FULL-module run 5/5 (§4.3); ScreenTest-only re-runs: 3/4 (search fix verified, bulk-delete still failing) |
| app | 4 | — | — | — | BLOCKED: main-source compile errors, §4.5 |
| feature:home | 12 | — | — | — | BLOCKED: main-source compile errors, §4.5 |
| feature:add-download | 15 | — | — | — | BLOCKED: main-source compile errors, §4.5 |
| feature:download-details | 14 | — | — | — | BLOCKED: main-source compile errors, §4.5 |
| feature:settings | 12 | — | — | — | BLOCKED: main-source compile errors, §4.5 |
| feature:browser | 6 | — | — | — | BLOCKED: main-source compile errors, §4.5 |
| service:download | 12 | — | — | — | BLOCKED: main-source compile errors, §4.5 |

"—" means the module's tests could not run at all: the module does not
compile (main source), so no test task executed and no fresh JUnit XML
exists. Test counts in those rows are the `@Test` annotations present in
the (uncompiled) test files.

Static analysis (`:app:lintDebug`, report 2026-12-03 12:23 UTC,
`app/build/reports/lint-results-debug.xml`): **0 errors, 61 warnings**
(all 61 severity=Warning).

## 1. Automated tests

### 1.0 Environment (sandbox recipe)

```bash
export GRADLE_USER_HOME=/home/hatch/.gradle
export JAVA_HOME=~/workspace/.jdk17
export ANDROID_HOME=~/workspace/tools/android-sdk
export JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true"
./gradlew testDebugUnitTest --no-build-cache --no-parallel \
  -Dorg.gradle.jvmargs="-Xmx2048m -Dfile.encoding=UTF-8"
```

- The dependency shim must be running (`~/workspace/.m2shim/shim.py` on
  `127.0.0.1:8971`); restart with `setsid nohup python3
  ~/workspace/.m2shim/shim.py` if `curl http://127.0.0.1:8971/` fails.
- Test worker JVM heap is 512 MB (AGP default; no module sets
  `maxHeapSize`). Robolectric + Compose + mockk + Turbine in one worker
  is close to that limit — see §4.3.
- `/tmp` is a 512 MB tmpfs. Each Robolectric run extracts ~200 MB into
  `/tmp/robolectric-nativeruntime*`; a killed run leaves the dir behind.
  **Clean stale dirs before a full run:**
  `rm -rf /tmp/robolectric-nativeruntime* /tmp/ddm-*`. A clean JVM exit
  removes its own dir; only killed runs leak.

### 1.3 Do not run the whole suite in one invocation (sandbox limit)

A single `./gradlew testDebugUnitTest` over all 17 modules died on
2026-12-03 after 11 minutes with **"Gradle build daemon disappeared
unexpectedly"** — the daemon itself threw `OutOfMemoryError` (see
`~/.gradle/daemon/8.10.2/daemon-3071.out.log`; several older daemon logs
show the same). The 2 GB daemon heap (`-Xmx2048m`) is exhausted by the
accumulated Kover-instrumented test runs. The suite produced NO fresh
JUnit XMLs (tasks that started died with the daemon). **Run modules in
small groups** (e.g. 6 at a time, `--continue`), and re-run the Kover
report tasks with `-x testDebugUnitTest` so they do not re-execute tests.
A 3 GB daemon heap (`-Xmx3072m`) was enough for the Kover report runs.

### 1.1 Verification procedure (AUD-605)

A test result counts only if all three hold:

1. The Gradle invocation passes `--no-build-cache`.
2. Every `:testDebugUnitTest` task line in the log has no outcome suffix
   (plain `> Task :<module>:testDebugUnitTest` = EXECUTED). Check with:
   `grep -E '> Task .*testDebugUnitTest (FROM-CACHE|UP-TO-DATE|SKIPPED|NO-SOURCE)'`
   — it must print nothing. (Other tasks — compile, resources — are
   legitimately UP-TO-DATE when sources are unchanged.)
3. The JUnit XMLs' modification times fall inside the run window:
   `ls -l --time-style=+%H:%M <module>/build/test-results/testDebugUnitTest/`.
   Filtered runs (`--tests`) wipe the other classes' XMLs in that
   module — tallies must come from a full (unfiltered) run only.

Tally helper: `/tmp/tally.py <module-dir>` prints per-class and module
totals from the XMLs and exits 1 on any failure/error.

### 1.2 Coverage (Kover)

Kover 0.8.3 is wired in the root `build.gradle.kts` (`subprojects { apply
(plugin = "org.jetbrains.kotlinx.kover") }`) and `gradle/libs.versions.toml`.
Generate per-module reports after a full test run:

```bash
./gradlew koverXmlReportDebug --no-build-cache --no-parallel --continue
```

Reports land at `<module>/build/reports/kover/reportDebug.xml`. Per-module
line coverage from the generated reports (2026-12-03, `koverXmlReportDebug`
run with `-x testDebugUnitTest`, i.e. reports over the last completed test
runs — see the caveats below the table):

| Module | Line coverage |
|---|---|
| core:common | 62.3% (426/684) |
| core:data | 31.7% (298/939) |
| core:database | 23.8% (783/3296) |
| core:datastore | 66.9% (346/517) |
| core:designsystem | 30.2% (168/556) |
| core:downloader | 65.9% (876/1330) |
| core:network | 58.0% (138/238) |
| core:storage | 49.2% (264/537) |
| core:torrent | 37.2% (260/698) |
| feature:files | 56.2% (303/539) |
| app, feature:home, feature:add-download, feature:download-details, feature:settings, feature:browser, service:download | no report — modules do not compile (§4.5) |

Key classes: `DownloadEngine` 47.9% (313/653 lines),
`DownloadRepositoryImpl` 46.7% (77/165), `FilesViewModel` 56.5% (26/46),
`FilesScreenKt` 68.1% (96/141). (ViewModel coverage for the other
features cannot be measured until those modules compile.)

Caveats: `core/data`'s first report read 0.0% because a killed run
(daemon OOM, §1.3) truncated its binary coverage file; the number above
is from a clean re-run of the full module. `feature/files`' report is
over ScreenTest-only runs — the ViewModel `runTest` tests never completed
(§4.3), so their lines are covered only via the screen tests that
instantiate the ViewModel. The other eight modules' reports are over
their last completed full-module runs.

## 2. Test table

All tests are deterministic: they use MockWebServer, temporary folders and
virtual coroutine time — **no external network resources are contacted**.

| Module | Test file | @Test | Covers |
|---|---|---|---|
| app | VertexDownloadWidgetTest | 4 | widget layout inflates + state updates; provider registered; locked/idle strings; speed rendered via TimeUtils.formatSpeed (2.0 KB/s, 0 B/s) |
| core:common | HostValidatorTest | 5 | loopback/private/link-local rejection; public IP acceptance; validateUrl |
| core:common | ProxySettingsTest | 4 | proxy mode usability rules |
| core:common | TimeUtilsTest | 5 | byte/speed/ETA/duration formatting |
| core:common | UrlValidatorTest | 16 | normalization, schemes, magnet URIs, extraction from free text |
| core:common | CacheLocationResolverTest | 8 | internal/external/custom roots, legacy fallback, entryDir preference |
| core:common | CacheMaintenanceTest | 8 | directorySizeBytes, migrateIdle, clearIdle, cross-volume copy, failed-copy leaves no partial dest |
| core:common | NetworkPolicyEvaluatorTest | 7 | offline/cellular/unmetered/roaming decisions, per-download override |
| core:common | AppUpdateControllerTest | 8 | manual/silent update checks, dismiss, stale-APK sweep |
| core:common | DdmUpdateCheckerTest | 17 | redirect-host allowlist, DDM release-URL guard, strict-tag scan, per-ABI pick, checksum fetch, download pre-flight guards, fail-closed signer check |
| core:common | VersionNumbersTest | 5 | tag parsing, overflow returns null, valid parse, newer detection |
| core:data | ImportLinksUseCaseTest | 4 | bulk validation, dedupe, txt bytes parsing |
| core:data | EngineConfigMappingTest | 4 | settings→engine mapping pins |
| core:data | AddDownloadConflictTest | 6 | ASK/OVERWRITE/AUTO_RENAME conflict policies |
| core:data | AddDownloadDuplicateTest | 8 | duplicate-URL handling per status, normalization |
| core:data | AddDownloadRaceTest | 1 | two concurrent adds of one URL → one Success + one DuplicateActive (real Room v7 + real LinkProber) |
| core:data | AddTorrentFoundationUseCaseTest | 1 | invalid magnet rejected before repository call |
| core:data | QueueUseCaseOrderingTest | 1 | ordered queue honors priority then queue order |
| core:data | RestoreStateUseCaseTest | 3 | autoResume resumes interrupted; off / not-allowed only parks, service not started |
| core:data | DownloadRepositoryImplTest | 8 | one-sided checksum rejected at add; live duplicate throws; soft-deleted re-add (FAILS — §4.1); restoreInterrupted parks; setPriority |
| core:data | DownloadSpeedLimitMappingTest | 2 | per-download speed-limit mapping incl. zero = unlimited |
| core:database | DatabaseMigrationTest | 8 | v1→v7, v2→v7, v3→v7, v4→v5 torrent metadata, v5→v6 seven torrent columns, v6→v7 duplicate collapse + uniqueness + soft-delete re-add, fresh install, downgrade |
| core:database | DownloadDaoPriorityTest | 2 | queue ordering by priority then queue_order |
| core:database | DownloadDaoSpeedLimitTest | 2 | per-download speed-limit persistence |
| core:datastore | AccentSettingsTest | 2 | default accent orange; accent persists |
| core:datastore | CacheLocationProviderTest | 1 | stored CUSTOM setting returned on first background read (not INTERNAL default) |
| core:datastore | CacheLocationSettingsTest | 3 | defaults internal; mode/path persist; unknown mode falls back |
| core:datastore | CookieStoreAesGcmTest | 3 | cookie import round-trips through real AES-GCM; fresh IV per encrypt; tampered ciphertext yields no cookies |
| core:datastore | CookieStoreTest | 15 | Netscape import, RFC 6265 domain/path rules, expiry, Secure flag, re-import replace, header import, undecryptable payload |
| core:datastore | PinCredentialStoreTest | 7 | verifier round-trip, wrong/similar PIN rejected, fresh salt, PIN never stored, length enforced, corrupt record fails closed |
| core:datastore | PinLockoutTest | 5 | failures persist across restart; 5th sets 30 s lockout; 2nd doubles to 60 s; unlock clears; 10 concurrent lose no increment |
| core:datastore | SettingsDataStoreDefaultsTest | 2 | dynamic color defaults true; torrent DHT true + upload limit 0 |
| core:designsystem | AtelierThemeTest | 8 | six accent presets, luminance rule, paper/ink tokens, shapes, type scale, Vazirmatn |
| core:designsystem | VertexThemeTest | 3 | BLUE accent composes the blue preset primary in light + dark; differs from orange default — @Ignored, needs a device (§4.4) |
| core:downloader | AdjustableRateLimiterTest | 4 | zero/negative limit, setLimit, throttling while running |
| core:downloader | ChunkDownloadTaskTest | 23 | 206 resume/matching range, 200-on-range restart, 416 semantics, 5xx/404 mapping, 407 → ProtocolException, truncated/over-long bodies, redirects, short-circuit, stale-byte truncation, unwritable part fails |
| core:downloader | ChunkPlannerTest | 6 | split rules: unknown size, no-range, small files, balance, caps |
| core:downloader | DownloadScheduleEvaluatorBoundaryTest | 14 | overnight/same-day window boundaries, week crossing, zero mask, clamping |
| core:downloader | DownloadScheduleEvaluatorTest | 3 | cross-midnight rules, same start/end = all day |
| core:downloader | FileAssemblerTest | 5 | unknown checksum algorithm non-retryable; SHA-256 match; mismatch deletes partial; size mismatch |
| core:downloader | MediaManifestDownloaderExtendedTest | 23 | HLS live/encryption/BYTERANGE/MAP/multi-map/cross-host/partial-segment rules; DASH templates/timeline/DRM/live rejection |
| core:downloader | MediaManifestDownloaderTest | 8 | HLS VOD concat, master variant pick, DASH static assembly, progress, 2 MiB manifest cap, segment cap, zero-duration rejection, 4 GiB total cap (sparse pre-seeded part) |
| core:downloader | RetryPolicyTest | 5 | retryable vs permanent, 5xx vs 4xx, exponential backoff bounds, fatal classification |
| core:downloader | SpeedTrackerTest | 5 | rolling-window speed, pruning, reset, sparkline bound, tiny-interval safety |
| core:downloader | TokenBucketRateLimiterTest | 6 | unlimited passthrough, monotonic-nanos refill, virtual-time throttling, composite |
| core:downloader | DownloadEngineTest | 9 | storage gate parks on 0 free bytes; tight-relaunch loop (bug demo, §4.2); network gate parks on metered; mid-flight gate park (RT-15); mid-flight network loss → WAITING_FOR_NETWORK; E2E byte-exact; resume after kill; source-changed restart; cancel cleanup |
| core:network | LinkProberTest | 16 | Range strategy, sizes, Content-Disposition (incl. RFC 5987/Persian), 404/500/416 mapping, cross-host header stripping |
| core:network | NetworkModuleTest | 4 | redirect to private host throws; same-host succeeds; Referer dropped cross-host, kept same-host |
| core:network | DynamicProxySelectorTest | 8 | NONE/SYSTEM/MANUAL mapping, invalid-config fallback, live changes |
| core:network | SocksProxyAuthenticatorTest | 5 | SOCKS5 auth answers only for matching proxy/settings |
| core:storage | ArchiveExtractorSecurityTest | 11 | traversal/absolute/canonical-path rejection, entry cap, corrupt/empty archives, unique dest dirs |
| core:storage | ArchiveExtractorTest | 6 | valid zip byte-exact; corrupt/truncated/non-ZIP throw; SAF stream closed on bad magic; SAF open failure surfaces (not NPE/silent) |
| core:storage | FileNameParserTest | 15 | priority order, sanitization, Persian names, dedupe, reserved stems incl. CON.txt, traversal neutralization, truncation |
| core:storage | MimeTypeMapperTest | 8 | ext↔MIME↔category mapping, inference, registered-MIME guards |
| core:storage | StorageManagerCacheTest | 2 | tempDirFor under chosen/legacy cache roots |
| core:storage | UniqueFileNameTest | 4 | counter before extension, dotfiles, incrementing |
| core:torrent | TorrentEngineContractTest | 4 | magnet/local sources, seed defaults, snapshot defaults |
| core:torrent | TorrentEngineTest | 3 | readSource rejects oversized file URI; small read; removeTracker absent false |
| core:torrent | TorrentResumeStoreTest | 6 | save/load round-trip, missing/empty/oversized refused, delete, overwrite |
| core:torrent | TorrentSessionManagerTest | 3 | manual SOCKS5 proxy remembered; DHT-off remembered, no session started; Long.MAX_VALUE upload limit no-throw |
| core:torrent | SeedLimitsTest | 12 | ratio/time limits, ratioAgainstTotal (pure seed, zero total), shouldStopForTotal |
| core:torrent | TorrentFilePrioritiesTest | 6 | defaults, skip/high mapping, out-of-range dropped, duplicates keep last, libtorrent round-trip |
| core:torrent | TorrentMetadataJsonTest | 5 | file/selection/tracker round-trips, corrupt JSON → empty, unknown priority → NORMAL |
| core:torrent | TorrentValidationTest | 13 | magnet forms, traversal/size limits, tracker URL rules, seed-limit bounds |
| feature:add-download | AddDownloadScreenTest | 3 | destination summary opens folder picker; reset-to-default; category chips scroll horizontally |
| feature:add-download | AddDownloadViewModelBehaviorTest | 5 | oversized torrent rejected by size + by capped stream; small torrent read off Main byte-exact; oversized txt pastes nothing |
| feature:add-download | AddDownloadViewModelTest | 7 | startImmediately defaults true + flows to request; submitSingle throwing emits Error; magnet success/duplicate/invalid incl. resume behavior |
| feature:browser | BrowserScreenTest | 2 | null initial URL composes; error banner + Retry clears it (WebViewClient 404/SSL paths need a device) |
| feature:browser | BrowserViewModelTest | 4 | onPageError/clearError/onNavigated/onProgress |
| feature:download-details | DownloadDetailsScreenTest | 8 | loading indicator; cancel shown/absent + delegates; speed limit commits on Done + blank restores; torrent pending card; tracker remove; verifying label |
| feature:download-details | DownloadDetailsViewModelTest | 6 | cancel throwing emits Error; checksum three-way mapping; openFailed; removeTracker delegates + TrackerInvalid on failure |
| feature:files | FilesScreenTest | 4 | loading indicator; bulk-delete dialog names count + deletes only on confirm; search clear button empties the query; path-less content URI renders + opens without crashing |
| feature:files | FilesViewModelTest | 6 | no INCOMPLETE filter + incompleteCount; deleteFile emits Deleted; deleteSelected throwing emits Error; no toggleFavorite; no ShareRequested |
| feature:home | HomeScreenTest | 6 | Resume-All shown/hidden; filter chips 48dp; sparkline contentDescription; overflow restart + copy-link |
| feature:home | HomeViewModelTest | 3 | pause throwing emits ShowMessage + resume still executes; copyLink emits CopyToClipboard; uiState grouping |
| feature:home | QueueSectionTest | 3 | Pause/Cancel invoke callbacks once with row id; buttons ≥ 48dp |
| feature:settings | SettingsScreenTest | 6 | invalid speed keeps typed value + error, never commits; seed limits commit on Done + blank restores; accent row disabled under dynamic color; switch Role.Switch + stateDescription; weekday strings; smoke (imePadding has no semantics surface) |
| feature:settings | SettingsViewModelTest | 6 | cookie import count + off-Main read + read-failure Error; DHT toggle persists; upload limit persists 524288; limit 0 committed explicitly |
| service:download | DownloadServiceTest | 3 | pause delegates to engine; throwing pause posts failure notification + survives; outcome observer restarts after failure |
| service:download | CleanupWorkerCacheLocationTest | 2 | external/internal mode sweep roots |
| service:download | CleanupWorkerTest | 7 | orphan temp + orphan torrent dirs deleted; chunk-row dir kept; seeding torrent kept; completed non-seeding deleted; throwing step retry then failure; orphan torrent dir with no row deleted |

## 3. Instrumented (device/emulator) tests

```bash
./gradlew connectedAndroidTest
```

- `MainActivityLaunchTest` — launch smoke test + bottom navigation visibility.
- **Status: UNVERIFIED — no device/emulator in this sandbox; never attempted.**
  Device-only items: VertexThemeTest composition wiring (§4.4),
  WebViewClient 404/SSL paths, two-peer libtorrent (RT-09), updater
  APK re-signing (AUD-608), AppLock scroll check.

## 4. Known failures, bugs, and blocked modules

### 4.1 Room 6→7 partial-unique-index divergence (main-source bug)

`DownloadRepositoryImplTest` — "soft deleted url can be re-added" fails
with `SQLiteConstraintException: UNIQUE constraint failed: downloads.url`.
Migration `MIGRATION_6_7` creates a PARTIAL index
(`VertexDatabase.kt:116-117`: `CREATE UNIQUE INDEX … ON downloads (url)
WHERE is_deleted = 0`), but the `@Entity` declares a plain unique index
(`DownloadEntity.kt:22`) and the committed schema
`core/database/schemas/.../VertexDatabase/7.json:266-272` has `createSql`
WITHOUT the WHERE clause — so fresh installs / in-memory DBs get the
non-partial index. The v6→v7 migration path passes
(`DatabaseMigrationTest`, 8/8); only the fresh-install path is wrong.
Room's schema check compares name/columns/uniqueness only, so it does
not catch the divergence. **Fix belongs in main source (entity or
schema); not fixed by this wave.**

### 4.2 DownloadEngine tight relaunch loop (main-source bug, test documents it)

With `autoResume` on, a storage-parked download is re-admitted by
`nextEligible` — `conditionsNowAllow` checks only network/battery, never
storage — so the engine relaunches, the gate parks it again, repeat with
no delay/backoff. Files: `core/downloader/.../engine/DownloadEngine.kt`
(`pump` ~392, `nextEligible` ~410, `conditionsNowAllow` ~427,
`gateConditions` ~1004). Test asserting the bug:
`DownloadEngineTest` — "autoResume on storage parked download relaunches
in a tight loop" (`verify(atLeast = 5) { storage.freeBytesAtTree(any()) }`
after 400 ms). **This test is expected to KEEP FAILING until main source
is fixed; it is a bug demo, not a regression.**

Also latent in the same file (`DownloadEngine.kt:177-186`): the `init`
network collector `while (isActive) { networkMonitor.status.collect {
pump() } }` re-collects immediately when the flow completes normally
(the 5 s delay exists only on the exception path). Production
`callbackFlow` never completes, so it is invisible there — but any
completing flow (mock, monitor restart) spins unboundedly and OOM'd the
test worker (535k mockk invocations). The test works around it by
stubbing `networkMonitor.status` with a never-completing `StateFlow`
(`DownloadEngineTest.setUp`).

### 4.3 feature:files — OOM + screen failures

Last completed run (2026-12-03 ~14:47 UTC): 10 tests, 5 pass, 5 fail.

- **3× `OutOfMemoryError: Java heap space`** in `FilesViewModelTest`
  ("deleteFile emits Deleted 1 on success" ran 127 s, then OOM;
  "incompleteCount…" and "deleteSelected throwing…" OOM'd in <2 s on the
  exhausted heap). Root cause, established by evidence: the ViewModel's
  `init` launches an infinite 5 s free-bytes polling loop in
  `viewModelScope` (`FilesViewModel.kt:130`), and `runTest` advances
  virtual time until the scheduler is idle — the loop never terminates,
  so the scheduler spins forever in virtual time and the 512 MB worker
  OOMs. (The same loop exists in `HomeViewModel.kt:131`; the same
  `viewModelScope.cancel()` guard was added to its tests pre-emptively.)
  Fix applied in test code: `vm.viewModelScope.cancel()` at the end of
  each `runTest` test (`ViewModel.clear()` is internal and not callable).
  **Verification did not complete: the re-run timed out at 600 s with no
  JUnit XMLs written** — the worker is extremely slow under
  Robolectric + Compose + mockk + Turbine + Kover in 512 MB (the screen
  tests alone took 235 s for 4 tests). The fix is UNVERIFIED; the module
  needs a bigger worker heap (`maxHeapSize` — a build-file change outside
  this wave's scope) or a CI run to verify.
- **2× `FilesScreenTest` failures** in the same run: "search clear button"
  (the search field's editable text plus the matching row are 2 nodes
  with text "2.bin"; the test asserted exactly 1 — fixed to
  `assertCountEquals(2)` and **verified passing** in a ScreenTest-only
  re-run 2026-12-03), and "bulk delete dialog" (the first row had not
  composed yet when the long-press ran — a `waitUntil` for the row plus
  `waitForIdle()` was added, but the test **still fails** with
  `ComposeTimeoutException: Condition still not satisfied after 5000 ms`:
  the rows never appear in this test under Robolectric, while they do in
  the later tests of the same class — order-dependent main-looper timing
  that needs deeper investigation). The content-uri test (AUD-511) and
  the loading test pass.
  `performLongClick` does not exist in compose-ui-test 1.6 — the test
  uses `performTouchInput { longClick() }`.

### 4.4 VertexThemeTest — @Ignored (needs a device)

All 3 tests are `@Ignore`d. Both `createComposeRule` and
`createEmptyComposeRule` launch a `ComponentActivity` through
`ActivityScenario`, and Robolectric cannot resolve it in a unit test:
"Unable to resolve activity for Intent … MAIN … ComponentActivity"
(robolectric/robolectric#4736). Tried and refuted 2026-12-03:
`compose-ui-test-manifest` is already on `debugImplementation`, and a
`src/test/AndroidManifest.xml` declaring the activity is NOT merged into
the unit-test manifest (no `*UnitTest*` merged manifest exists in the
build dir). A headless `Recomposer` composition is also out:
`VertexTheme` reads `LocalView.current` and runs a window `SideEffect`.
The accent VALUES are covered by `AtelierThemeTest` (preset primaries +
luminance rule); only the composition wiring needs a device/emulator run.

### 4.5 Blocked modules — main-source compile errors (fix wave, not tests)

Seven modules do not compile (main source, introduced by the uncommitted
source-fix wave — `git show HEAD:` has none of these; HEAD compiles).
Their test files are written but cannot run until main source compiles.
45 compiler errors in total (2026-12-03 14:31 UTC,
`/tmp/gradle-groupB.log`):

- **`minimumInteractiveComponentSize` unresolved — 23 sites in 5 files.**
  The API exists only in Compose Foundation 1.7.0+ (BOM 2024.10.00);
  the project pins BOM **2024.09.03** (Foundation 1.6.x).
  Files: `SettingsScreen.kt` (8: lines 27, 485, 615, 645, 1147, 1291,
  1312, 1539), `HomeScreen.kt` (2: 12, 222),
  `AddDownloadScreen.kt` (4: 15, 360, 366, 752),
  `DownloadDetailsScreen.kt` (6: 14, 326, 338, 348, 357, 367),
  `ChecksumSection.kt` (3: 9, 59, 78). Fix: bump the BOM or use the
  1.6 API (`minimumTouchTargetSize`) — a main-source decision.
- `SettingsScreen.kt:72,83` — `Conflicting import: imported name 'Role'
  is ambiguous`.
- `HomeScreen.kt:268`, `DownloadDetailsScreen.kt:406` — `@Composable
  invocations can only happen from the context of a @Composable function`.
- `BrowserScreen.kt:10,288,291` — `Unresolved reference 'SslError'` (×2)
  + `'onReceivedSslError' overrides nothing`.
- `DownloadService.kt:299` — `None of the following candidates is
  applicable`.

Test-code compile errors found in the same run were fixed in this wave:
`FilesScreenTest`/`FilesViewModelTest`/`HomeScreenTest`/`HomeViewModelTest`
used bare `every { invoke() }` (unresolvable inside mockk's `every`
block — `invoke` is ambiguous there; fixed to `every {
observe.invoke() }` with the mock created in a separate statement) and
`performLongClick` (does not exist in compose-ui-test 1.6; replaced by
`performTouchInput { longClick() }`). Test-code compile status for the
other blocked modules is UNKNOWN — masked by the main-source errors.

### 4.6 Specs not implemented as written (closest variant or device-only)

- **AUD-566** (`downloadAbortsOverListingSize`,
  `downloadAbortsWhenContentLengthExceedsCap`,
  `downloadUsesPrefetchedChecksum`,
  `downloadFallsBackToSidecarWhenExpectedAbsent`):
  `DdmUpdateChecker.download()` opens a real `HttpURLConnection` and
  `requireDdmReleaseUrl` restricts it to
  `https://github.com/PishiKuchulu/DDM/releases/download/…` — no
  injectable transport; reaching real github.com in a unit test is
  unacceptable. Present: pre-flight guard tests + `fetchExpectedSha256`
  prefetched tests.
- **AUD-608** (updater verify paths — real APK pair re-sign):
  `verifySameSigner` needs `PackageManager.getPackageArchiveInfo` on a
  real signed APK plus the installed app's certs; not drivable under
  Robolectric. Closest variant: `verifySameSigner refuses an unreadable
  APK`.
- **RT-09** (two-peer libtorrent test): native `.so` cannot load on the
  JVM; needs device/emulator. Documented in `TorrentEngineTest` header.
- **AUD-554** `inputScreensApplyImePadding`: `imePadding` has no
  semantics surface; covered only by the smoke test (documented in
  `SettingsScreenTest` header).
- **AUD-543** WebViewClient 404/SSL tests: the client is an anonymous
  object inside the screen's `AndroidView` factory — no reachable
  instance; Robolectric's ShadowWebView never calls it. ViewModel-level
  error banner + Retry covered instead.
- **AUD-598** disk-full during chunk write: `ChunkDownloadTask` writes
  via a real `RandomAccessFile`, no injectable stream; true ENOSPC needs
  a size-capped filesystem or device run. The write-failure path is
  covered by `unwritable part file fails instead of completing`.
  (407 proxy auth: OkHttp itself throws `ProtocolException` before the
  task's status mapping runs, so the test pins that — there is no
  proxy-auth error type; at engine level it maps to `NetworkLost`,
  retryable.)
- **AUD-518** docstring: no stale "v1→v5" docstring exists —
  `DatabaseMigrationTest.kt:17` already says v1→v7.
- **Item 5 (C)** AppLock scroll check: manual/device only, no unit test
  possible.

## 5. Test lessons (2026-12-03 wave)

- **NetworkMonitor stub (DownloadEngineTest):** never give the engine a
  relaxed mockk `NetworkMonitor` — its `status` flow completes
  immediately, the engine's `while (isActive) { collect {} }` loop spins
  with no suspension point and OOMs the worker. Stub `status` with a
  never-completing `StateFlow`.
- **Shared DataStore file:** the "vertex_settings" file persists across
  test classes in one JVM run. `CacheLocationProviderTest` wrote CUSTOM
  and `CacheLocationSettingsTest` read it as the "default". Every test
  class that writes cache-location settings now resets it in `@After`
  through the same store it reads. Note: `@After` methods must be block
  bodies returning Unit — `= runBlocking { … }` fails class validation
  ("Method … should be void").
- **ViewModel polling loops + runTest:** a ViewModel whose `init`
  launches an infinite `delay()` loop can never reach idle under
  `runTest` — cancel `viewModelScope` at the end of each `runTest` test
  (`ViewModel.clear()` is internal; `vm.viewModelScope.cancel()` is the
  public path). Applies to `FilesViewModel` and `HomeViewModel`.
- **`every { invoke() }`:** bare `invoke()` inside mockk's `every` block
  does not resolve (operator-function ambiguity). Create the mock in a
  separate statement and write `every { mock.invoke() }`.
- **Compose rules under Robolectric:** `createComposeRule` /
  `createEmptyComposeRule` both need a resolvable `ComponentActivity`
  and fail in unit tests (§4.4). Screen tests that use them are
  device-fragile in this setup; the `files` screen tests are the only
  ones verified to run (slowly) here.
- **SAF stream tests:** mockk-static `DocumentFile` + a
  `CountingInputStream` registered with
  `shadowOf(context.contentResolver).registerInputStream(...)` works
  under Robolectric (`ArchiveExtractorTest`). An unregistered read throws
  the shadow's `UnsupportedOperationException`, not a null — assert the
  failure surfacing, not the exact type.

## 6. Manual test checklist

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

## 7. Test philosophy

The engine's decision logic (planning, retry, limiting, gating, naming) is
pure Kotlin and covered by fast JVM tests; the IO-heavy paths (OkHttp, Room,
MediaStore) are exercised by the manual checklist above. MockWebServer
integration tests cover the 206/416/redirect matrix, the engine end-to-end
paths, and the Room migration paths.

## 8. Theme verification matrix (baseline v1.2.0)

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

## 9. Settings behavior verification (baseline v1.2.0)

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
