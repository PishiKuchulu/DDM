# Vertex Download Manager 1.11.3 — Full Technical Rebrand

## Scope
The project has been fully renamed from the previous legacy technical identity to Vertex.

Changed across the source tree:
- Gradle root project and module namespaces
- Android applicationId: `com.vertex.dm`
- Kotlin/Java package declarations and imports
- Application, theme, design-system, widget and tile class names
- Resource/file identifiers carrying the previous brand
- Service broadcast/action identifiers
- WorkManager identifiers
- Room database class and database filename
- Android Keystore proxy credential alias
- Documentation, scripts and tests

## Compatibility impact
This is a deliberate technical identity migration. Because the Android applicationId changed, Android treats Vertex as a new application identity rather than an in-place update of the previous package. Existing data owned by the previous application identity is not automatically migrated by Android.

This checkpoint therefore prioritizes a clean, internally consistent Vertex identity over backward package compatibility.

## Verification
- Residual previous-brand source-tree references: 0
- Residual previous package/application references: 0
- Build verification: pending
- Runtime verification: pending
