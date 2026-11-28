package com.hushhush.explain;

/** Implemented by the deterministic templates (always available) and by the NVIDIA adapter (optional). */
public interface Explainer {
    Explanation explain(ExplainInput input);
}
