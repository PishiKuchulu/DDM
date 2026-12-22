# Vertex UI/UX Redesign — PFP + UI/UX Pro Max Alignment

## Baseline
- Existing Android app preserved: Kotlin + Jetpack Compose + Material 3.
- Business/domain/download layers were not replaced merely for visual work.
- PFP rules used as the product/engineering authority; UI/UX Pro Max used for visual design intelligence.

## Design decisions
1. Utility-first hierarchy: speed and download state are primary, decoration is secondary.
2. Semantic color roles: status is never communicated by color alone.
3. 48dp minimum touch targets for interactive controls.
4. 4/8/12/16/20/24/32dp spacing scale for new/reworked UI.
5. Light, Dark and OLED are deterministic themes; Dynamic Color is an explicit user option.
6. OLED uses a true black background and near-black elevated surfaces.
7. No gradients, glassmorphism, emoji icons, or decorative visual noise.
8. Lists remain lazy and stable-keyed; expensive visual effects are avoided.
9. RTL uses Compose's start/end-aware layout and localized resources.
10. Reduced Motion remains respected by progress/motion components.

## Material surfaces
- `VertexCard`: low-elevation, outlined surface for grouping.
- `VertexSectionHeader`: consistent hierarchy and optional action.
- `VertexMetricPill`: compact telemetry, used only where it adds scan value.
- `VertexPrimaryAction`: shared primary CTA primitive.
- `NavigationBar` + centered FAB: persistent root navigation with a single dominant creation action.

## Theme verification
Static verification confirms:
- `ThemeModePref.SYSTEM/LIGHT/DARK/OLED` are wired through DataStore → Activity → `VertexTheme`.
- OLED bypasses Dynamic Color.
- System bars follow resolved light/dark appearance.
- Onboarding exposes OLED as well as System/Light/Dark.

Runtime Gradle tests could not execute in the isolated environment because the wrapper distribution (`Gradle 8.10.2`) was not locally cached and `services.gradle.org` was unreachable. This is an environment limitation, not a claimed application test pass.
