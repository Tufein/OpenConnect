// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.reports.AiVendor
import nl.tufein.openconnect.core.reports.AnthropicReportProvider
import nl.tufein.openconnect.core.reports.ChatTurn
import nl.tufein.openconnect.core.reports.CoachFacts
import nl.tufein.openconnect.core.reports.CoachRequest
import nl.tufein.openconnect.core.reports.GeminiReportProvider
import nl.tufein.openconnect.core.reports.HttpResult
import nl.tufein.openconnect.core.reports.HttpTransport
import nl.tufein.openconnect.core.reports.TokenUsage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.28.0 (F5): what a coach answer cost in tokens, read from what the provider reports, and (F4) the model list the
 * Settings screen offers. Prices change and differ per account, so the app shows tokens and never a price.
 */
class TokenUsageTest {
    private class Canned(private val body: String) : HttpTransport {
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int) = HttpResult(200, emptyMap(), this.body)
    }

    private val request = CoachRequest("How was my week?", listOf(ChatTurn("user", "hi"), ChatTurn("assistant", "hello")), CoachFacts(), "en")

    private fun claude(usage: String) = AnthropicReportProvider("k", Canned("""{"model":"claude-opus-5-5","stop_reason":"end_turn","content":[{"type":"text","text":"Fine."}]$usage}""")).answer(request)

    private fun gemini(usage: String) = GeminiReportProvider("k", Canned("""{"candidates":[{"content":{"parts":[{"text":"Fine."}]},"finishReason":"STOP"}],"modelVersion":"gemini-3.6-flash-001"$usage}""")).answer(request)

    @Test
    fun `claude reports input and output tokens`() {
        assertEquals(TokenUsage(1240, 310), claude(""","usage":{"input_tokens":1240,"output_tokens":310}""").usage)
    }

    @Test
    fun `claude cached input counts as input`() {
        val usage = claude(""","usage":{"input_tokens":100,"cache_creation_input_tokens":400,"cache_read_input_tokens":2000,"output_tokens":50}""").usage
        assertEquals(TokenUsage(2500, 50), usage)
    }

    @Test
    fun `gemini reports prompt and candidate tokens, and its thinking counts as output`() {
        val usage = gemini(""","usageMetadata":{"promptTokenCount":900,"candidatesTokenCount":120,"thoughtsTokenCount":380,"totalTokenCount":1400}""").usage
        assertEquals(TokenUsage(900, 500), usage)
    }

    @Test
    fun `gemini without thinking tokens still counts`() {
        assertEquals(TokenUsage(10, 5), gemini(""","usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5}""").usage)
    }

    @Test
    fun `an answer without usage is still an answer`() {
        val result = claude("")
        assertEquals("Fine.", result.text)
        assertNull(result.usage)
        assertNull(gemini("").usage)
    }

    @Test
    fun `nonsense usage is ignored, never an error`() {
        assertNull(claude(""","usage":{"input_tokens":"many","output_tokens":-3}""").usage)
        assertNull(claude(""","usage":"none"""").usage)
        assertNull(gemini(""","usageMetadata":{"promptTokenCount":-1,"candidatesTokenCount":2}""").usage)
        assertNull(gemini(""","usageMetadata":[1,2]""").usage)
    }

    @Test
    fun `usage adds up and says its total`() {
        val sum = TokenUsage(1000, 200) + TokenUsage(500, 100)
        assertEquals(TokenUsage(1500, 300), sum)
        assertEquals(1800, sum.total)
        assertEquals(TokenUsage(0, 0), TokenUsage.NONE)
        assertEquals(sum, listOf(TokenUsage(1000, 200), null, TokenUsage(500, 100)).fold(TokenUsage.NONE) { acc, u -> if (u == null) acc else acc + u })
    }

    // ------------------------------------------------------------------------------ the model list (F4)

    @Test
    fun `every model is a plain id, listed once, and the default is among them`() {
        for (vendor in AiVendor.entries) {
            val models = vendor.suggestedModels
            assertEquals(models.size, models.toSet().size, "${vendor.displayName}: a model is listed twice")
            assertTrue(vendor.defaultModel in models, "${vendor.displayName}: the default is not offered")
            assertTrue(models.all { Regex("[a-z0-9][a-z0-9.-]{2,63}").matches(it) }, "${vendor.displayName}: $models")
            assertTrue(models.size <= 5, "${vendor.displayName}: the chips must fit one screen")
        }
        assertTrue(AiVendor.CLAUDE.suggestedModels.all { it.startsWith("claude-") })
        assertTrue(AiVendor.GEMINI.suggestedModels.all { it.startsWith("gemini-") })
    }

    @Test
    fun `claude offers its most capable model first and keeps the default`() {
        assertEquals("claude-fable-5-2", AiVendor.CLAUDE.suggestedModels.first())
        assertEquals("claude-opus-5-5", AiVendor.CLAUDE.defaultModel)
        assertEquals(listOf("claude-fable-5-2", "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5"), AiVendor.CLAUDE.suggestedModels)
    }

    @Test
    fun `the self-hosted server and the app default to the same Claude model`() {
        var dir: Path? = Paths.get("").toAbsolutePath()
        while (dir != null && !Files.exists(dir.resolve("src/openconnect/config.py"))) dir = dir.parent
        val config = Files.readString(requireNotNull(dir) { "the repository root was not found from ${Paths.get("").toAbsolutePath()}" }.resolve("src/openconnect/config.py"))
        val server = Regex("""ai_model: str = "([^"]+)"""").find(config)?.groupValues?.get(1)
        assertEquals(AiVendor.CLAUDE.defaultModel, server, "config.py and the app should not drift apart")
    }
}
