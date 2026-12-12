package nl.tufein.openconnect

import org.junit.AssumptionViolatedException
import org.junit.Test
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * v2.4.1 (A12-rest): the retry rule in isolation, with a statement that fails first and passes second -- the
 * shape of a wobbly screen test (a cold start that timed out once) without launching the app thirty times.
 * The register format pinned here is the one tools/ci_health.py parses (tests/unit/test_ci_health.py).
 */
class FlakeRegisterRuleTest {
    private fun description(method: String): Description =
        Description.createTestDescription(FlakeRegisterRuleTest::class.java, method)

    private fun failingStatement(attempts: AtomicInteger, failTimes: Int, message: String = "forced first failure"): Statement =
        object : Statement() {
            override fun evaluate() {
                if (attempts.incrementAndGet() <= failTimes) throw AssertionError(message)
            }
        }

    @Test
    fun aFirstFailureIsRegisteredAndTheTestRunsOnceMore() {
        val register = Files.createTempDirectory("flake-register").resolve("flake-register.txt").toFile()
        val attempts = AtomicInteger()
        val statement = FlakeRegisterRule(register)
            .apply(failingStatement(attempts, failTimes = 1), description("a first failure is registered"))

        statement.evaluate() // green on the retry: no throw

        assertEquals(2, attempts.get())
        val lines = register.readLines()
        assertEquals(1, lines.size)
        val parts = lines.single().split(" | ")
        assertEquals(3, parts.size, lines.single())
        Instant.parse(parts[0]) // a UTC ISO-8601 time, as tools/ci_health.py expects
        assertTrue(parts[1].endsWith(".a first failure is registered"), parts[1])
        assertEquals("forced first failure", parts[2])
    }

    @Test
    fun aTestThatFailsTwiceStillFailsAndIsRegisteredOnce() {
        val register = Files.createTempDirectory("flake-register").resolve("flake-register.txt").toFile()
        val attempts = AtomicInteger()
        val statement = FlakeRegisterRule(register)
            .apply(failingStatement(attempts, failTimes = Int.MAX_VALUE, message = "always fails"), description("always fails"))

        val error = assertFailsWith<AssertionError> { statement.evaluate() }

        assertEquals(2, attempts.get())
        assertEquals("always fails", error.message)
        assertEquals(1, error.suppressed.size, "the first failure rides along with the second")
        assertEquals(1, register.readLines().size)
    }

    @Test
    fun anAssumptionFailureIsNeitherRetriedNorRegistered() {
        val register = Files.createTempDirectory("flake-register").resolve("flake-register.txt").toFile()
        val attempts = AtomicInteger()
        val statement = object : Statement() {
            override fun evaluate() {
                attempts.incrementAndGet()
                throw AssumptionViolatedException("not applicable here")
            }
        }
        val rule = FlakeRegisterRule(register).apply(statement, description("skipped test"))

        assertFailsWith<AssumptionViolatedException> { rule.evaluate() }
        assertEquals(1, attempts.get())
        assertTrue(!register.exists() || register.readLines().isEmpty(), "nothing was registered")
    }

    @Test
    fun aRegisterThatCannotBeWrittenNeverFailsTheRetry() {
        val blocker = Files.createTempDirectory("flake-register").resolve("not-a-directory").toFile()
        blocker.writeText("a file where a folder should be")
        val register = File(blocker, "flake-register.txt")
        val attempts = AtomicInteger()
        val statement = FlakeRegisterRule(register)
            .apply(failingStatement(attempts, failTimes = 1), description("unwritable register"))

        statement.evaluate() // the retry passing is what counts; the write is fail-soft

        assertEquals(2, attempts.get())
    }

    @Test
    fun theErrorCoreIsOneShortLine() {
        val long = AssertionError("first line\nsecond line | with a pipe " + "x".repeat(300))
        val core = FlakeRegisterRule.coreOf(long)
        assertTrue(core.startsWith("first line"), core)
        assertTrue(core.length <= FlakeRegisterRule.MAX_ERROR_LENGTH + 1, core)
        assertTrue(core.lines().count() == 1, core)
    }
}
