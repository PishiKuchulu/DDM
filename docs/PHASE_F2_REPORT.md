# Phase F2 — BitTorrent Download Engine

## Scope
F2 activates the F1 torrent foundation using FrostWire jlibtorrent 2.0.12.9. The native library owns tracker discovery, DHT, peer connections, piece selection, integrity verification and torrent storage. Vertex owns lifecycle, queue gating, persistence, progress and publication to the configured storage target.

## Implemented
- One application-scoped libtorrent SessionManager.
- `.torrent` and Magnet execution paths.
- DHT startup for public torrents; libtorrent private-torrent semantics remain authoritative for private metadata.
- Tracker/peer discovery through libtorrent.
- Piece-level integrity verification through libtorrent.
- Pause/resume/cancel controls.
- Per-torrent download-rate limiting.
- Live progress: bytes, speed and peer count.
- Completion detection based on libtorrent's finished state.
- Scoped-storage bridge: native filesystem work directory followed by publication to app-private storage or a user-selected SAF tree.
- Explicit duplicate protection remains in the F1 repository via info-hash uniqueness.

## Explicit non-goals
- File selection/priority UI: F3/F4.
- Seeding policy/ratio controls: F4.
- Full crash/process-death resume-data persistence: F4/F5.
- Torrent search, RSS, remote-control APIs: out of scope.

## Verification level
Static integration is implemented. Full Android runtime verification requires a device/emulator with working native ABI execution and network access. No claim of production readiness is made by this phase alone.
