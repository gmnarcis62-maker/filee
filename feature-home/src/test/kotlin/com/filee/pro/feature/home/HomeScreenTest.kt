package com.filee.pro.feature.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.filee.pro.core.common.config.AppIdentityConfig
import com.filee.pro.core.domain.conversion.RecentFileEntry
import com.filee.pro.core.ui.theme.FileeTheme
import com.filee.pro.core.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeShowsCleanSinglePrimaryPickActionWithoutClutterGridAndRoutesTopActions() {
        var queueCalls = 0
        var historyCalls = 0
        var settingsCalls = 0

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.LIGHT, dynamicColor = false) {
                HomeScreen(
                    appVersionName = "1.0.0",
                    onOpenSettings = { settingsCalls++ },
                    activeJobsCount = 2,
                    onOpenQueue = { queueCalls++ },
                    onOpenHistory = { historyCalls++ }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText(AppIdentityConfig.APP_DISPLAY_NAME_FA).assertIsDisplayed()
        composeRule.onNodeWithTag("home_hero_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pick_file_button").assertIsDisplayed()
        composeRule.onNodeWithText("انتخاب فایل").assertIsDisplayed()
        composeRule.onNodeWithText(
            "فایل موردنظرت را انتخاب کن تا قابلیت‌های قابل انجام روی آن را به تو نشان دهیم."
        ).assertIsDisplayed()

        // Ensure cluttered multi-card technical dashboard elements are removed
        composeRule.onAllNodesWithTag("home_action_convert").assertCountEquals(0)
        composeRule.onAllNodesWithTag("home_action_compress").assertCountEquals(0)
        composeRule.onAllNodesWithTag("home_action_extract").assertCountEquals(0)
        composeRule.onAllNodesWithTag("home_card_presets").assertCountEquals(0)
        composeRule.onAllNodesWithTag("home_card_engines").assertCountEquals(0)
        composeRule.onAllNodesWithTag("home_card_formats").assertCountEquals(0)

        composeRule.onNodeWithTag("top_bar_history_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("top_bar_settings_button").assertIsDisplayed().performClick()

        composeRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_active_queue_banner"))
        composeRule.onNodeWithTag("home_active_queue_banner").assertIsDisplayed().performClick()

        assertEquals(1, historyCalls)
        assertEquals(1, settingsCalls)
        assertEquals(1, queueCalls)
    }

    @Test
    fun homeShowsRecentFilesAndForwardsSelection() {
        var clickedEntry: RecentFileEntry? = null
        val sample = RecentFileEntry(
            uriString = "content://sample/doc.pdf",
            displayName = "report.pdf",
            formatId = "PDF",
            sizeBytes = 2048L,
            lastUsedEpochMs = 1_700_000_000_000L
        )

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.DARK, dynamicColor = false) {
                HomeScreen(
                    appVersionName = "1.0.0",
                    onOpenSettings = {},
                    recentFiles = listOf(sample),
                    onSelectRecentFile = { clickedEntry = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_lazy_column").performScrollToNode(hasTestTag("home_recent_files_section"))
        composeRule.onNodeWithText("report.pdf").assertIsDisplayed().performClick()
        assertTrue(clickedEntry == sample)
    }
}
