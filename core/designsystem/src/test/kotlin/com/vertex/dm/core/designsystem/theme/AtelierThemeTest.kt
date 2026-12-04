package com.vertex.dm.core.designsystem.theme

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.AtelierAccent
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Atelier tokens ported from Anvex, checked at the value level: accent
 * presets, the luminance on-primary rule, scheme spot-checks, shape radii
 * and the Vazirmatn type scale. Rendering itself needs a device and is
 * not covered here.
 */
@RunWith(JUnit4::class)
class AtelierThemeTest {

    @Test fun `presets cover all six accents`() {
        assertThat(AtelierAccentPresets.keys).containsExactly(
            AtelierAccent.ORANGE, AtelierAccent.BLUE, AtelierAccent.GREEN,
            AtelierAccent.VIOLET, AtelierAccent.ROSE, AtelierAccent.TEAL,
        )
    }

    @Test fun `orange preset is the atelier default primary`() {
        val orange = AtelierAccentPresets.getValue(AtelierAccent.ORANGE)
        assertThat(orange.primaryLight).isEqualTo(Color(0xFFF26A1B))
        assertThat(orange.primaryDark).isEqualTo(Color(0xFFFF8A3D))
        assertThat(orange.gradStartLight).isEqualTo(Color(0xFFFF9A4A))
        assertThat(orange.gradEndDark).isEqualTo(Color(0xFFF2543F))
    }

    @Test fun `luminance rule gives dark text on light accents and white on dark ones`() {
        // Green dark (#47C98F) and teal dark (#3EC6C6) are light enough for dark text.
        assertThat(onPrimaryForAccent(Color(0xFF47C98F))).isEqualTo(Color(0xFF14161A))
        assertThat(onPrimaryForAccent(Color(0xFF3EC6C6))).isEqualTo(Color(0xFF14161A))
        // Blue light (#2F6FED), violet light (#7C4DFF) and rose light (#E5484D) take white.
        assertThat(onPrimaryForAccent(Color(0xFF2F6FED))).isEqualTo(Color.White)
        assertThat(onPrimaryForAccent(Color(0xFF7C4DFF))).isEqualTo(Color.White)
        assertThat(onPrimaryForAccent(Color(0xFFE5484D))).isEqualTo(Color.White)
        // Orange dark (#FF8A3D) is below the 0.42 cut, so the rule yields white;
        // the theme itself keeps Anvex's designed dark text (#2A1503) for
        // ORANGE by skipping the override for the default accent.
        assertThat(onPrimaryForAccent(Color(0xFFFF8A3D))).isEqualTo(Color.White)
    }

    @Test fun `every preset resolves to one of the two on-primary colors`() {
        for ((accent, preset) in AtelierAccentPresets) {
            if (accent == AtelierAccent.ORANGE) continue
            assertThat(onPrimaryForAccent(preset.primaryLight))
                .isIn(listOf(Color.White, Color(0xFF14161A)))
            assertThat(onPrimaryForAccent(preset.primaryDark))
                .isIn(listOf(Color.White, Color(0xFF14161A)))
        }
        assertThat(onPrimaryForAccent(AtelierAccentPresets.getValue(AtelierAccent.GREEN).primaryDark))
            .isEqualTo(Color(0xFF14161A))
        assertThat(onPrimaryForAccent(AtelierAccentPresets.getValue(AtelierAccent.BLUE).primaryLight))
            .isEqualTo(Color.White)
    }

    @Test fun `paper and ink scheme tokens match anvex`() {
        assertThat(AtelierBackgroundLight).isEqualTo(Color(0xFFF4F1EA))
        assertThat(AtelierSurfaceLight).isEqualTo(Color.White)
        assertThat(AtelierPrimaryLight).isEqualTo(Color(0xFFF26A1B))
        assertThat(AtelierBackgroundDark).isEqualTo(Color(0xFF0F0E0D))
        assertThat(AtelierSurfaceDark).isEqualTo(Color(0xFF1A1816))
        assertThat(AtelierPrimaryDark).isEqualTo(Color(0xFFFF8A3D))
        assertThat(AtelierOnPrimaryDark).isEqualTo(Color(0xFF2A1503))
    }

    @Test fun `shapes follow the atelier radii`() {
        assertThat((AtelierShapes.extraSmall as RoundedCornerShape).topStart)
            .isEqualTo(CornerSize(12.dp))
        assertThat((AtelierShapes.small as RoundedCornerShape).topStart)
            .isEqualTo(CornerSize(16.dp))
        assertThat((AtelierShapes.medium as RoundedCornerShape).topStart)
            .isEqualTo(CornerSize(20.dp))
        assertThat((AtelierShapes.large as RoundedCornerShape).topStart)
            .isEqualTo(CornerSize(28.dp))
        assertThat((AtelierShapes.extraLarge as RoundedCornerShape).topStart)
            .isEqualTo(CornerSize(36.dp))
    }

    @Test fun `type scale is the atelier scale on vazirmatn`() {
        assertThat(VertexTypography.displayLarge.fontSize).isEqualTo(34.sp)
        assertThat(VertexTypography.displayLarge.fontWeight).isEqualTo(FontWeight.ExtraBold)
        assertThat(VertexTypography.displayLarge.fontFamily).isEqualTo(VazirmatnFont)
        assertThat(VertexTypography.titleLarge.fontSize).isEqualTo(20.sp)
        assertThat(VertexTypography.titleLarge.fontWeight).isEqualTo(FontWeight.ExtraBold)
        assertThat(VertexTypography.titleMedium.fontSize).isEqualTo(16.sp)
        assertThat(VertexTypography.titleMedium.fontWeight).isEqualTo(FontWeight.ExtraBold)
        assertThat(VertexTypography.bodyMedium.fontSize).isEqualTo(14.sp)
        assertThat(VertexTypography.bodyMedium.fontWeight).isEqualTo(FontWeight.Medium)
        assertThat(VertexTypography.labelSmall.fontSize).isEqualTo(11.sp)
        assertThat(VertexTypography.labelSmall.fontWeight).isEqualTo(FontWeight.Medium)
    }

    @Test fun `vazirmatn family is not the system default`() {
        assertThat(VazirmatnFont).isNotEqualTo(androidx.compose.ui.text.font.FontFamily.Default)
    }
}
