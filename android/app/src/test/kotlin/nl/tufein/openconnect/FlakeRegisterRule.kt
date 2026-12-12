package nl.tufein.openconnect

import org.junit.AssumptionViolatedException
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File
import java.time.Instant

/**
 * v2.4.1 (A12-rest): a screen test is run once more when its first attempt fails, and that first failure is
 * written to `build/flake-register.txt` (next to the screenshots AppTestBase already writes) before the second
 * attempt starts. A second attempt that passes therefore leaves a green test and a register line, which is how a
 * wobbly test -- one that needed the retry -- stays visible instead of being hidden by it (docs/FLAKES.md). This
 * is the screen-test version of what release.yml and emulator.yml do for the emulator walk: one more try on a
 * fresh start, and a "Wobbly test" note when that second try was needed.
 *
 * One line per retry, shaped so tools/ci_health.py can read it back (`--flake-register`):
 * `<UTC ISO-8601 time> | <fully qualified test name> | <first line of the first error, capped>`.
 *
 * Writing the register never fails a test: an IO problem is printed and swallowed, and a test that also fails
 * its second attempt throws that second failure (with the first attached as suppressed), never the write.
 * Assumption failures (a test that says "not applicable here") are neither retried nor registered.
 */
class FlakeRegisterRule(
    private val register: File = DEFAULT_REGISTER,
) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } catch (first: Throwable) {
                if (first is AssumptionViolatedException) throw first
                note(description, first)
                try {
                    base.evaluate()
                } catch (retry: Throwable) {
                    if (retry !== first) retry.addSuppressed(first)
                    throw retry
                }
            }
        }
    }

    private fun note(description: Description, first: Throwable) {
        val test = testName(description)
        val core = coreOf(first)
        println(
            "Wobbly test: $test failed once and is run again ($core). " +
                "The failure is in ${register.path}; see docs/FLAKES.md.",
        )
        val line = "${Instant.now()} | $test | $core"
        runCatching {
            register.parentFile?.mkdirs()
            register.appendText(line + "\n")
        }.onFailure { println("Could not write the flake register (${register.path}): ${it.message}") }
    }

    companion object {
        /** The app module's build folder, the same place AppTestBase writes its screenshots to. */
        val DEFAULT_REGISTER = File("build/flake-register.txt")

        /** How much of the first error is kept: one line, so a heap of stack trace stays in the test report. */
        const val MAX_ERROR_LENGTH = 200

        /** `nl.tufein.openconnect.SomeScreenTest.some test` -- method names can be whole sentences in backticks. */
        fun testName(description: Description): String {
            val cls = description.className
            val method = description.methodName
            return if (!cls.isNullOrBlank() && !method.isNullOrBlank()) "$cls.$method" else description.displayName
        }

        /** The first line of the error's message (its `toString()` when it has none), on one column. */
        fun coreOf(error: Throwable): String {
            val raw = error.message?.takeIf { it.isNotBlank() } ?: error.toString()
            val firstLine = raw.lineSequence().firstOrNull().orEmpty()
                .replace('|', '/')
                .replace('\t', ' ')
                .trim()
            return if (firstLine.length > MAX_ERROR_LENGTH) {
                firstLine.take(MAX_ERROR_LENGTH) + "…"
            } else {
                firstLine
            }
        }
    }
}
