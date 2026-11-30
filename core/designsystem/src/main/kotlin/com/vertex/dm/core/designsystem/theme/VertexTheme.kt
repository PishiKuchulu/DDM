package com.vertex.dm.core.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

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
)

val LocalVertexExtraColors = staticCompositionLocalOf {
    VertexExtraColors(VertexSurfaceVariantLight, StatusActive, StatusPausedColor, StatusFailedColor, StatusCompletedColor)
}
val LocalReduceMotion = staticCompositionLocalOf { false }

enum class ThemeMode { SYSTEM, LIGHT, DARK, OLED }

private val LightColors = lightColorScheme(
    primary = VertexPrimaryLight, onPrimary = VertexOnPrimaryLight,
    primaryContainer = VertexPrimaryContainerLight, onPrimaryContainer = VertexOnPrimaryContainerLight,
    secondary = VertexSecondaryLight, onSecondary = VertexOnSecondaryLight,
    secondaryContainer = VertexSecondaryContainerLight, onSecondaryContainer = VertexOnSecondaryContainerLight,
    tertiary = VertexTertiaryLight, onTertiary = VertexOnTertiaryLight,
    tertiaryContainer = VertexTertiaryContainerLight, onTertiaryContainer = VertexOnTertiaryContainerLight,
    error = VertexErrorLight, onError = VertexOnErrorLight,
    errorContainer = VertexErrorContainerLight, onErrorContainer = VertexOnErrorContainerLight,
    background = VertexBackgroundLight, onBackground = VertexOnBackgroundLight,
    surface = VertexSurfaceLight, onSurface = VertexOnSurfaceLight,
    surfaceVariant = VertexSurfaceVariantLight, onSurfaceVariant = VertexOnSurfaceVariantLight,
    outline = VertexOutlineLight, outlineVariant = VertexOutlineLight.copy(alpha = 0.38f),
)

private val DarkColors = darkColorScheme(
    primary = VertexPrimaryDark, onPrimary = VertexOnPrimaryDark,
    primaryContainer = VertexPrimaryContainerDark, onPrimaryContainer = VertexOnPrimaryContainerDark,
    secondary = VertexSecondaryDark, onSecondary = VertexOnSecondaryDark,
    secondaryContainer = VertexSecondaryContainerDark, onSecondaryContainer = VertexOnSecondaryContainerDark,
    tertiary = VertexTertiaryDark, onTertiary = VertexOnTertiaryDark,
    tertiaryContainer = VertexTertiaryContainerDark, onTertiaryContainer = VertexOnTertiaryContainerDark,
    error = VertexErrorDark, onError = VertexOnErrorDark,
    errorContainer = VertexErrorContainerDark, onErrorContainer = VertexOnErrorContainerDark,
    background = VertexBackgroundDark, onBackground = VertexOnBackgroundDark,
    surface = VertexSurfaceDark, onSurface = VertexOnSurfaceDark,
    surfaceVariant = VertexSurfaceVariantDark, onSurfaceVariant = VertexOnSurfaceVariantDark,
    outline = VertexOutlineDark, outlineVariant = VertexOutlineDark.copy(alpha = 0.42f),
)

private val OledColors = DarkColors.copy(
    background = OledBackground, surface = OledSurface, surfaceVariant = OledSurfaceVariant,
    onSurface = VertexOnSurfaceDark, onBackground = VertexOnBackgroundDark,
    onSurfaceVariant = OledOnSurfaceVariant, outlineVariant = Color(0xFF262626),
)

private val VertexShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

@Composable
private fun resolvedDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.OLED -> true
}

@Composable
private fun scheme(mode: ThemeMode, useDynamicColor: Boolean): androidx.compose.material3.ColorScheme {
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
    useDynamicColor: Boolean = false,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = scheme(mode, useDynamicColor)
    val dark = resolvedDark(mode)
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
        LocalVertexExtraColors provides VertexExtraColors(
            elevatedSurface = if (mode == ThemeMode.OLED) OledSurfaceElevated else colorScheme.surfaceVariant.copy(alpha = 0.42f),
            statusActive = StatusActive, statusPaused = StatusPausedColor,
            statusFailed = StatusFailedColor, statusCompleted = StatusCompletedColor,
        ),
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(colorScheme = colorScheme, typography = VertexTypography, shapes = VertexShapes, content = content)
    }
}

object VertexTheme {
    val extras: VertexExtraColors @Composable get() = LocalVertexExtraColors.current
    @Composable fun backgroundArgb(): Int = MaterialTheme.colorScheme.background.toArgb()
}
