package com.vertex.dm.core.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.vertex.dm.core.common.AtelierAccent

@Immutable
data class VertexExtraColors(
    val elevatedSurface: Color,
    val statusActive: Color,
    val statusPaused: Color,
    val statusFailed: Color,
    val statusCompleted: Color,
    val categoryVideo: Color = CategoryVideo,
    val categoryMusic: Color = CategoryMusic,
    val categoryImage: Color = CategoryImage,
    val categoryDocument: Color = CategoryDocument,
    val categoryArchive: Color = CategoryArchive,
    val categoryApk: Color = CategoryApk,
    val categoryOther: Color = CategoryOther,
    // Atelier gradient/glass tokens (Anvex AtelierExtras). No DDM surface
    // draws a chat bubble, so the user-bubble pair was not ported.
    val accentStart: Color = AtelierAccentStartLight,
    val accentEnd: Color = AtelierAccentEndLight,
    val canvasTop: Color = AtelierCanvasTopLight,
    val canvasBottom: Color = AtelierCanvasBottomLight,
    val glass: Color = AtelierGlassLight,
    val glassBorder: Color = AtelierGlassBorderLight,
) {
    val accentBrush: Brush get() = Brush.linearGradient(listOf(accentStart, accentEnd))
}

val LocalVertexExtraColors = staticCompositionLocalOf {
    VertexExtraColors(AtelierSurfaceVariantLight, StatusActive, StatusPausedColor, StatusFailedColor, StatusCompletedColor)
}
val LocalReduceMotion = staticCompositionLocalOf { false }

enum class ThemeMode { SYSTEM, LIGHT, DARK, OLED }

private val LightColors = lightColorScheme(
    primary = AtelierPrimaryLight, onPrimary = AtelierOnPrimaryLight,
    primaryContainer = AtelierPrimaryContainerLight, onPrimaryContainer = AtelierOnPrimaryContainerLight,
    secondary = AtelierSecondaryLight, onSecondary = AtelierOnSecondaryLight,
    secondaryContainer = AtelierSecondaryContainerLight, onSecondaryContainer = AtelierOnSecondaryContainerLight,
    tertiary = AtelierTertiaryLight, onTertiary = AtelierOnTertiaryLight,
    tertiaryContainer = AtelierTertiaryContainerLight, onTertiaryContainer = AtelierOnTertiaryContainerLight,
    error = AtelierErrorLight, onError = AtelierOnErrorLight,
    errorContainer = AtelierErrorContainerLight, onErrorContainer = AtelierOnErrorContainerLight,
    background = AtelierBackgroundLight, onBackground = AtelierOnBackgroundLight,
    surface = AtelierSurfaceLight, onSurface = AtelierOnSurfaceLight,
    surfaceVariant = AtelierSurfaceVariantLight, onSurfaceVariant = AtelierOnSurfaceVariantLight,
    outline = AtelierOutlineLight, outlineVariant = AtelierOutlineVariantLight,
)

private val DarkColors = darkColorScheme(
    primary = AtelierPrimaryDark, onPrimary = AtelierOnPrimaryDark,
    primaryContainer = AtelierPrimaryContainerDark, onPrimaryContainer = AtelierOnPrimaryContainerDark,
    secondary = AtelierSecondaryDark, onSecondary = AtelierOnSecondaryDark,
    secondaryContainer = AtelierSecondaryContainerDark, onSecondaryContainer = AtelierOnSecondaryContainerDark,
    tertiary = AtelierTertiaryDark, onTertiary = AtelierOnTertiaryDark,
    tertiaryContainer = AtelierTertiaryContainerDark, onTertiaryContainer = AtelierOnTertiaryContainerDark,
    error = AtelierErrorDark, onError = AtelierOnErrorDark,
    errorContainer = AtelierErrorContainerDark, onErrorContainer = AtelierOnErrorContainerDark,
    background = AtelierBackgroundDark, onBackground = AtelierOnBackgroundDark,
    surface = AtelierSurfaceDark, onSurface = AtelierOnSurfaceDark,
    surfaceVariant = AtelierSurfaceVariantDark, onSurfaceVariant = AtelierOnSurfaceVariantDark,
    outline = AtelierOutlineDark, outlineVariant = AtelierOutlineVariantDark,
)

