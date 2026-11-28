package com.hushhush.explain.nvidia;

import com.hushhush.explain.Explanation;

/**
 * NOT_ATTEMPTED: the verdict is not eligible for model wording (deterministic text only, not a failure).
 * Result of one explanation request. explanation is always usable (deterministic text on any AI problem).
 * status tells the caller what really happened so a failed AI request is never silent.
 * reason is a short code such as no_api_key, timeout, http_429, bad_json, unsupported_number; never response content or the key.
 */
public record AiOutcome(Explanation explanation, Status status, String reason) {
    public enum Status { AI_OK, AI_CACHED, FALLBACK, NOT_ATTEMPTED }
}
