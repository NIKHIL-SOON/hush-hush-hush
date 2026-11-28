package com.hushhush.explain.nvidia;

/**
 * Result of a question about a whole analysed run. answer is null unless status is AI_OK or AI_CACHED; on any other status the
 * caller shows its own deterministic run summary and the visible reason. The answer is AI-generated text that passed
 * format, citation, number and wording checks. That does not prove it answers the question correctly.
 * reason is a fixed code (never response content, never the question, never the key).
 */
public record RunAnswer(String answer, AiOutcome.Status status, String reason) {
    public boolean hasAnswer() { return answer != null; }
}
