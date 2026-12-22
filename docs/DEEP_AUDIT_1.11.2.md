# Vertex Download Manager 1.11.2 — Deep Source Audit

Status: STATIC_AUDITED

## Fixed findings
- Home queue presentation ignored persisted `queue_order`; it now orders by priority, queue order, then creation time.
- Queue reorder/priority controls used 32dp touch targets; interactive targets are now 48dp minimum.
- Home search only exposed the six most recent completed downloads; search now considers the complete completed set while the default dashboard remains limited to six.
- Residual user-facing Vertex brand strings were removed from clipboard label, default User-Agent, public default download folder, and root project name. The applicationId/package and Keystore alias remain intentionally stable for migration compatibility.
- README test/build claims were corrected to avoid implying execution in this source-only checkpoint.

## Verification performed
- Existing static audit script: PASS.
- Source inventory: 160 Kotlin files, 19 Kotlin DSL files, 38 XML files.
- Test methods present: 228 `@Test` methods across the source tree.
- No plaintext credential assignment pattern detected by the targeted scan.
- No TODO/FIXME/HACK markers in production source.
- Build and runtime verification: NOT RUN.

## Remaining limitations
- Actual Gradle compilation, lint, unit-test execution, APK install and device/emulator behavior remain unverified until the planned build stage.
- The previous branding-only checkpoint intentionally retained the old technical identity. That exception is superseded by the full technical rebrand in v1.11.3: `com.vertex.dm` / `Vertex*` is now the canonical technical identity.
- Torrent selective file priority, seeding policy and crash-safe fast-resume remain staged limitations.
