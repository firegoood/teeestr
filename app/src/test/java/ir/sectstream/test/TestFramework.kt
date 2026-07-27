package ir.sectstream.test

/**
 * A tiny dependency-free test framework.
 *
 * WHY NOT JUNIT: the authoring environment cannot reach Maven Central, so the JUnit artifact is
 * unavailable there (see docs/VERIFICATION_STATUS.md). Rather than ship *unexecuted* tests, the
 * logic-core suite uses this micro-framework so the assertions genuinely run via
 * `tools/verify-logic-core.sh`.
 *
 * These tests cover pure logic. Android-dependent tests use JUnit/Compose/Room test rules in the
 * normal Gradle source sets and are executed by a reviewer with a real build environment.
 */

public class AssertionFailure(message: String) : AssertionError(message)

public class TestScope(private val name: String) {
    internal val failures: MutableList<String> = mutableListOf()

    public fun assertTrue(actual: Boolean, clue: String = "") {
        if (!actual) fail("expected true but was false", clue)
    }

    public fun assertFalse(actual: Boolean, clue: String = "") {
        if (actual) fail("expected false but was true", clue)
    }

    public fun <T> assertEquals(expected: T, actual: T, clue: String = "") {
        if (expected != actual) fail("expected <$expected> but was <$actual>", clue)
    }

    public fun <T> assertNotEquals(illegal: T, actual: T, clue: String = "") {
        if (illegal == actual) fail("expected a value different from <$illegal>", clue)
    }

    public fun assertNull(actual: Any?, clue: String = "") {
        if (actual != null) fail("expected null but was <$actual>", clue)
    }

    public fun <T : Any> assertNotNull(actual: T?, clue: String = ""): T {
        if (actual == null) {
            fail("expected non-null but was null", clue)
            throw AssertionFailure("unreachable")
        }
        return actual
    }

    public fun assertContains(haystack: String, needle: String, clue: String = "") {
        if (!haystack.contains(needle)) fail("expected <$haystack> to contain <$needle>", clue)
    }

    public fun assertDoesNotContain(haystack: String, needle: String, clue: String = "") {
        if (haystack.contains(needle)) fail("expected <$haystack> NOT to contain <$needle>", clue)
    }

    public fun assertClose(expected: Double, actual: Double, tolerance: Double, clue: String = "") {
        if (kotlin.math.abs(expected - actual) > tolerance) {
            fail("expected <$expected> +/- $tolerance but was <$actual>", clue)
        }
    }

    public inline fun <reified T : Throwable> assertThrows(clue: String = "", block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            if (t is T) return
            recordFailure("expected ${T::class.simpleName} but threw ${t::class.simpleName}: ${t.message}", clue)
            return
        }
        recordFailure("expected ${T::class.simpleName} but nothing was thrown", clue)
    }

    public fun fail(message: String, clue: String = ""): Unit = recordFailure(message, clue)

    public fun recordFailure(message: String, clue: String) {
        failures += if (clue.isEmpty()) message else "$clue: $message"
    }

    internal fun report(): List<String> = failures.map { "[$name] $it" }
}

public class TestSuite(public val name: String) {
    private val cases = mutableListOf<Pair<String, TestScope.() -> Unit>>()

    public fun test(name: String, body: TestScope.() -> Unit) {
        cases += name to body
    }

    internal fun run(): SuiteResult {
        var passed = 0
        val failures = mutableListOf<String>()
        for ((caseName, body) in cases) {
            val scope = TestScope(caseName)
            try {
                scope.body()
            } catch (t: Throwable) {
                if (t !is AssertionFailure) {
                    scope.recordFailure("threw ${t::class.simpleName}: ${t.message}", "unexpected exception")
                }
            }
            val caseFailures = scope.report()
            if (caseFailures.isEmpty()) passed++ else failures += caseFailures
        }
        return SuiteResult(name = name, total = cases.size, passed = passed, failures = failures)
    }
}

public data class SuiteResult(
    val name: String,
    val total: Int,
    val passed: Int,
    val failures: List<String>,
)

public fun suite(name: String, block: TestSuite.() -> Unit): TestSuite =
    TestSuite(name).apply(block)

public fun runSuites(suites: List<TestSuite>): Int {
    val results = suites.map { it.run() }
    var totalCases = 0
    var totalPassed = 0
    val allFailures = mutableListOf<String>()

    println("=".repeat(72))
    for (result in results) {
        totalCases += result.total
        totalPassed += result.passed
        allFailures += result.failures
        val status = if (result.failures.isEmpty()) "PASS" else "FAIL"
        println(String.format("%-4s  %-46s %3d/%-3d", status, result.name, result.passed, result.total))
    }
    println("=".repeat(72))

    if (allFailures.isNotEmpty()) {
        println()
        println("FAILURES (${allFailures.size}):")
        allFailures.forEach { println("  - $it") }
        println()
    }

    println("TOTAL: $totalPassed/$totalCases cases passed across ${results.size} suites")
    return if (allFailures.isEmpty()) 0 else 1
}
