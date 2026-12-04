package com.vertex.dm.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.vertex.dm.core.common.AtelierAccent

/**
 * Atelier accent presets, ported verbatim from Anvex's Theme.kt. Only the
 * accent family moves when one is picked; the Paper/Ink tokens stay constant.
 */
data class AtelierAccentPreset(
    val primaryLight: Color,
    val primaryDark: Color,
    val gradStartLight: Color,
    val gradEndLight: Color,
    val gradStartDark: Color,
    val gradEndDark: Color,
)

val AtelierAccentPresets: Map<AtelierAccent, AtelierAccentPreset> = mapOf(
    AtelierAccent.ORANGE to AtelierAccentPreset(
        Color(0xFFF26A1B), Color(0xFFFF8A3D),
        Color(0xFFFF9A4A), Color(0xFFF0453A),
        Color(0xFFFFAA66), Color(0xFFF2543F),
    ),
    AtelierAccent.BLUE to AtelierAccentPreset(
        Color(0xFF2F6FED), Color(0xFF6C9BFF),
        Color(0xFF5B9BFF), Color(0xFF2F6FED),
        Color(0xFF8FBAFF), Color(0xFF4A86F5),
    ),
    AtelierAccent.GREEN to AtelierAccentPreset(
        Color(0xFF1F9D6B), Color(0xFF47C98F),
        Color(0xFF3ECF8E), Color(0xFF1F9D6B),
        Color(0xFF6FE3AC), Color(0xFF2BB673),
    ),
    AtelierAccent.VIOLET to AtelierAccentPreset(
        Color(0xFF7C4DFF), Color(0xFFA78BFA),
        Color(0xFF9D7BFF), Color(0xFF7C4DFF),
        Color(0xFFB79CFF), Color(0xFF8B5CF6),
    ),
    AtelierAccent.ROSE to AtelierAccentPreset(
        Color(0xFFE5484D), Color(0xFFFF7A7E),
        Color(0xFFF97066), Color(0xFFE5484D),
        Color(0xFFFF9D9A), Color(0xFFF2543F),
    ),
    AtelierAccent.TEAL to AtelierAccentPreset(
        Color(0xFF0E9594), Color(0xFF3EC6C6),
        Color(0xFF2BB3B1), Color(0xFF0E9594),
        Color(0xFF5FD9D7), Color(0xFF14A8A6),
    ),
)

/**
 * Anvex's on-primary rule: white text on every accent was below WCAG AA on
 * the lighter presets, so the on-color follows the accent's luminance.
 */
fun onPrimaryForAccent(accentPrimary: Color): Color =
    if (accentPrimary.luminance() > 0.42f) Color(0xFF14161A) else Color.White
