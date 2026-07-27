package ir.sectstream.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the Baseline Profile covering the main user journeys:
 * launch, browse the home feed, open Explore, open Downloads, open Library.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = TARGET_PACKAGE) {
        pressHome()
        startActivityAndWait()

        device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), UI_TIMEOUT_MS)

        device.findObject(By.res("home_feed"))?.let { feed ->
            feed.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
            repeat(SCROLL_REPEATS) {
                feed.fling(Direction.DOWN)
                device.waitForIdle()
            }
        }

        // Visit each top-level destination so their composables are profiled.
        listOf("nav_explore", "nav_downloads", "nav_library", "nav_home").forEach { tag ->
            device.findObject(By.res(tag))?.click()
            device.waitForIdle()
        }
    }

    private companion object {
        private const val TARGET_PACKAGE = "ir.sectstream"
        private const val UI_TIMEOUT_MS = 10_000L
        private const val SCROLL_REPEATS = 3
        private const val GESTURE_MARGIN_DIVISOR = 5
    }
}
