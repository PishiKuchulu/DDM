# F2-R Source Hardening — Post-audit product behavior update

## User-facing corrections
- Opening Vertex no longer resumes queued/interrupted downloads automatically.
- Adding a URL or importing a torrent creates a paused/queued task; network activity requires an explicit Resume/Start action.
- The Add Download UI no longer asks for a destination folder on every task.
- Default download destination is configured once in Settings → General → Default save folder.
- Per-task storage is still supported at the data layer for future/advanced flows, but the primary UI uses the global default.
- The built-in browser no longer opens a hard-coded third-party homepage.
- Home screen now exposes a persistent Add Download FAB.
- Add Download screen received a clearer hero/destination presentation and queue-first CTA.

## Verification policy
Build was intentionally not executed in this source-completion pass.
