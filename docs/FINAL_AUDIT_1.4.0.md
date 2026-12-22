# Vertex Download Manager v1.4.0 — Phase A Audit

## Implemented
1. HLS VOD (`.m3u8`) — master variant selection, relative URLs, EXT-X-MAP support, concurrent segment download, retries, ordered assembly; encrypted/DRM and live manifests are rejected.
2. Static DASH (`.mpd`) — SegmentTemplate with SegmentTimeline or duration-based segmentation, initialization segment support, concurrent download and ordered assembly; dynamic/DRM manifests are rejected.
3. Scheduler — persisted daily time window, weekday mask, optional Wi-Fi requirement, WorkManager wake-up, engine enforcement and cross-midnight support.
4. Duplicate URL detection — normalized duplicate lookup now includes completed downloads.

## Data migration
Room schema moved v2 → v3 with additive `download_kind` column and default `DIRECT`.

## UI/UX
The Phase A settings surface uses the existing Vertex design system, semantic Material 3 colors, 48dp+ interaction targets, compact grouping and RTL-compatible strings. This follows the external UI/UX reference's emphasis on composable components, design tokens, accessibility and dark-mode consistency.

## Known boundaries
- Live HLS/DASH is intentionally not supported in Phase A.
- DRM/encrypted media is intentionally rejected.
- DASH support is SegmentTemplate-focused; uncommon MPD constructs are outside Phase A.
- Runtime/build verification is pending.
