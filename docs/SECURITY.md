# Security Notes

## Proxy credentials

Proxy passwords are sensitive local credentials. They are stored in Android DataStore only as ciphertext produced by `EncryptedSecretStore`. The encryption key is generated and retained by Android Keystore under the non-exportable alias `vertex.proxy.credentials.v1`. AES/GCM/NoPadding is used with a fresh 96-bit IV per encryption and a 128-bit authentication tag.

The key is deliberately not gated by user authentication because downloads can continue in the foreground service without user interaction. This protects the credential at rest while preserving the product's background-download contract.

### Migration

Older builds may contain `proxy_password` as plaintext. On `SettingsDataStore` initialization, a one-time migration detects the legacy format and rewrites it as `enc:v1:` ciphertext. If secure encryption cannot be established, the old plaintext value is deleted rather than retained.

### Backup / restore

The encrypted DataStore value may be copied by Android backup, but the Android Keystore key is non-exportable and is not recoverable as plaintext. After a restore boundary where the key is unavailable, the credential resolves to unavailable and must be entered again. This is fail-closed.

## UI/UX governance

The durable product contract is the human-readable `design-system/` documentation. PFP-derived principles are applied to implementation and review: tokenized visual properties, accessible touch targets, explicit async states, semantic status communication, RTL safety, and no security-sensitive information hidden behind color alone.

The upstream UI/UX Pro Max skill is used as design intelligence, not bundled as runtime application code.
