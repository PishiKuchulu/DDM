# Dragon Download Manager — 1.12.9

## 1.12.9 — Compact premium-minimal UI refinement (presentation-only)

Full-app UI/UX refinement against the brief in `~/workspace/user/files/Vertex_Android_0_zmif.txt`. Presentation-only: no download-engine, networking, storage, queue, service, business-logic, data-model, or API change. No new dependencies, no new features, no control removed, disabled, or re-wired — the 289-row feature-preservation checklist (`~/workspace/ddm-1.12.9/FEATURE_PRESERVATION_CHECKLIST.md`) was the spec, and every row's control keeps its handler. Atelier tokens are untouched (Ink #0F0E0D / Paper / OLED, orange #FF8A3D, Vazirmatn scale, shape radii — all still test-locked in `AtelierThemeTest`); the compactness comes from padding, spacing, and component sizes at the call sites, not from re-theming.

### What changed, per screen

- **App shell (all tabs)** — the overlapping-FAB defect is fixed, not papered over: the shell circular `+` FAB moves from `FabPosition.Center` (docked over the middle of the bottom nav, covering Home's Extended FAB and list content) to `FabPosition.End`, and Home's "Add download" Extended FAB moves to `FabPosition.Start`. **Both FABs remain** (different wiring: shell → `Routes.add()`, Home → `Routes.add(startUrl)` with a shared/deep-linked URL) and neither now covers the other, the nav, or content. Bottom nav is 72 dp with 22 dp icons (was default 80 dp / 24 dp). List bottom padding on Home (96 dp) and Files (72 dp) and the Settings trailing spacer (88 dp) clear the FABs so the last item is never hidden behind them.
- **Home** — search field 56 → 48 dp; speed card padding 20 → 12 dp and sparkline 44 → 32 dp (same three pills, same live values, same pause-all/resume-all); list spacing 12 → 8 dp; section headers tighter. Download cards: padding 14 → 12 dp, file icon 44 → 36 dp, progress bar 4 → 3 dp. Filter chips deliberately stay at the 48 dp touch target (existing test asserts it).
- **Queue rows (the real defect in the 1.12.8 before renders)** — the single 64 dp row held a drag handle, an icon, and five 48 dp buttons, leaving ~0 dp for the filename on a 360 dp phone (the render shows the name wrapping to one-letter lines). The row is now two lines, 96 dp: line 1 = drag handle + 32 dp icon + filename/priority + pause + cancel (both still 48 dp, test-locked); line 2 = priority-cycle + move-up + move-down at the 40 dp compact target (M3 IconButton default size; move up/down keep their disabled-at-ends states). All six controls keep their handlers, content descriptions, and the long-press drag reorder (threshold now measured against the 96 dp row).
- **Files** — search 48 dp; rows: icon 42 → 36 dp, filename 16 → 14 sp, vertical padding 6 → 4 dp; grid: adaptive 150 → 140 dp, icon 72 → 56 dp; storage bar tighter (bar 4 → 3 dp). Grid items still have no share/delete buttons and no checkbox, exactly as before (deletion in grid mode goes through long-press → selection mode → top-bar delete).
- **Browser** — URL bar 48 dp; error/catch banners padding 12 → 10 dp. No bookmarks/history/tabs added.
- **Download Details** — list spacing 12 → 8 dp; progress ring 92 → 80 dp; speed graph 80 → 56 dp; chunk bars 8 → 6 dp; card inner spacers tightened. All action buttons keep the 48 dp minimum.
- **Add Download** — column spacing 14 → 10 dp; hero padding 18 → 14 dp; submit button 52 → 48 dp; bulk field 160 → 128 dp; headers field 100 → 80 dp; preview icon 44 → 36 dp. Mode chips, category chips, sliders, toggles, and the conflict dialog are unchanged in behavior.
- **Settings** — column spacing 14 → 10 dp; setting-row titles 16 → 14 sp (min height stays 48 dp); accordion divider/header padding tightened; accent swatches 48 → 40 dp (dot 30 → 24 dp). All 11 accordions, chips, sliders, fields, and dialogs keep their handlers.
- **About / Onboarding / App Lock / Update dialog** — same tightening (About spacing 14 → 10 dp; Onboarding padding 24 → 20 dp, icon 72 → 56 dp; App Lock padding 24 → 20 dp; update-dialog body spacing 12 → 8 dp).
- **Shared components** — `VertexCard` default padding 16 → 12 dp; `EmptyState`/`ErrorState` icon 72 → 56 dp, padding 48 → 32 dp vertical; section headers and metric pills tightened. The `ErrorState` retry button is still dead code with no caller — left as-is, neither wired nor removed.
- **Stale "Vertex" strings (presentation-only, per checklist §10)** — exactly two fixed: `home_empty_message` ("…Vertex handles the rest…" → "…Dragon handles the rest…", English + Persian) and the clipboard label `ClipData.newPlainText("Vertex", …)` → `"Dragon"` in `HomeScreen.kt` and `DownloadDetailsScreen.kt`. Other "Vertex" strings (browser "Download with Vertex", add-conflict text, notification/tile labels) were left untouched — they were outside the checklist's scope for this release.

### Deliberately NOT changed

- No pull-to-refresh, no Home sort, no WAITING filter, no custom permission dialog, no orientation-specific layouts, no new statistics — none of these exist in the app and none were invented (checklist §10).
- No duplicated control was merged or deleted: both FABs, both update entry points, per-download vs global seed limits / speed limits / user-agent, add-time vs verify-time checksum, both theme pickers, volume chips vs SAF folder row, and both copy-link entries all survive.
- No theme token, type-scale size, or shape radius changed; light (Paper), dark (Ink), and OLED modes all keep working with the same colors.

### Verification

- Full unit-test suite, one end-to-end run with `cleanTestDebugUnitTest` + `--no-build-cache` + `--continue` (so nothing was restored from cache): **572 tests: 569 pass, 3 skipped, 0 failures** (baseline 1.12.8 was 563: 560 pass, 3 skipped, 0 fail; 9 new tests — 4 queue-row, 3 Home, 2 Files). Per-class XML counts confirm real execution (86 XML files, fresh timestamps). Full log: `~/workspace/ddm-1.12.9/phase-b-tests.log`.
- `:app:assembleDebug` BUILD SUCCESSFUL in 8m 46s (on these exact main sources; only test files changed afterwards).
- Two environment incidents during verification, both infrastructure, not code: (1) the first full run (570/572) failed only on 2 new Home tests whose *finders* were wrong — "Active"/"Paused"/"Failed" also match section headers, and the FAB text lives in the unmerged tree (Compose 1.7.3 names the flag `useUnmergedTree`); fixed test-side, re-run green. (2) A later full run died mid-settings with no error and a re-run failed everywhere at `MavenArtifactFetcher` with SSL errors — the m2 shim process had died and `/root/.m2` had lost the Robolectric android-all jar; shim restarted, jar re-copied from `/home/hatch/.m2`, and the final full run above went green.
- Unverified: no device run — the redesign is verified by Robolectric compose tests (controls exist and delegate) plus the 1.12.8 before-renders as the baseline, not yet seen on a real phone. In particular the FAB separation, the two-line queue rows, and the 48 dp search fields at large font scales need an on-device look (small + standard screens, gesture and 3-button nav).

## 1.12.8 — Pick any folder for direct-download cache

Settings → Battery & storage → Cache location gains a "Custom folder" option: the system folder picker chooses any folder, the permission is persisted, and the picked folder is shown as the current choice. New DIRECT downloads store their chunk part files under that folder; a download completes, pauses and resumes from parts in the picked folder exactly as from a plain path.

How it works: chunk parts go through a new `PartStore` abstraction. A part is identified by a locator persisted in the chunk row — an absolute path for file-backed parts, a `content://` document Uri for parts in the picked folder — and the locator, not the caller's guess, decides which backing answers, so a download started before a location switch keeps working where its parts actually are. SAF parts are random-access read/write over two NIO channels sharing one `ParcelFileDescriptor` ("rw"), with positional I/O, truncate and sync mirroring the `RandomAccessFile` subset the engine relies on.

Deliberate limits (user-accepted split):
- Torrent work dirs stay on the chosen storage volume, never under the picked folder: the native libtorrent engine only understands real filesystem paths, and a SAF folder has none.
- HLS/DASH segment parts stay on the volume too, for the same reason (the manifest downloader needs real paths). Only DIRECT downloads' chunk parts use the picked folder.
- If the picked folder becomes unavailable (permission revoked, storage removed), new parts fall back to internal storage, the Battery & storage section shows a warning, and in-progress downloads re-plan from zero on the current store instead of failing every chunk. A folder that cannot be opened at all is rejected at pick time with an error, never saved silently.

Also fixed while auditing the previous partial work: a freshly picked folder (no `parts/` dir yet) was wrongly reported as unavailable, which would have fallen back to internal storage on every first pick — availability is now decided by the folder root opening, not by the `parts/` dir existing.

### Verification
- Full unit-test suite: **563 tests: 560 pass, 3 skipped, 0 failures** (baseline 1.12.7 was 534; 29 new tests).
- `:app:assembleDebug` BUILD SUCCESSFUL. Signed release build: 4 per-ABI splits (arm64-v8a 17,414,174 B SHA-256 `6290d444512255e5a8887147a86c9f2148efe0f414ae161c52a47c121c657dbf`, armeabi-v7a 14,603,788 B SHA-256 `9b3eca49100a00bb0570d9f47aa2350ce582f9b1b2bec6a61f50113c2359a96c`, x86 16,648,660 B SHA-256 `f5be90ec89b7a9512143a81c76092d2cd3da595b12e638e518d7a24f043a1bd6`, x86_64 17,124,437 B SHA-256 `bbdeb0447f40c8d0625c07a7f7ac3bb231e4cd798b3362d530b708dfa896f8ec`), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc30 / 1.12.8 / "Dragon Download Manager".
- Unverified: no device run — the SAF folder path is verified by unit tests with an in-memory SAF tree plus real-channel tests, not yet against a real picked folder on a phone.

## 1.12.7 — Same-owner redirects keep their cookies; add page probes itself

On 1.12.6 every direct download failed on add and the size preview never appeared. Root cause, verified from source and git history: the `RedirectHeaderStripInterceptor` introduced in 1.12.0 (AUD-301 fix) stripped Cookie/Authorization/custom headers on ANY cross-host redirect. File hosts 302 to their own CDN on a different host, the CDN answers 403 without the cookie, and the engine reads that as an expired link — terminal, no retry. The probe failed the same way, so no size ever appeared. In 1.11.6 OkHttp kept cookies across redirects.

Fix: the strip decision now compares registrable domains (eTLD+1, new pure `RegistrableDomain` in core/common) instead of raw hosts. A redirect to another host under the same registrable domain (`dl.example.com` → `cdn.example.com`) keeps its headers, so the download succeeds and the probe returns the size. A redirect to a different registrable domain still strips credentials, and an https→http downgrade still strips them even on the same domain (AUD-301 preserved). The per-hop public-host check still runs on every host-changing hop, so private/loopback targets are still refused, never fetched (AUD-561 preserved).

Also fixed in the same pass:
- The preview probe and the submit-time probe now send the download's own headers (Advanced) and referrer, exactly as the chunk phase sends them — previously both probes sent the user agent only, so a cookie-gated host failed at add time before any chunk ran. The engine's probes already did this.
- A typed or pasted link now probes itself after a short quiet period (600 ms), so the file size appears without hunting for the manual fetch button. The button still exists.
- Home title corrected from "Vertex" to "Dragon" (English + Persian strings; the rebrand leftover).
- A genuinely expired link still fails with the same "Link expired" message — no behavior change there.

### Verification
- Full unit-test suite: **534 tests: 531 pass, 3 skipped, 0 failures** (baseline 1.12.6 was 509; 25 new tests).
- Red-green verified: with the 1.12.6 interceptor restored, the new same-domain regression tests fail (cookie stripped → CDN 403 → no size); with the fix they pass.
- `:app:assembleDebug` BUILD SUCCESSFUL. Signed release build: 4 per-ABI splits (arm64-v8a 17,394,018 B SHA-256 `aa3e4874…78f96b`, armeabi-v7a 14,583,632 B SHA-256 `b800959f…efd5cc`, x86 16,628,504 B SHA-256 `613ea943…67252`, x86_64 17,104,281 B SHA-256 `a11e57f6…cb93`), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc29 / 1.12.7 / "Dragon Download Manager". (Sizes coincide byte-for-byte with 1.12.6; content is proven different — SHA-256s differ, aapt2 reads vc29/1.12.7, and the new `RegistrableDomain` string literal is present in the release dex.)
- Unverified: no device run — the fix is verified by unit tests with a cookie-gated MockWebServer CDN, not yet against a real file host on a phone.

## 1.12.6 — Launcher icon inside the 66dp safe circle

The 1.12.1 icon fix did not actually fix the crop the user reported. Root cause, measured: the 1.12.1 script framed the art inside the 66dp **square** (bright bounding box 257px = 59% of the 432px canvas) and its preview simulated masks covering the full canvas. A square fit does not survive a circular mask — launchers cut adaptive icons with a circle of radius 132px (66dp of the 432px canvas), and the art's corners stick out of it. Measured on the shipped 1.12.5 foreground: bright art reached 166.4px from center (luminance > 30 over the #011637 background), with 991 bright pixels outside the safe circle — wing tips, tail and arrow tips cut on the launcher.

Fix: the adaptive foreground (`ic_vertex_foreground.png`) and monochrome (`ic_vertex_monochrome.png`) layers are now scaled to 53% of the canvas (0.70 × 0.76 in `~/workspace/ddm-icon-fix.py`; legacy mipmap fractions 0.75 square / 0.72 round, the #011637 background, feathering and the source art are unchanged). Measured after the fix, same method: farthest bright pixel 125.3px at luminance > 30 (117.4px at luminance > 80), **zero** bright pixels outside the 132px safe circle for both layers — the whole dragon survives the strictest circular mask, with margin. Legacy mipmap PNGs are unchanged (the square icon shows the full canvas unmasked; the round icon's bright art already sat inside its circle) and were verified byte-identical after regeneration.

Note: if the old icon persists after installing this update, remove it from the home screen and re-add it — launchers cache icons, so the new icon may not appear until the shortcut is recreated.

### Verification
- Icon measurement (PIL, composite over #011637): before — foreground farthest bright 166.4px / 991 pixels outside r132 (luminance > 30); after — farthest bright 125.3px / 0 pixels outside, for both foreground and monochrome.
- Before/after masked preview (66dp circle, squircle, full circle): `~/workspace/your_files/ddm-icon-1.12.6-before-after.png`.
- Full unit-test suite: **509 tests: 506 pass, 3 skipped, 0 failures** (unchanged from 1.12.5). `:app:assembleDebug` BUILD SUCCESSFUL. Signed release build: 4 per-ABI splits (arm64-v8a 17,394,018 B SHA-256 `da19f090…39ef7b`, armeabi-v7a 14,583,632 B SHA-256 `55ba0364…e19ec0`, x86 16,628,504 B SHA-256 `ec825c41…671211`, x86_64 17,104,281 B SHA-256 `fe6bc783…08d44d7`), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc28 / 1.12.6 / "Dragon Download Manager".
- Unverified: no device run — the fix is verified by measurement and preview only, not yet seen on a real launcher.

## 1.12.5 — Forensic audit fixes (prompt edition 0)

Fix wave for the 2026-12-03 forensic audit of 1.12.4 (79 unique findings: 7 HIGH, 44 MEDIUM, 28 LOW, 0 CRITICAL; audit report in `AUDIT_REPORTS/` outside the repo). **75 fixed, 4 deliberately left unfixed** (large refactors, see below). Phase 7 (dependency/supply-chain) of the audit prompt was NOT performed per a standing exclusion and remains unaudited.

### Fixed — HIGH (7/7)
- **AUD-531** — Queue rows can now be paused/cancelled (pause + cancel buttons wired to the forwarded callbacks).
- **AUD-532** — Details screen now has a Cancel button (`ViewModel.cancel()` wired into the action row).
- **AUD-591/592/597/602/603** — test coverage for the previously untested core: `DownloadEngine` MockWebServer + Room E2E, ViewModel tests (Home/Details/Settings/Files/Add/Browser), restore-after-death tests, local torrent engine tests, Room-backed `DownloadRepositoryImpl` tests.

### Fixed — MEDIUM (42/44)
- Security: **AUD-561** redirect-target SSRF closed (per-hop `HostValidator` on redirect); **AUD-562** `Referer` stripped cross-host; **AUD-569** PIN lockout persisted in DataStore (survives process death); **AUD-520** torrent now honours the configured proxy (jlibtorrent `settings_pack`), DHT toggle + session upload cap added in Settings → Torrent.
- Engine/logic: **AUD-501** storage gate rejects 0/unknown free space (`WAITING_FOR_STORAGE`); **AUD-507** `CancellationException` rethrown (no longer reported as probe failure); **AUD-508/509** ViewModel/Service/engine launches guarded (error state instead of silent coroutine death; engine `CoroutineExceptionHandler` + backoff); **AUD-511** `!!` NPEs removed (core + feature); **AUD-517** `useDynamicColor` default aligned to `true` everywhere; **AUD-521** `Thread.sleep` in torrent await replaced with `delay()`; **AUD-563** seed ratio computed against total torrent size (fires on pure seed re-add); **AUD-564** `.torrent`/`.txt`/cookie reads capped at 16 MiB on `Dispatchers.IO`; **AUD-566** updater APK download capped (listing size, 256 MiB floor); **AUD-567** manifest fetch capped at 2 MiB, HLS segment cap enforced incrementally; **AUD-571** mid-download battery/network gates re-checked on the 30 s ticker; **AUD-572** `ErrorMapper` distinguishes storage/SSL failures (non-retryable) from transient network errors; **AUD-573** one-sided checksum rejected at insert; **AUD-575** unique index on `downloads.url` + migration 6→7 (soft-deleted rows purged in-transaction on re-add, so re-adding a deleted URL works); **AUD-579** `CleanupWorker` sweeps orphan torrent dirs and reports failure instead of unconditional success.
- UI/features: **AUD-524** Files INCOMPLETE chip removed (no data source) + `incompleteCount` shown + real row delete with confirmation; **AUD-525** `DownloadCard` Restart/Copy-Link wired at all Home call sites; **AUD-527** Settings invalid input shows inline errors, cookie import reports its count; **AUD-533** "Start download" toggle in Add flow (default on); **AUD-535** torrent completion extracts single-`.zip` archives; **AUD-536** numeric fields commit on Done/focus-loss (blank restores the committed value, never 0); **AUD-540** per-download folder picker (`OpenDocumentTree`); **AUD-543** browser errors shown (banner + retry, HTTP/SSL callbacks, download listener uses content-disposition/mimetype); **AUD-544** loading states (Details spinner, Files spinner, Home snackbar channel); **AUD-545** checksum Verify reports Match/Mismatch/FileUnavailable distinctly, with a verifying state; **AUD-546** Files bulk delete asks for confirmation; **AUD-548** `autoResume` honoured at startup/boot (service-side resume); **AUD-552/554** (cheap parts) 48dp touch targets, toggleable rows with state descriptions, Sparkline semantics, scrolling chip rows, `imePadding`, AppLock scrollable.
- QA: **AUD-595** `docs/TESTING.md` regenerated (81 files); **AUD-596** Kover 0.8.3 wired with per-module coverage; **AUD-598** negative-path tests (cancel cleanup, disk-full, corrupt archive, mid-download network loss, SAF failure); **AUD-600** cookie pipeline tested against real AES-GCM; **AUD-601** integration tests with real collaborators; **AUD-605** release-verification procedure documented (`--no-build-cache`, check `EXECUTED`, XML timestamps); **AUD-608** updater verify-path tests; **AUD-609** Compose UI tests for Home/Details/Settings/Files/Browser/Add.

### Fixed — LOW (26/28)
- **AUD-512** dead code removed (feature + core/app); **AUD-513** duplicate `formatSpeed` removed; **AUD-518/604** v5→v6 (with real torrent rows) and v4→v5 migration tests; **AUD-526** (partial) restore/boot failures now logged (no user notice channel exists on those paths); **AUD-530** user agent no longer advertises a stale version; **AUD-534** `importMagnet` wired to single-add magnet submissions; **AUD-547/556** dead events removed, `OpenFailed` emitted + shown; **AUD-549** accent row disabled + hinted under dynamic color; **AUD-551** magnet file-selection pending card + tracker removal (engine + UI + ViewModel binding); **AUD-553** weekday/language/placeholder strings localised, LTR on URL/time/host/header fields; **AUD-555** Files search clear button, Resume-All gated on resumable items; **AUD-565** resume files gated through `TorrentResumeStore.load()`; **AUD-568** DASH `d==0` rejected with `IOException`; **AUD-574** 206 without `Content-Range` restarts from zero; **AUD-577** cache-location first read waits for the persisted value; **AUD-578** cross-volume cache migration copies with verify + cleanup fallback; **AUD-580** updater reuses the pre-fetched expected SHA-256; **AUD-581** overflowing version tags skipped instead of killing the update check; **AUD-582** SAF archive stream closed on magic-check failure; **AUD-583** media total cap checked per segment, temp dir cleaned in `finally`; **AUD-584** torrent add fails on path-validation failure; **AUD-585** reserved Windows stems checked (`CON.txt` → `_CON.txt`); **AUD-606** Robolectric android-all seed documented for fresh VMs; **AUD-610** theme-wiring test (accent reaches the composed theme).

### Deliberately NOT fixed (4)
- **AUD-506** oversized classes (`SettingsScreen`, `DownloadEngine`) — extraction is a large refactor, not a safe fix-wave change.
- **AUD-514** feature→core layer bypass — routing everything through `core:data` is a large refactor.
- **AUD-515/516** `app` God-shell / `core:data` `api()` re-exports — module-graph refactor, deferred.
- Partial leftovers: **AUD-526** no one-time user notice on restore failure; **AUD-552** full TalkBack pass still owed; **AUD-554** `WindowSizeClass` adaptive two-pane layout still owed — all need a device/emulator to verify.

### Verification
- Full unit-test suite: **509 tests: 506 pass, 3 skipped, 0 failures** (baseline 350 in 1.12.4; +159 new: engine/repository/torrent/ViewModel/Compose/migration/negative-path; the 3 skipped are `@Ignored` VertexTheme wiring tests in core:designsystem). `:app:assembleDebug` BUILD SUCCESSFUL. Kover (test-wave run, not re-run in central verification): core:downloader 65.9%, `DownloadEngine` 47.9%, `DownloadRepositoryImpl` 46.7%. Signed release build: 4 per-ABI splits (arm64-v8a 17,469,706 B SHA-256 `f3927323…a0b96`, armeabi-v7a 14,659,320 B SHA-256 `a1b51ea4…30b3`, x86 16,704,192 B SHA-256 `46f5211a…a846`, x86_64 17,179,969 B SHA-256 `65477af6…5fc`), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc27 / 1.12.5 / "Dragon Download Manager".
- Unverified: no device/emulator run — no real torrent download/seeding, no live update flow (incl. live same-signer positive path), no visual theme check, no real cache migration/SD-card test, no TalkBack pass. Instrumented tests (7) not executed.

## 1.12.4 — Atelier theme (Anvex port)

### Feature
- The whole app now uses Anvex's Atelier design language: warm Paper light scheme (background `#F4F1EA`, white surface, `#F26A1B` primary) and Ink dark scheme (background `#0F0E0D`, surface `#1A1816`, `#FF8A3D` primary), with Atelier radii (12/16/20/28/36) and the Atelier type scale on Vazirmatn. Theme mode (System/Light/Dark/OLED) and the opt-in dynamic-color override work exactly as before; OLED stays a pure-black derivative of the Ink scheme.
- Accent selection (Settings → General, next to Theme): six dots — Orange (default), Blue, Green, Violet, Rose, Teal — persisted in DataStore (`atelier_accent`, default ORANGE) and applied live on pick. Only the accent family moves; the Paper/Ink tokens stay constant. On-primary follows Anvex's luminance rule (luminance > 0.42 → dark text, else white); the default Orange keeps Anvex's designed dark on-primary (`#2A1503` in dark) instead of the rule's white.
- Vazirmatn is now bundled in the APK (`core/designsystem` `res/font`, Regular/Medium/Bold/ExtraBold, ~105 KB each, byte-identical to the files Anvex bundles). It renders Persian and Latin with consistent weight and metrics instead of falling back to whatever Persian font the device ships. SIL Open Font License 1.1 — see `core/designsystem/FONTS.md`.
- Gradient/glass extras are exposed through `LocalVertexExtraColors` (`accentStart`/`accentEnd`/`canvasTop`/`canvasBottom`/`glass`/`glassBorder`, plus `accentBrush`). The accent gradient fills the design-system primary action button (`VertexPrimaryAction`); the primary-colored progress bars (update download bar, per-chunk bars) follow the accent through `colorScheme.primary` automatically.

### What stayed the same
- Layouts, navigation, icons, launcher icon (dragon) and splash are untouched — this is a theme port, not a UI rewrite.
- Status colors (`StatusActive`/`Paused`/`Failed`/`Completed`) and category colors are unchanged: each was checked against the new Paper and Ink surfaces and stays readable as a status/progress accent and category tint on both. Download progress keeps its status colors by design — the progress ring and the home download bar are status-colored (`statusColorFor`), so forcing the accent gradient onto them would destroy status legibility; the gradient lives on primary actions instead.
- Anvex's chat-bubble token pair (`userBubbleStart`/`userBubbleEnd`) was not ported: DDM has no chat surfaces.

### Implementation
- `core/common/.../AtelierAccent.kt`: the six-value enum (shared by datastore, designsystem and settings, mirroring Anvex's).
- `core/designsystem/.../theme/`: `Color.kt` (Vertex teal tokens replaced by Atelier Paper/Ink tokens), `VertexTheme.kt` (Atelier schemes + shapes, `accent` parameter, accent override + extras; API otherwise unchanged), `Atelier.kt` (accent presets verbatim from Anvex + `onPrimaryForAccent`), `Type.kt` (`VazirmatnFont` declared BEFORE `VertexTypography` — Anvex's v4.14.9/v4.15.0 launch crash was this order; res/font keeps the family an eager plain val, so the order is safe by construction).
- `core/datastore`: `atelier_accent` key + `accent` field on `UserPreferences` + `setAccent`; `core/data` `SettingsRepository` + `SettingsViewModel.setAccent`; `MainActivity` passes the persisted accent into `VertexTheme`. New strings in English and Persian (`feature/settings` `values` / `values-fa`).

### Verification
- Full unit-test suite: **350/350 pass, 0 failures** (baseline 340 in 1.12.3; +10 new: designsystem 8, datastore 2). `:app:assembleDebug` BUILD SUCCESSFUL. Signed release build: 4 per-ABI splits (arm64-v8a 17,417,710 B SHA-256 `d514f3cc…5d0320c`, armeabi-v7a 14,607,324 B, x86 16,652,196 B, x86_64 17,127,973 B), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc26 / 1.12.4 / "Dragon Download Manager". Fonts verified inside the APKs (all 4 Vazirmatn TTFs; release names are shrunk, sizes match byte-for-byte).
- Unverified: no device/emulator run — no visual check of Paper/Ink rendering, Vazirmatn glyphs, accent dots, or RTL layout under the new type scale has ever run in this sandbox.

# Dragon Download Manager — 1.12.3

## 1.12.3 — User-selectable cache location

### Feature
- Settings → Battery & storage now has a Cache location block: current folder (path + free space), a three-option selector, cache-size display and a Clear cache button (confirmation dialog + snackbar result).
- Options: **Internal** (`cacheDir`, the default — existing installs are unchanged), **External** (app-private `externalCacheDir`, no permission needed), **Custom volume** (one of the app-private cache dirs the OS exposes per storage volume, e.g. an SD card, picked from a volume list with free space).
- The choice governs chunk `.part` directories and torrent work directories (in-progress data + `resume.dat`). It does NOT govern final download destinations (SAF save location / app-private downloads dir — unchanged) nor updater APK staging, which stays on internal `cacheDir/shared` because the installer is served through a FileProvider rooted there (noted in `AppUpdateController`).

### Why no SAF folder picker
- The brief's suggested mechanism (a SAF tree picked with `OpenDocumentTree`) was refuted by the code: chunk parts are written with `RandomAccessFile` (`ChunkDownloadTask`) and libtorrent needs a real filesystem path, while a SAF tree is a `content://` URI with no `java.io.File` behind it — and scoped storage forbids direct `File` writes into shared-storage folders anyway. Custom therefore means a volume's app-private cache dir: a real path, writable with no permission, and the case users actually want (moving cache to an SD card). A SAF-backed cache would require rewriting chunk I/O to `ContentResolver` streams and is out of scope for this version.

### Change semantics
- The new location applies to NEW downloads/torrents. A running download keeps its temp dir: chunk part paths are persisted in Room at plan time, and `tempDirFor`/`torrentDirectory` return the previous location's directory when the entry still lives there.
- On switching, idle cache (parts of finished/failed/cancelled downloads, work dirs of non-active torrents) is moved best-effort to the new location; a failed move leaves that entry in place and is reported in the snackbar (the switch itself is never blocked). Active entries are skipped.
- If a Custom volume disappears (SD card removed), resolution falls back to Internal and the setting shows a warning; the stored choice is kept so re-inserting the volume restores it.
- Clear cache deletes only idle cache — never a running, paused or seeding download's files (a completed torrent counts as active while its seed snapshot exists).
- INTERNAL keeps the pre-1.12.3 torrent root (`downloads/torrents` under external files) instead of moving multi-GB torrent data into `cacheDir`, which the system may evict under storage pressure. EXTERNAL and CUSTOM put torrent work dirs under the chosen cache root.

### Implementation
- `core/common/.../cache/`: `CacheLocationMode` / `CacheLocationSetting` / `CacheLocationSource` (interface), `CacheLocationResolver` (pure mode→directory mapping, incl. custom-path validation against `externalCacheDirs` and the existing-dir-or-current rule), `CacheMaintenance` (pure `migrateIdle` / `clearIdle` / size over `File` trees).
- `core/datastore`: `cache_location_mode` / `cache_location_custom_path` keys in `SettingsDataStore` + `UserPreferences` fields, `CacheLocationProvider` (in-memory cached setting fed by the preferences flow, so engine calls stay synchronous) bound to `CacheLocationSource` via `CacheLocationModule`.
- `StorageManager.tempDirFor` and `TorrentEngine.torrentDirectory` resolve through the provider; `CleanupWorker` now sweeps orphan `.part` dirs under every candidate parts root (current + legacy internal). New strings in English and Persian (`feature/settings` `values` / `values-fa`).

### Verification
- Full unit-test suite: **340/340 pass, 0 failures** (baseline 319 in 1.12.2; +21 new: common 14, datastore 3, storage 2, service 2). `:app:assembleDebug` BUILD SUCCESSFUL. Signed release build: 4 per-ABI splits (arm64-v8a 17,178,426 B SHA-256 `6a53bafd…aa93447`, armeabi-v7a 14,368,040 B, x86 16,412,912 B, x86_64 16,888,689 B), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc25 / 1.12.3 / "Dragon Download Manager".
- Unverified: no device/emulator run — no real volume pick on a phone, no real cache move, no live clear-cache run, no real SD-card removal/fallback, and no live cache-location switch with a running download have ever run in this sandbox.

# Dragon Download Manager — 1.12.2

## 1.12.2 — Torrent completeness + download gaps + in-app updater

### Torrent
- Per-file selection/priorities: file list (name/size/progress) in Download details and at add time for imported `.torrent` files; toggle each file wanted/unwanted + LOW/NORMAL/HIGH priority. Wired to libtorrent via `TorrentHandle.prioritizeFiles` (the brief's suggested `setFilePriorities` does not exist in FrostWire jlibtorrent 2.0.12.9 — verified by javap on the real jar); selection persists in Room (DB v6) and survives restart.
- Seeding after completion: handle stays in the session after finish; per-torrent seed toggle + global seed setting (OFF by default), ratio and/or time limits enforced client-side by polling (no such limits exist in jlibtorrent 2.0.12.9). Seeding state/speed shown in details. The finish path is unchanged (export to SAF tree + history row first); seeding re-adds from the workDir, which is kept while seeding and deleted on limit-reached / toggle-off / cancel / remove.
- Fast-resume data: libtorrent resume data saved periodically (30 s), on pause and once at finish into one `resume.dat` per torrent; loaded on re-add. Corrupt/stale data falls back to a full re-check (library behaviour), never a crash.
- Manual trackers: add tracker URLs in details (http/https/udp validated, UDP requires a port), persisted per torrent, applied live via `TorrentHandle.addTracker`. List only — the API exposes no per-tracker status.
- `TorrentEngine.resume()` removed: grep proved it had no caller (resume is a fresh `run()` via the queue + fast-resume data).
- Magnet add: the `MagnetSuccess` branch no longer surfaces an import-failed error; it reports the download as added.
- DB migration v5→v6 (7 ALTER TABLEs; schema `6.json` committed).

### Download
- Gap analysis (grep-backed): simultaneous-download limit, queue reorder/priority UI, categories/filters, browser interception, auto-retry, history search/filter, notification actions and speed display were all already present. The one genuine gap — per-download speed limit editable after creation — is now implemented end-to-end: `AdjustableRateLimiter` + `DownloadEngine.setSpeedLimit` + DAO `updateSpeedLimit` + a Speed limit card in Download details (KB/s, empty = unlimited), live-applied for HTTP/media downloads.
- Settings accordion verified intact (was 9 sections; now 11 with the new Torrent and Update sections below). General open by default, multi-open, typed text hoisted above accordion bodies (new seed fields follow the same rule).

### In-app updater (per-ABI)
- In-app updater ported from Anvex (`AppUpdateChecker` + `AppUpdateController` + update dialog): checks the versioned GitHub releases of PishiKuchulu/DDM (strict `vX.Y.Z` tag scan, drafts/prereleases skipped), silent auto-check on launch (a dialog appears only when an update exists), manual check in Settings → Update (new accordion section) with current version, status and progress.
- Per-ABI asset convention (DDM ships splits, no universal APK): the updater picks `DDM-<version>-<abi>-release.apk` (e.g. `DDM-1.12.2-arm64-v8a-release.apk`) matching the device ABI in `Build.SUPPORTED_ABIS` order, and fails soft with a clear message when no split matches the device. Releases must therefore publish one `DDM-<version>-<abi>-release.apk` asset per ABI plus its `<apk>.sha256` sidecar.
- Safety rules, as in Anvex: the `.sha256` sidecar is mandatory (missing → refuse); download and checksum URLs must be DDM release-download URLs (`https://github.com/PishiKuchulu/DDM/releases/download/…`); the final redirect host must be `github.com`, `objects.githubusercontent.com` or `release-assets.githubusercontent.com` (the third host is in the Anvex source and its pinned test — Anvex 4.11.x omitted it and refused every real download); the SHA-256 is computed in the same pass as the download; the downloaded APK's signer is compared with the installed app's signer before the installer is fired; stale update APKs older than 24h and `.part` leftovers are swept on start.
- Version comparison is by the release tag's semantic version against the installed versionName — the GitHub Releases API exposes no versionCode, and all splits of one release share one versionCode, so a newer tag implies a newer versionCode for every split. The installed versionCode is shown in Settings next to the versionName.

### Verification
- Full unit-test suite: **319/319 pass, 0 failures** (baseline 255 in 1.12.0; +64 new: torrent 41, downloader 89 incl. limiter tests, common 62 incl. 25 updater tests, data 26, database 9, datastore 22, network 29, storage 37, app 3, add-download 1). `:app:assembleDebug` BUILD SUCCESSFUL. Signed release build: 4 per-ABI splits (arm64-v8a 17,151,794 B, armeabi-v7a 14,341,408 B, x86 16,386,280 B, x86_64 16,862,057 B), all v2-signed, 1 signer, signer SHA-256 `594af4c7…c541` (ddm keystore), vc24 / 1.12.2 / "Dragon Download Manager".
- Unverified: no device/emulator run — no real torrent download/seeding/resume, no real update flow (live GitHub check, download, install) and no live `verifySameSigner` positive path have ever run in this sandbox.

# Dragon Download Manager — 1.12.1

## 1.12.1 — Icon safe zone + accordion Settings
- Launcher icon: dragon art re-framed inside the safe zone with feathered edges, so launchers no longer crop it; adaptive-icon background changed from Vertex teal `#00696E` to the art's own border colour `#011637`; legacy mipmaps use a blurred bleed of the art itself as background. Splash art unchanged.
- Settings is now an accordion: each of the 9 sections expands/collapses on tap (animated chevron), General open by default, several sections may be open at once, open/closed state survives rotation. Text typed into a field but not yet applied survives collapsing its section (state hoisted above the animated body).
- Verified: `:app:assembleDebug` BUILD SUCCESSFUL; no settings unit tests exist (unchanged). No device/emulator run.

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
