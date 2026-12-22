# Phase A — Core Download Expansion

## Implemented
- HLS VOD (`.m3u8`) with master-playlist highest-bandwidth selection, relative URL resolution, concurrent segment download and ordered assembly.
- Static DASH (`.mpd`) with SegmentTemplate/SegmentTimeline or duration-based segmentation and ordered assembly.
- Explicit rejection of live and encrypted/DRM manifests rather than corrupt output.
- Daily scheduler with ISO weekday mask, cross-midnight windows and optional Wi-Fi gate; existing battery/network/storage gates remain authoritative.
- Normalized duplicate URL detection extended to completed downloads.

## Verification boundary
Runtime/build verification must still be performed in an Android-capable environment with Gradle dependencies available.


## Architecture
- Direct HTTP(S) remains on the existing chunk engine.
- HLS/DASH use a dedicated segmented-media pipeline and never pass manifest text through the direct-file range engine.
- Scheduler state is persisted in DataStore, enforced by the engine, and has a WorkManager wake-up path.


## Verification requirements
Phase A follows PFP v5.4.0 No False Compliance: feature completion requires the chain `UI/Input → State → Persistence (if required) → Domain/Business Logic → Actual Subsystem → Runtime Behavior → Verification`. Static presence alone is not an implementation claim.


The scheduler uses WorkManager for process-independent wake-up and the engine performs the authoritative gate continuously while chunks are active. Cross-midnight windows are supported.
