# Phase B — Auth & Storage

## Implemented
- Secure persistent CookieStore backed by encrypted Android Keystore payloads.
- Netscape `cookies.txt` import and manual `Cookie` header import.
- Cookie matching by domain, path, expiry and Secure flag. Explicit per-download Cookie headers are preserved; otherwise matching imported cookies are injected into Direct/HLS/DASH HTTP requests.
- Automatic ZIP extraction after successful completion, with an explicit setting, Room v3→v4 idempotency marker, safe unique destination folders, SAF and app-private support.
- ZIP Slip/path traversal protection, entry count limit (10,000) and uncompressed output cap (5 GiB).
- Extraction is performed by the download engine before optional auto-removal of completed rows, so it cannot be skipped by the cleanup setting.
- Settings UI exposes ZIP extraction and secure cookie import.

## Scope limits
- Only ZIP extraction is enabled in this phase; RAR/7Z require a separately reviewed maintained library and licensing/security audit.
- Cookie import does not bypass authentication or DRM; it only reuses cookies the user explicitly supplies.

## Verification
- Static source audit completed.
- Gradle build could not be executed because the environment cannot download Gradle 8.10.2 from services.gradle.org.
- Therefore BUILD_VERIFIED and RUNTIME_VERIFIED remain pending per PFP.
