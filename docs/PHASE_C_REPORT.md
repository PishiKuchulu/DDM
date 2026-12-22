# Phase C — Security Hardening

## Scope
- App lock with PIN verifier
- Optional Android biometric unlock
- Proxy credential encryption migration verification
- PFP evidence boundaries

## Security
- PIN is never persisted; only a salted PBKDF2-HMAC-SHA256 verifier is stored.
- 120,000 iterations, 256-bit derived verifier, random 128-bit salt.
- Proxy passwords use Android Keystore-backed AES-256-GCM.
- Legacy plaintext proxy passwords are migrated on datastore initialization; if encryption fails, the legacy plaintext value is removed rather than retained.
- No secret values are logged by the new code.

## Runtime limitation
Build and device runtime verification remain pending because the current execution environment cannot download the configured Gradle distribution. This report does not claim Build Verified or Runtime Verified.