private val OledColors = DarkColors.copy(
    background = OledBackground, surface = OledSurface, surfaceVariant = OledSurfaceVariant,
    onSurface = AtelierOnSurfaceDark, onBackground = AtelierOnBackgroundDark,
    onSurfaceVariant = OledOnSurfaceVariant, outlineVariant = Color(0xFF262626),
)

internal val AtelierShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
private fun resolvedDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.OLED -> true
}

@Composable
private fun baseScheme(mode: ThemeMode, useDynamicColor: Boolean): androidx.compose.material3.ColorScheme {
    val context = LocalContext.current
    val dark = resolvedDark(mode)
    return when {
        mode == ThemeMode.OLED -> OledColors
        useDynamicColor && dark -> dynamicDarkColorScheme(context)
        useDynamicColor -> dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
}

@Composable
fun VertexTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    useDynamicColor: Boolean = true,
    reduceMotion: Boolean = false,
    accent: AtelierAccent = AtelierAccent.ORANGE,
    content: @Composable () -> Unit,
) {
    val dark = resolvedDark(mode)
    val base = baseScheme(mode, useDynamicColor)
    // Atelier accent selection (Anvex): only the accent family moves; the
    // Paper/Ink tokens stay constant. Dynamic color replaces the designed
    // palette wholesale, so no accent applies there. ORANGE keeps the
    // scheme's designed onPrimary (#2A1503 dark); the luminance rule runs
    // only for the other five presets.
    val preset = AtelierAccentPresets[accent]
    val applyAccent = !useDynamicColor && accent != AtelierAccent.ORANGE && preset != null
    val colorScheme = if (applyAccent && preset != null) {
        val accentPrimary = if (dark) preset.primaryDark else preset.primaryLight
        base.copy(primary = accentPrimary, onPrimary = onPrimaryForAccent(accentPrimary))
    } else {
        base
    }
    val extras = if (useDynamicColor) {
        VertexExtraColors(
            elevatedSurface = colorScheme.surfaceVariant.copy(alpha = 0.42f),
            statusActive = StatusActive, statusPaused = StatusPausedColor,
            statusFailed = StatusFailedColor, statusCompleted = StatusCompletedColor,
            accentStart = colorScheme.primary, accentEnd = colorScheme.tertiary,
            canvasTop = colorScheme.background, canvasBottom = colorScheme.background,
            glass = colorScheme.surfaceVariant, glassBorder = colorScheme.outlineVariant,
        )
    } else {
        val oled = mode == ThemeMode.OLED
        VertexExtraColors(
            elevatedSurface = if (oled) OledSurfaceElevated else colorScheme.surfaceVariant.copy(alpha = 0.42f),
            statusActive = StatusActive, statusPaused = StatusPausedColor,
            statusFailed = StatusFailedColor, statusCompleted = StatusCompletedColor,
            accentStart = if (applyAccent && preset != null) {
                if (dark) preset.gradStartDark else preset.gradStartLight
            } else if (dark) AtelierAccentStartDark else AtelierAccentStartLight,
            accentEnd = if (applyAccent && preset != null) {
                if (dark) preset.gradEndDark else preset.gradEndLight
            } else if (dark) AtelierAccentEndDark else AtelierAccentEndLight,
            canvasTop = if (oled) OledSurface else if (dark) AtelierCanvasTopDark else AtelierCanvasTopLight,
            canvasBottom = if (oled) OledBackground else if (dark) AtelierCanvasBottomDark else AtelierCanvasBottomLight,
            glass = if (dark) AtelierGlassDark else AtelierGlassLight,
            glassBorder = if (dark) AtelierGlassBorderDark else AtelierGlassBorderLight,
        )
    }
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
            // Edge-to-edge is intentional on targetSdk 35: the Compose surfaces
            // own the background while insets keep controls out of system UI.
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
    }

    CompositionLocalProvider(
        LocalVertexExtraColors provides extras,
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(colorScheme = colorScheme, typography = VertexTypography, shapes = AtelierShapes, content = content)
    }
}

object VertexTheme {
    val extras: VertexExtraColors @Composable get() = LocalVertexExtraColors.current
    @Composable fun backgroundArgb(): Int = MaterialTheme.colorScheme.background.toArgb()
}
