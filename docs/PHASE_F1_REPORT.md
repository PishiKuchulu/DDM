# Phase F1 — Torrent Foundation Report

## Status
`IMPLEMENTED — BUILD VERIFICATION PENDING`

## Scope
F1 establishes the torrent foundation only. It does not claim peer downloading, DHT orchestration, tracker execution, seeding, or torrent UI completion.

## Implementation
- New isolated `core:torrent` Gradle module.
- FrostWire jlibtorrent `2.0.12.9` with Android native artifacts for ARM, ARM64, x86 and x86_64.
- `.torrent` metadata parser using `TorrentInfo`.
- Magnet parser/validator supporting BitTorrent v1 `btih` and common v2 `btmh` multihash forms.
- Metadata/file-count/URI/path safety limits.
- One native `TorrentSessionManager` boundary; F1 does not start downloads from UI.
- `DownloadKind.TORRENT` added to the shared transport model.
- `TorrentMetadataEntity` + DAO with Room v4→v5 additive migration.
- Unique indexes for v1/v2 info-hashes to prevent duplicate torrent records at the database boundary.
- Transactional `TorrentRepository` and `AddTorrentFoundationUseCase`.
- Existing `DownloadEngine` explicitly fails `TORRENT` records with a non-retryable unsupported-kind error until F2 is integrated.

## Security controls
- Maximum `.torrent` payload: 16 MiB.
- Maximum files: 100,000.
- Maximum Magnet URI length: 16 KiB.
- Reject absolute, drive-qualified and `..` traversal paths.
- Sanitize persisted display names.
- Duplicate info-hash protection is enforced by unique database indexes and transaction rollback.
- No torrent network download is started by F1.

## PFP compliance boundary
Per PFP v5.4.0, `STATIC_VERIFIED`, `BUILD_VERIFIED`, and `RUNTIME_VERIFIED` remain separate claims. F1 source inspection and unit-level validation do not constitute Android runtime proof. The PFP production gate therefore remains pending until the project is built and the native session is exercised on an Android environment. See the supplied PFP v5.4.0 contract. 

## External dependency evidence
FrostWire documents jlibtorrent as a SWIG Java interface to libtorrent and provides Android native artifacts for the supported ABIs. Release `2.0.12.9` is published under MIT and documents Android compatibility and 16 KB page-size compatibility.

## Next phase
F2: actual torrent execution — tracker/DHT/peer session orchestration, piece verification, pause/resume/cancel, progress, retry and lifecycle integration.
