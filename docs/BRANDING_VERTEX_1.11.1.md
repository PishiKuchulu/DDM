# Vertex Download Manager — Branding Update

## Status
`SOURCE UPDATED — BUILD PENDING`

## Changes
- Product display name changed from Vertex Download Manager to Vertex Download Manager.
- Supplied Vertex logo is now the launcher icon for adaptive and legacy launcher configurations.
- Android 13 themed-icon monochrome layer uses the supplied logo silhouette.
- Splash screen uses the supplied logo on a black background.
- User-facing English and Persian branding strings were updated across app, Home, Browser, Add Download, and download service resources.
- The technical identity has now been fully migrated to Vertex: Kotlin packages, namespaces, applicationId (`com.vertex.dm`), class names, resource identifiers, service actions, worker identifiers, database name, and Keystore alias use Vertex naming.
- Superseded by the full technical rebrand in `1.11.3` / versionCode `18`.

## Verification
- XML parsing: PASS
- Vertex branding is now the canonical product and technical identity throughout the source tree.
- Launcher assets present for mdpi–xxxhdpi: PASS
- Adaptive foreground transparency: PASS
- Gradle/Android Build: NOT RUN (intentionally deferred)
- Runtime verification: NOT RUN
