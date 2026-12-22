# Vertex Download Manager — UI/UX Pro Max Design System

**Status:** approved implementation baseline — production hardening
**Provider:** UI/UX Pro Max
**Stack:** Android / Kotlin / Jetpack Compose / Material 3
**Direction:** bidirectional (LTR + RTL)

## Visual direction
Vertex is a utility product: information density is intentional, actions are obvious, and visual decoration never competes with download state. The visual language uses a cool teal accent, quiet neutral surfaces, restrained elevation, and compact status metadata. No gradients, glassmorphism, decorative blobs, or color-only status communication.

## Tokens
- Spacing: 4 / 8 / 12 / 16 / 20 / 24 / 32dp.
- Touch target: minimum 48dp.
- Shapes: 8 / 12 / 16 / 20 / 28dp.
- Primary: semantic teal; secondary: muted blue-teal; error: semantic red.
- Dark: near-black surfaces; OLED: true black background with 5–10% elevated surfaces.
- Typography: Android system font for multilingual fidelity; explicit hierarchy from label → body → title → headline.
- Icons: Material Icons / AutoMirrored icons; no emoji icons.
- Motion: short, purposeful transitions; Reduce Motion disables non-essential animation.

## Components
`VertexCard`, `VertexSectionHeader`, `VertexMetricPill`, `VertexPrimaryAction`, `DownloadCard`, `ProgressRing`, `EmptyState`, `ErrorState`, `CategoryFilterChips`, `SearchField`, `StatusFilterChips`, and the root NavigationBar are the shared vocabulary. Components consume Material/Vertex tokens instead of feature-specific colors.

## Queue-first UX
The Home screen is the operational cockpit: global speed/status first, then searchable downloads and explicit status filters. Search matches display name and URL. Filtering never mutates queue order or download state. Primary actions remain visible on each card; destructive actions stay behind a secondary menu or confirmation.

## State contract
Every async surface must expose loading, empty, error/offline, disabled and success states where applicable. Download status is communicated by label + icon + semantic color, never by color alone.

## Accessibility
Minimum 48dp interactive targets, content descriptions for icon-only controls, TalkBack-readable state labels, visible selection state, RTL-safe start/end layout, and readable contrast. Large text must reflow without clipping.

## Performance
Lazy lists for unbounded collections, stable keys, no per-frame allocations in download cards, and no expensive blur/shadow effects.

## Governance
The design system is a human-maintained source of truth. Generated inventories, schema snapshots, and validator JSON are not runtime dependencies and are excluded from release source packages.

Implementation review follows PFP principles: every important state is explicit, interactive targets are at least 48dp, visual properties are tokenized, accessibility is considered alongside layout, and security/privacy states are never communicated by color alone.
