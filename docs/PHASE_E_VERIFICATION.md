# Vertex Download Manager — Phase E Verification & Production Hardening

## Scope

Phase E is the verification and hardening gate following Phases A–D. It does not add a new user-facing feature. It verifies the integration paths already implemented and closes issues that can be proven statically without an Android runtime.

## Hardening completed

- PIN verification now uses constant-time byte comparison (`MessageDigest.isEqual`) after PBKDF2 derivation.
- Persian widget strings are localized instead of falling back to English text in the `values-fa` resource set.
- Proxy credential writes remain encrypted through `EncryptedSecretStore`; the raw DataStore key is not used as a plaintext write path.
- Generated inspection artifacts remain outside the application source tree.
- Existing ZIP extraction path-traversal and decompression-size guards remain enforced.

## Compliance matrix

| Area | Static | Build | Runtime | Status |
|---|---|---|---|---|
| Security / secrets | PASS | PENDING | PENDING | Static verified |
| PIN storage & verification | PASS | PENDING | PENDING | Static verified |
| Proxy secret encryption | PASS | PENDING | PENDING | Static verified |
| Cookie encrypted persistence | PASS | PENDING | PENDING | Static verified |
| Archive path traversal | PASS | PENDING | PENDING | Static verified |
| HLS/DASH implementation | PASS | PENDING | PENDING | Static verified |
| Scheduler wiring | PASS | PENDING | PENDING | Static verified |
| Duplicate detection | PASS | PENDING | PENDING | Static verified |
| AppWidget privacy boundary | PASS | PENDING | PENDING | Static verified |
| UI theme system | PASS | PENDING | PENDING | Static verified |
| Localization | PASS | PENDING | PENDING | Static verified |

## Required device verification

The following remain mandatory before `PRODUCTION READY` can be declared:

1. Clean debug and release builds.
2. Unit/instrumentation test execution on the target Android SDK.
3. Light/Dark/OLED runtime verification and persistence across restart.
4. HLS and DASH end-to-end download tests using non-DRM test manifests.
5. Scheduler tests including cross-midnight windows and Wi-Fi restrictions.
6. Cookie-authenticated download test with an intentionally private test endpoint.
7. App Lock PIN/Biometric flows on a physical device or emulator.
8. Widget refresh, pause/resume action, and locked-state privacy verification.
9. ZIP extraction tests for normal archives, traversal payloads, large-entry limits, and cancellation/error handling.
10. Duplicate URL tests for active and completed downloads.

## Environment limitation

The available sandbox cannot obtain Gradle 8.10.2 from `services.gradle.org`, so Build and Runtime gates are intentionally marked **PENDING** rather than inferred from static inspection.
