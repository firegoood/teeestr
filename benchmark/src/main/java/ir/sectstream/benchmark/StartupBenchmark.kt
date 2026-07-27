package ir.sectstream.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Startup and scrolling benchmarks.
 *
 * Targets on the documented reference device (docs/TESTING.md):
 *  - scrolling jank below 5 percent
 *  - P95 frame duration below 24 ms
 *
 * Results before and after Baseline Profile generation are recorded in
 * docs/VERIFICATION_STATUS.md. They have NOT been produced in the authoring environment, which
 * has no Android SDK and no device.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartupNoCompilation() = startup(CompilationMode.None(), StartupMode.COLD)

    @Test
    fun coldStartupWithBaselineProfile() = startup(
        CompilationMode.Partial(BaselineProfileMode.Require),
        StartupMode.COLD,
    )

    @Test
    fun warmStartup() = startup(CompilationMode.Partial(), StartupMode.WARM)

    private fun startup(compilationMode: CompilationMode, startupMode: StartupMode) = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilationMode,
        iterations = ITERATIONS,
        startupMode = startupMode,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), UI_TIMEOUT_MS)
    }

    @Test
    fun catalogScroll() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = ITERATIONS,
        startupMode = StartupMode.WARM,
        setupBlock = { startActivityAndWait() },
    ) {
        val feed = device.wait(Until.findObject(By.res("home_feed")), UI_TIMEOUT_MS) ?: return@measureRepeated
        feed.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
        repeat(SCROLL_REPEATS) {
            feed.fling(Direction.DOWN)
            device.waitForIdle()
        }
    }

    private companion object {
        private const val TARGET_PACKAGE = "ir.sectstream"
        private const val ITERATIONS = 10
        private const val UI_TIMEOUT_MS = 10_000L
        private const val SCROLL_REPEATS = 3
        private const val GESTURE_MARGIN_DIVISOR = 5
    }
}
