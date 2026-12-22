# Vertex Download Manager — F2-R Source Hardening Report

## Scope

This checkpoint is the direct result of source review and hardening of `v1.10.0-F2-PFP` using PFP v5.4.0 production-compliance principles.

## Findings fixed

1. **TorrentSessionManager API boundary was incomplete.** The wrapper exposed only session start/stop while `TorrentEngine` called download, lookup, enumeration, DHT and removal operations. The wrapper now provides those operations and keeps jlibtorrent behind `core:torrent`.
2. **Native torrent handle cleanup was incomplete.** `TorrentEngine` now removes the native handle on completion, cancellation and exceptional termination before higher-level storage publication.
3. **Magnet links were still rejected by the common URL validator.** Valid BitTorrent v1/v2 magnet URIs are now accepted and malformed magnets without supported `xt` hashes remain rejected.
4. **Magnet links could reach the HTTP probe.** `AddDownloadUseCase` now classifies valid magnets as `TORRENT` and bypasses HTTP probing.
5. **Magnet display names were not propagated.** `dn` is used as the default torrent display/file name when available.
6. **Shared magnet links were not extracted.** The supported-link extractor now recognizes magnet URIs as well as HTTP(S).
7. **Local `.torrent` import was not reachable from the Add screen.** The existing F1 `AddTorrentFoundationUseCase` is now wired to an explicit `.torrent` picker in the Add Download UI; auto-start uses the existing repository/engine path.
8. **Magnet external-intent support was missing.** The Android manifest now accepts `magnet:` VIEW intents.
9. **SAF torrent directory naming still appended `(1)` unnecessarily.** Existing names are preserved unless an actual collision exists.
10. **Android manifest referenced a nonexistent notification/tile drawable.** The reference now points to the existing `ic_stat_download_app` resource.
11. **Mixed-case BitTorrent URN prefixes were not consistently parsed.** `urn:BTIH:` / mixed-case `urn:btmh:` are normalized case-insensitively.

## Verification performed in this environment

- Source tree extracted successfully.
- Static source inspection completed across torrent, downloader, data, storage, Add Download UI, manifest and PFP documentation.
- jlibtorrent `2.0.12.9` API compatibility was checked against the official FrostWire source for `SessionManager` operations used by this project.
- The current environment has `kotlinc` and `javac`, but the Gradle wrapper could not download Gradle `8.10.2` because this execution environment could not resolve `services.gradle.org`.

## PFP classification

- Static changes: `STATIC_VERIFIED`
- Host-side Gradle build/tests: `BLOCKED` by dependency/distribution network availability in this environment
- Physical Android runtime: `BLOCKED` until an Android device/runtime is attached
- Real BitTorrent swarm/DHT/peer execution: `BLOCKED` until Android runtime + network execution is available

No build or runtime result is claimed as passed without execution evidence.
