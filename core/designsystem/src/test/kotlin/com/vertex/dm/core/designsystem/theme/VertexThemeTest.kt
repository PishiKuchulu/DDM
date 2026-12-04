package com.vertex.dm.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.AtelierAccent
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-610: the persisted accent reaches the composed MaterialTheme — a
 * BLUE accent composes the BLUE preset primary in both light and dark,
 * and it differs from the ORANGE default, so a broken wiring (accent
 * read but never applied) fails here instead of shipping silently.
 *
 * NOT RUNNABLE as a Robolectric unit test in this project (verified
 * 2026-12-03): both createComposeRule and createEmptyComposeRule launch
 * a ComponentActivity through ActivityScenario, and Robolectric cannot
 * resolve it — "Unable to resolve activity for Intent ... MAIN ...
 * ComponentActivity" (robolectric/robolectric#4736). The
 * compose-ui-test-manifest artifact IS on debugImplementation and a
 * src/test/AndroidManifest.xml declaring the activity is NOT merged
 * into the unit-test manifest, so neither avenue fixes it. A headless
 * Recomposer composition is also out: VertexTheme reads
 * LocalView.current and runs a window SideEffect. The accent VALUES
 * themselves are covered by AtelierThemeTest (preset primaries +
 * luminance rule); only the composition wiring needs a device or
 * emulator run. These tests are @Ignore'd, not deleted, so the
 * requirement stays visible and the wiring is verified when a device
 * run is possible.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VertexThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun composedPrimary(
        mode: ThemeMode,
        accent: AtelierAccent,
    ): Color {
        var primary = Color.Unspecified
        composeRule.setContent {
            VertexTheme(mode = mode, useDynamicColor = false, accent = accent) {
                primary = MaterialTheme.colorScheme.primary
            }
        }
        return primary
    }

    @Ignore("Robolectric cannot resolve ComponentActivity for the compose rule; needs a device/emulator run (see class doc)")
    @Test fun `blue accent composes the blue preset primary in light mode`() {
        assertThat(composedPrimary(ThemeMode.LIGHT, AtelierAccent.BLUE))
            .isEqualTo(Color(0xFF2F6FED))
    }

    @Ignore("Robolectric cannot resolve ComponentActivity for the compose rule; needs a device/emulator run (see class doc)")
    @Test fun `blue accent composes the blue preset primary in dark mode`() {
        assertThat(composedPrimary(ThemeMode.DARK, AtelierAccent.BLUE))
            .isEqualTo(Color(0xFF6C9BFF))
    }

    @Ignore("Robolectric cannot resolve ComponentActivity for the compose rule; needs a device/emulator run (see class doc)")
    @Test fun `blue accent differs from the orange default`() {
        val blue = composedPrimary(ThemeMode.LIGHT, AtelierAccent.BLUE)
        val orange = composedPrimary(ThemeMode.LIGHT, AtelierAccent.ORANGE)
        assertThat(blue).isNotEqualTo(orange)
    }
}
