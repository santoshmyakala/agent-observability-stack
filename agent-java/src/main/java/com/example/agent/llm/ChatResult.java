package com.example.agent.llm;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One LLM response.
 *
 * @param message      the assistant message (may contain tool_calls)
 * @param finishReason e.g. stop or tool_calls
 * @param inputTokens  prompt tokens reported by the provider
 * @param outputTokens completion tokens reported by the provider
 */
public record ChatResult(JsonNode message, String finishReason, long inputTokens, long outputTokens) {

    public boolean hasToolCalls() {
        JsonNode calls = message.path("tool_calls");
        return calls.isArray() && !calls.isEmpty();
    }

    public String content() {
        return message.path("content").asText("");
    }
}
