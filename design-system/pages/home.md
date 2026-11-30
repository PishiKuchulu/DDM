# Home — UX/UI page specification

## Purpose
Operational dashboard for monitoring and controlling downloads with minimal cognitive load.

## Hierarchy
1. Global throughput + network/storage health.
2. Search and status filters.
3. Active/waiting downloads.
4. Queue with explicit ordering and priority.
5. Failed downloads with retry.
6. Recently completed downloads.

## Interaction contract
- Search matches filename/display name and URL.
- Filters are mutually exclusive and visibly selected.
- Pause/resume is a direct action; destructive cancel stays secondary.
- Queue ordering uses explicit up/down controls and long-press drag where supported.
- Priority is visible as text/icon and is not color-only.
- All icon-only controls have content descriptions and 48dp minimum touch targets.

## States
- Loading: preserve page structure and avoid layout jumps.
- Empty: explain the next action with a single primary Add Download action.
- No search results: explain that the current query/filter has no matches and provide clear-search affordance.
- Offline: persistent non-color-only banner; queued downloads remain visible.
- Error: inline error context with Retry.

## Responsive behavior
Compact phones prioritize one-column cards. Larger widths may increase horizontal breathing room but preserve the same hierarchy and touch targets.

## RTL/LTR
Use start/end semantics and AutoMirrored icons. Queue order is logical order, not visual left/right order.
