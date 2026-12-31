package com.filee.pro

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.filee.pro.navigation.ConvertRoute
import com.filee.pro.navigation.StudioOperationMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NavigationFlowAndPersistenceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun convertRoutePreservesBackwardCompatibilityAndOptionalModeArguments() {
        val defaultRoute = ConvertRoute()
        assertNull(defaultRoute.presetId)
        assertNull(defaultRoute.initialCategoryName)
        assertNull(defaultRoute.operationModeName)
        assertNull(defaultRoute.initialTargetFormatId)

        val compressRoute = ConvertRoute(
            presetId = "builtin_archive_zip",
            initialCategoryName = "ARCHIVE",
            operationModeName = StudioOperationMode.COMPRESS.name,
            initialTargetFormatId = "ZIP"
        )
        val encoded = Json.encodeToString(compressRoute)
        val decoded = Json.decodeFromString<ConvertRoute>(encoded)
        assertEquals(compressRoute, decoded)
    }

    @Test
    fun selectingOperationAndTargetPersistsAcrossBottomTabsAndBackReturnsToHome() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val samplePng = File(context.cacheDir, "nav_sample_photo.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            FileeAppRoot(
                appVersionName = "1.0.0",
                onExitApp = {},
                reduceMotionOverride = true,
                initialSelectedUris = listOf(Uri.fromFile(samplePng))
            )
        }

        // Complete splash window then switch back to normal Compose clock
        composeRule.mainClock.advanceTimeBy(3100L)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = true

        // Home is displayed cleanly with primary CTA "انتخاب فایل"
        composeRule.onNodeWithTag("home_pick_file_button").assertIsDisplayed()

        // Navigate to Smart Operations via Convert tab (with preselected file preserved)
        composeRule.onNodeWithTag("nav_tab_convert").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("inspected_file_row_0").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("nav_sample_photo.png").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("smart_op_IMAGE_CONVERT"))
        composeRule.onNodeWithTag("smart_op_IMAGE_CONVERT").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("target_format_chip_WEBP"))
        composeRule.onNodeWithTag("target_format_chip_WEBP").performClick()
        composeRule.waitForIdle()

        // Switch away to Queue tab and History tab, then back to Convert -> state stays intact
        composeRule.onNodeWithTag("nav_tab_queue").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_history").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_convert").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("inspected_file_row_0").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("nav_sample_photo.png").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("convert_options_panel"))
        composeRule.onNodeWithTag("convert_options_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("target_format_chip_WEBP").assertIsSelected()
        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("convert_output_estimate_card"))
        composeRule.onNodeWithTag("convert_output_estimate_card").assertIsDisplayed()

        // Bottom navigation must NOT expose "nav_tab_presets" clutter
        composeRule.onAllNodesWithTag("nav_tab_presets").assertCountEquals(0)

        // Pressing Back from operations screen returns cleanly to Home
        composeRule.onNodeWithTag("convert_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_pick_file_button").assertIsDisplayed()
    }
}
