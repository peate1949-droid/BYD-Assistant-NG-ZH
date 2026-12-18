package com.bydassistantng.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.bydassistantng.data.PreferencesRepository
import com.bydassistantng.util.AppLanguage
import com.bydassistantng.util.AppLanguageChoice
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/** First-run setup, captured before any car or API setup is performed. */
class OnboardingPreviewTest {
    private val context = previewContext()
    private val preferences = PreferencesRepository(context)

    private val initialState = object : ExternalResource() {
        override fun before() {
            AppLanguage.setChoice(context, AppLanguageChoice.CHINESE)
            runBlocking {
                preferences.setOnboardingCompleted(false)
                preferences.setAutoCheckUpdates(false)
            }
        }
    }
    private val activity = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(initialState).around(activity)

    @Test
    fun captureChineseOnboarding() {
        activity.waitUntil(15_000) {
            activity.onAllNodesWithText("欢迎").fetchSemanticsNodes().isNotEmpty()
        }
        activity.savePreviewScreenshot("01-onboarding.png")
    }
}
