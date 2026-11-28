package nl.tufein.openconnect.core.reports

/**
 * Exactly what one coach question sends to Claude or Gemini (v1.22.0): the rules the coach is given, and every
 * message of the conversation, the last one holding the question with the plan facts as JSON.
 *
 * It is built by the same functions the providers use ([COACH_PROMPT] and [coachTurns]), so the preview cannot say
 * one thing while the request says another; `CoachDisclosureTest` checks the bytes of a real request against it.
 */
data class CoachDisclosure(val system: String, val turns: List<ChatTurn>) {
    /** The whole thing as one readable text, for showing on screen. */
    val text: String
        get() = buildString {
            append(system.trim())
            for (turn in turns) {
                append("\n\n— ")
                append(if (turn.role == "assistant") "coach" else "you")
                append(" —\n")
                append(turn.text.trim())
            }
        }

    companion object {
        /** The request for [request] as the AI providers send it. Throws [ReportError] for a blank question, as sending would. */
        fun of(request: CoachRequest): CoachDisclosure = CoachDisclosure(COACH_PROMPT, coachTurns(request))

        /**
         * The preview before a question is typed or sent: the same request with [question] as it is so far. An empty
         * box shows a "…" in its place, so the preview is never blocked by a blank question.
         */
        fun preview(facts: CoachFacts, history: List<ChatTurn>, question: String, language: String): CoachDisclosure =
            of(CoachRequest(question.ifBlank { "…" }, history, facts, language))
    }
}
