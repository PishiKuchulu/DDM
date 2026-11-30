# Vertex Download Manager v1.11.6 — Security Hardening

## Scope
This pass addresses the security findings raised during the pre-build deep audit.

### 1. Legacy HTTP support
Vertex explicitly supports direct `http://` download sources. Android cleartext networking is enabled through a dedicated Network Security Config. The Add Download screen warns users whenever the submitted URL uses HTTP.

HTTPS remains the preferred transport. No TLS bypass or certificate-trust override was added.

### 2. App Lock PIN
- New PINs require 6–12 digits.
- PBKDF2-HMAC-SHA256 remains the verifier derivation function with a random 128-bit salt and 256-bit derived value.
- PIN salt + verifier are stored as one AES-256-GCM encrypted record.
- The encryption key is a dedicated non-exportable Android Keystore key: `vertex.app_lock.credentials.v1`.
- Existing legacy salt/verifier DataStore entries are migrated once and removed after successful encryption.
- If the Keystore key is unavailable after an uninstall/restore boundary, the encrypted credential cannot be decrypted and no plaintext fallback is used.

### 3. Backup / device transfer
Vertex uses a privacy-first backup policy. Database, app-private files/settings, shared preferences and external storage are excluded from both cloud backup and device transfer. This prevents download history, URLs, cookie payloads, app-lock material and proxy configuration from being copied by Android backup mechanisms.

## Verification status
- XML parsing: PASS
- Static old-brand scan: PASS
- Secret/credential fallback review: PASS
- Gradle build: PENDING
- Instrumented tests: PENDING
- Device/emulator runtime: PENDING
