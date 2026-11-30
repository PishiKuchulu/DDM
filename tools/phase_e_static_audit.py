from pathlib import Path
import sys

root = Path(__file__).resolve().parents[1]
errors=[]
for bad in ["PFP_UIUX_INTEGRATION.json", "PFP_UIUX_INTEGRATION_SCHEMA.json", "project_inventory.json"]:
    if any(p.name == bad for p in root.rglob(bad) if ".git" not in p.parts):
        errors.append(f"forbidden production artifact present: {bad}")

settings = root/'core/datastore/src/main/kotlin/com/vertex/dm/core/datastore/SettingsDataStore.kt'
text = settings.read_text(encoding='utf-8')
if 'it[Keys.PROXY_PASSWORD] = settings.password' in text or 'it[Keys.PROXY_PASSWORD] = pass' in text:
    errors.append('proxy password appears to have a plaintext write path')
if 'secretStore.encrypt(pass)' not in text:
    errors.append('encrypted proxy password write path not found')

pin = root/'core/datastore/src/main/kotlin/com/vertex/dm/core/datastore/PinCredentialStore.kt'
if 'MessageDigest.isEqual' not in pin.read_text(encoding='utf-8'):
    errors.append('PIN verifier is not using constant-time comparison')

if errors:
    print('PHASE_E_STATIC_AUDIT=FAIL')
    print('\n'.join(errors))
    sys.exit(1)
print('PHASE_E_STATIC_AUDIT=PASS')
