package com.bydassistantng.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bydassistantng.data.PreferencesRepository
import com.bydassistantng.util.AppLanguage
import com.bydassistantng.util.AppLanguageChoice
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/** Home and settings screens, without saving credentials, tapping the microphone or sending any API requests. */
class SettingsPreviewTest {
    private val context = previewContext()
    private val preferences = PreferencesRepository(context)

    private val initialState = object : ExternalResource() {
        override fun before() {
            AppLanguage.setChoice(context, AppLanguageChoice.CHINESE)
            runBlocking {
                preferences.setOnboardingCompleted(true)
                preferences.setAutoCheckUpdates(false)
            }
        }
    }
    private val activity = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(initialState).around(activity)

    @Test
    fun captureChineseHomeAndSettings() {
        activity.waitUntil(15_000) {
            activity.onAllNodesWithText("点按说话").fetchSemanticsNodes().isNotEmpty()
        }
        activity.savePreviewScreenshot("02-home.png")

        activity.onNodeWithContentDescription("设置").performClick()
        activity.onNode(hasText("助手") and hasClickAction()).assertExists().performClick()
        activity.onNodeWithText("API 请求地址和密钥").assertExists()
        activity.savePreviewScreenshot("03-assistant-settings.png")

        activity.onNodeWithText("API 格式").performClick()
        activity.savePreviewScreenshot("04-api-formats.png")
        activity.onNodeWithText("OpenAI 兼容").performClick()
        activity.onNodeWithText("API 请求地址和密钥").performClick()
        activity.onNodeWithText("API 请求地址").assertExists()
        activity.savePreviewScreenshot("05-api-settings.png")
    }
}
