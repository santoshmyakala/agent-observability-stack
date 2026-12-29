package com.example.agent.agent;

import java.util.List;

/**
 * What the API returns. traceId lets you jump straight to the trace
 * in Jaeger, Langfuse, Opik, MLflow or Laminar.
 */
public record AgentResponse(
        String answer,
        List<String> toolsUsed,
        int steps,
        long inputTokens,
        long outputTokens,
        String traceId) {
}
