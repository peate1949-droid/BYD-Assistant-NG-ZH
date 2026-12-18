package com.bydassistantng.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Saves a real emulator screenshot in app-private storage so the workflow can extract it with run-as. */
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.savePreviewScreenshot(name: String) {
    waitForIdle()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    var bitmap: Bitmap? = null
    // Semantics can be ready one frame before the GPU presents the screen, especially in a software emulator.
    for (attempt in 0 until 60) {
        activityRule.scenario.onActivity { screen -> screen.window.decorView.invalidate() }
        instrumentation.waitForIdleSync()
        val candidate = instrumentation.uiAutomation.takeScreenshot()
        if (candidate != null && hasRenderedContent(candidate)) {
            bitmap = candidate
            break
        }
        candidate?.recycle()
        SystemClock.sleep(500)
    }
    val screenshot = bitmap ?: error("Could not capture rendered $name")
    val output = File(context.filesDir, "ui-preview").apply { mkdirs() }
    File(output, name).outputStream().use { stream ->
        check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Could not write $name" }
    }
    screenshot.recycle()
}

/** Rejects a blank first frame and a half-faded window transition by requiring real foreground/background contrast. */
private fun hasRenderedContent(bitmap: Bitmap): Boolean {
    val left = bitmap.width * 12 / 100
    val right = bitmap.width * 88 / 100
    val top = bitmap.height * 15 / 100
    val bottom = bitmap.height * 85 / 100
    val step = (bitmap.width / 80).coerceAtLeast(4)
    var darkest = 255
    var lightest = 0
    var y = top
    while (y < bottom) {
        var x = left
        while (x < right) {
            val color = bitmap.getPixel(x, y)
            val luminance = (((color shr 16 and 0xFF) * 3 + (color shr 8 and 0xFF) * 6 + (color and 0xFF)) / 10)
            darkest = minOf(darkest, luminance)
            lightest = maxOf(lightest, luminance)
            if (lightest - darkest > 100) return true
            x += step
        }
        y += step
    }
    return false
}


internal fun previewContext(): Context = InstrumentationRegistry.getInstrumentation().targetContext
