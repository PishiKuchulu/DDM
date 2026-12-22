# Phase E.1 — Correction & Re-audit

## Scope
Re-audit of Vertex Download Manager v1.8.0 after the Phase A–E static review.

## Corrections
- Fixed the Kotlin `Regex` string escaping in `MediaManifestDownloader.parseDuration`.
- Corrected DASH `SegmentTimeline` handling for `r=-1`; it now expands to the next explicit timestamp or to a bounded `mediaPresentationDuration`, and rejects unbounded final `r=-1`.
- Corrected DASH timeline timestamp handling when an `S` element has an explicit `t`.
- Fixed Scheduler cross-midnight weekday semantics: the post-midnight portion belongs to the previous selected weekday.
- Made Scheduler rules independently testable through `DownloadScheduleEvaluator`.
- Added deterministic Scheduler tests for cross-midnight and all-day windows.
- Hardened Cookie path matching to respect path-boundary semantics.
- Scoped per-server connection limiting by effective host+port rather than host alone.
- Made ZIP extraction cancellation-aware and prevented `CancellationException` from being converted into a normal extraction failure.
- Added/updated static checks for the corrected areas.

## Verification status
- Source/static re-audit: PASS
- ZIP integrity: PASS
- Gradle build: BLOCKED in this environment because Gradle 8.10.2 is not locally available and `services.gradle.org` is unreachable.
- Device/runtime verification: PENDING

## No false compliance
This report does not claim Build Verified or Runtime Verified. Those require an environment capable of executing the Android build and application.
