package nl.tufein.openconnect.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.tufein.openconnect.core.reports.ChatTurn
import nl.tufein.openconnect.core.reports.CoachDisclosure
import nl.tufein.openconnect.core.reports.CoachFacts
import nl.tufein.openconnect.core.reports.CoachService
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.core.reports.TokenUsage
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** One line of the conversation. [usage] is what an answer cost in tokens, when the provider said (v1.28.0). */
data class CoachMessage(
    val role: String,
    val text: String,
    val provider: String? = null,
    val model: String? = null,
    val usage: TokenUsage? = null,
)

data class CoachUi(
    val messages: List<CoachMessage> = emptyList(),
    val busy: Boolean = false,
    /** False while only the offline reports are available: the coach needs an AI key. */
    val canAsk: Boolean = false,
    val error: String? = null,
) {
    /** Everything the answers of this chat cost, or null while none of them said (v1.28.0). */
    val usage: TokenUsage? get() = messages.mapNotNull { it.usage }.reduceOrNull { total, next -> total + next }
}

/**
 * The read-only conversation on the Coach screen. It lives only in memory: closing the app ends it. Each question
 * goes to the active AI provider with the current bounded plan facts supplied by the app; one question at a time.
 */
class CoachController(
    private val ai: AiController,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val facts: () -> CoachFacts = { CoachFacts() },
) {
    private val service = CoachService(facts)
    private val busy = AtomicBoolean(false)

    /** Bumped by [clear] so an answer that arrives afterwards is dropped. */
    private val generation = AtomicInteger(0)

    private val _state = MutableStateFlow(CoachUi(canAsk = ai.active() != ActiveAi.TEMPLATE))
    val state: StateFlow<CoachUi> = _state.asStateFlow()

    /** Looks at the AI settings again, for example after a key was added or removed. */
    fun refresh() = _state.update { it.copy(canAsk = ai.active() != ActiveAi.TEMPLATE) }

    fun ask(question: String) {
        val text = question.trim()
        if (text.isEmpty() || ai.active() == ActiveAi.TEMPLATE) return
        if (!busy.compareAndSet(false, true)) return
        val mine = generation.get()
        val history = _state.value.messages.map { ChatTurn(it.role, it.text) }
        _state.update { it.copy(messages = it.messages + CoachMessage("user", text), busy = true, error = null, canAsk = true) }
        scope.launch(io) {
            var answer: CoachMessage? = null
            var failure: String? = null
            try {
                val result = service.ask(text, history, ai.provider(), ai.language)
                answer = CoachMessage("assistant", result.text, result.provider, result.model, result.usage)
            } catch (e: ReportError) {
                failure = e.message ?: "The coach could not answer"
            } catch (e: CancellationException) {
                busy.set(false)
                throw e
            } catch (e: Exception) {
                failure = e.message ?: "The coach could not answer"
            }
            if (generation.get() == mine) {
                _state.update { ui ->
                    ui.copy(
                        messages = if (answer != null) ui.messages + answer else ui.messages,
                        busy = false,
                        error = failure,
                    )
                }
            }
            busy.set(false)
        }
    }

    /**
     * Exactly what the next question would send to the AI, with [question] as typed so far (v1.22.0, F2). It uses the same
     * facts, history and language as [ask], and the same functions the providers use to build the request.
     */
    fun disclosure(question: String): CoachDisclosure =
        CoachDisclosure.preview(facts(), _state.value.messages.map { ChatTurn(it.role, it.text) }, question, ai.language)

    /** Starts a new conversation. An answer that was still on its way is dropped. */
    fun clear() {
        generation.incrementAndGet()
        _state.update { CoachUi(canAsk = ai.active() != ActiveAi.TEMPLATE) }
    }
}
