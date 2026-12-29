package com.example.agent.telemetry;

import io.opentelemetry.api.trace.Span;

/**
 * Writes prompt, completion and tool payloads to a span only when content capture is on.
 * In production, set AGENT_CAPTURE_CONTENT=false to keep message text out of traces
 * entirely; model, timings, token counts and tool names are still recorded.
 */
public final class SpanContent {

    private SpanContent() {
    }

    public static void put(Span span, boolean enabled, String key, String value) {
        if (enabled && value != null) {
            span.setAttribute(key, value);
        }
    }
}
