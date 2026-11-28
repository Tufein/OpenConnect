package nl.tufein.openconnect.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.tufein.openconnect.core.reports.AnthropicReportProvider
import nl.tufein.openconnect.core.reports.ChatTurn
import nl.tufein.openconnect.core.reports.CoachDisclosure
import nl.tufein.openconnect.core.reports.CoachFacts
import nl.tufein.openconnect.core.reports.CoachProposalFacts
import nl.tufein.openconnect.core.reports.CoachRequest
import nl.tufein.openconnect.core.reports.CoachWeekFacts
import nl.tufein.openconnect.core.reports.COACH_PROMPT
import nl.tufein.openconnect.core.reports.GeminiReportProvider
import nl.tufein.openconnect.core.reports.HttpResult
import nl.tufein.openconnect.core.reports.HttpTransport
import nl.tufein.openconnect.core.reports.ReportError
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** F2: the preview of a coach question is the request, byte for byte, for both AI providers. */
class CoachDisclosureTest {
    private class Capture(private val reply: String) : HttpTransport {
        var body = ""
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): HttpResult {
            this.body = body
            return HttpResult(200, emptyMap(), reply)
        }
    }

    private val facts = CoachFacts(
        weeks = listOf(CoachWeekFacts(3, 30.0, 24.1, "behind"), CoachWeekFacts(4, 32.0, 0.0, "current")),
        proposal = CoachProposalFacts(3, 5, listOf("easy", "long"), "Move the long run to week 5."),
    )
    private val history = listOf(ChatTurn("user", "Hi coach"), ChatTurn("assistant", "Hello!"))

    private fun request(question: String = "Why was my week behind?", history: List<ChatTurn> = this.history) =
        CoachRequest(question, history, facts, "nl")

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun theClaudeRequestIsExactlyThePreview() {
        val capture = Capture("""{"model":"m","stop_reason":"end_turn","content":[{"type":"text","text":"ok"}]}""")
        val request = request()
        AnthropicReportProvider("k", capture).answer(request)

        val body = Json.parseToJsonElement(capture.body).jsonObject
        val disclosure = CoachDisclosure.of(request)
        assertEquals(disclosure.system, body.text("system"))
        val sent = body.getValue("messages").jsonArray.map { ChatTurn(it.jsonObject.text("role"), it.jsonObject.text("content")) }
        assertEquals(disclosure.turns, sent)
    }

    @Test
    fun theGeminiRequestIsExactlyThePreview() {
        val capture = Capture("""{"candidates":[{"content":{"role":"model","parts":[{"text":"ok"}]},"finishReason":"STOP"}]}""")
        val request = request()
        GeminiReportProvider("k", capture).answer(request)

        val body = Json.parseToJsonElement(capture.body).jsonObject
        val disclosure = CoachDisclosure.of(request)
        val system = body.getValue("system_instruction").jsonObject.getValue("parts").jsonArray[0].jsonObject.text("text")
        assertEquals(disclosure.system, system)
        val sent = body.getValue("contents").jsonArray.map {
            val role = it.jsonObject.text("role")
            ChatTurn(if (role == "model") "assistant" else "user", it.jsonObject.getValue("parts").jsonArray[0].jsonObject.text("text"))
        }
        assertEquals(disclosure.turns, sent)
    }

    @Test
    fun theTextShowsTheRulesTheConversationAndTheFacts() {
        val text = CoachDisclosure.of(request()).text
        assertContains(text, COACH_PROMPT.trim())
        assertContains(text, "Hi coach")
        assertContains(text, "Hello!")
        assertContains(text, "Why was my week behind?")
        assertContains(text, "\"planned_km\": 30.0")
        assertContains(text, "Move the long run to week 5.")
        assertContains(text, "Write the answer in Dutch")
    }

    @Test
    fun theFactsHoldNoNamesDatesOrRoutes() {
        // What the screen promises: only plan numbers go out. The digest has no such field to fill in.
        val json = CoachDisclosure.of(request()).turns.last().text
        for (word in listOf("\"name\"", "\"date\"", "\"lat\"", "\"lon\"", "\"track\"", "\"notes\"")) assertFalse(json.contains(word), word)
    }

    @Test
    fun anUnansweredQuestionBeforeThisOneIsLeftOutOfBoth() {
        val dangling = history + ChatTurn("user", "Are you there?")
        val disclosure = CoachDisclosure.of(request(history = dangling))
        assertFalse(disclosure.text.contains("Are you there?"))
        assertEquals(3, disclosure.turns.size)
    }

    @Test
    fun anEmptyBoxStillGivesAPreview() {
        val preview = CoachDisclosure.preview(facts, history, "   ", "nl")
        assertContains(preview.turns.last().text, "Question: …")
        assertFailsWith<ReportError> { CoachDisclosure.of(request(question = "  ")) }
    }

    @Test
    fun aLongQuestionIsShownCutAsItIsSent() {
        val preview = CoachDisclosure.preview(facts, emptyList(), "q".repeat(5000), "en")
        val sent = preview.turns.last().text
        assertTrue(sent.contains("q".repeat(1000)))
        assertFalse(sent.contains("q".repeat(1001)))
    }
}
