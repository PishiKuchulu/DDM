# Privacy Policy — Vertex Download Manager

_Last updated: 2026-08-27 (template — replace with your contact/legal details before publishing.)_

## Summary

Vertex Download Manager works **entirely on your device**. It does not
collect, transmit or sell your personal data. There are no accounts, no ads
and no third-party trackers.

## What the app stores (on-device only)

- **Download records** — URL, file name, size, status and dates, kept in a
  local Room database. Clearing history in Settings removes them.
- **Settings** — your preferences (theme, limits, folder choice), stored with
  DataStore on-device.
- **Downloaded files** — saved where you choose (app folder or a folder you
  pick via the system picker).

## What the app never does

- No background clipboard reading. Clipboard links are suggested only while
  the app is open and only if you enabled the setting; nothing leaves the device.
- No `MANAGE_EXTERNAL_STORAGE` permission, no full file access.
- No location, contacts, SMS or any sensitive permission.
- No uploading of your files anywhere. All network traffic is the actual
  download you requested plus its metadata requests (HEAD/range probes).

## Optional, off-by-default features

- **Anonymous analytics** and **crash reporting** exist as settings switches
  but no provider is wired in this template. If you add one, keep collection
  minimal, documented here, and honor the user's opt-in.

## Permissions justification

| Permission | Why |
|---|---|
| `INTERNET` | Download your files |
| `ACCESS_NETWORK_STATE` | Pause/resume on network changes per your policy |
| `FOREGROUND_SERVICE` + `_DATA_SYNC` | Keep active downloads alive with a visible notification |
| `POST_NOTIFICATIONS` | Progress, completion and failure notifications (Android 13+) |
| `RECEIVE_BOOT_COMPLETED` | Mark interrupted downloads as paused after reboot |

## Legal & compliance

Vertex downloads only **direct file links**. It does not circumvent DRM,
bypass paywalls or authentication, or facilitate copyright infringement. Users
are responsible for having the right to download the content they request.

## Data safety form (suggested entries)

- Data collected: None
- Data shared: None
- Data encrypted in transit: Not applicable (no data leaves the device)
- Deletion: Clear history in Settings; uninstall removes everything

## Contact

Replace with your support email before release.
