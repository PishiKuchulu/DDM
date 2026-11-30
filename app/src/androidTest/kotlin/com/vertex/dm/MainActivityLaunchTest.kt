package com.vertex.dm

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke instrumented test: the app launches and lands on a main surface.
 * Run with: ./gradlew connectedAndroidTest (device/emulator required).
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun packageNameIsCorrect() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.vertex.dm", context.packageName)
    }

    @Test
    fun bottomNavigationIsVisible() {
        // Onboarding may show on first launch; either surface is acceptable.
        composeRule.onNodeWithText(
            contextString(R.string.tab_home),
            substring = true,
        ).assertIsDisplayed()
    }

    private fun contextString(resId: Int): String =
        composeRule.activity.getString(resId)
}
