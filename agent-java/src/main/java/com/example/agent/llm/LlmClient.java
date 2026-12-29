package com.example.agent.llm;

import com.example.agent.telemetry.GenAiAttributes;
import com.example.agent.telemetry.SpanContent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.List;

/**
 * Minimal client for the OpenAI-compatible /chat/completions API.
 * Every call is wrapped in a "chat {model}" span that follows the
 * OpenTelemetry GenAI semantic conventions, so Langfuse, Opik, MLflow,
 * Laminar and Jaeger all show model, tokens, input and output.
 */
@Component
public class LlmClient {

    private final RestClient http;
    private final LlmProperties props;
    private final ObjectMapper json;
    private final Tracer tracer;

    public LlmClient(RestClient.Builder builder, LlmProperties props, ObjectMapper json, OpenTelemetry otel) {
        this.props = props;
        this.json = json;
        this.tracer = otel.getTracer("banking-agent.llm");
        RestClient.Builder b = builder.baseUrl(props.baseUrl());
        if (StringUtils.hasText(props.apiKey())) {
            b = b.defaultHeader("Authorization", "Bearer " + props.apiKey());
        }
        this.http = b.build();
    }

    public ChatResult chat(List<ObjectNode> messages, ArrayNode tools) {
        Span span = tracer.spanBuilder("chat " + props.model())
                .setSpanKind(SpanKind.CLIENT)
                .setAttribute(GenAiAttributes.OPERATION_NAME, "chat")
                .setAttribute(GenAiAttributes.PROVIDER_NAME, props.provider())
                .setAttribute(GenAiAttributes.SYSTEM, props.provider())
                .setAttribute(GenAiAttributes.REQUEST_MODEL, props.model())
                .setAttribute(GenAiAttributes.LANGFUSE_OBSERVATION_TYPE, "generation")
                .startSpan();

        try (Scope ignored = span.makeCurrent()) {
            ObjectNode body = json.createObjectNode();
            body.put("model", props.model());
            body.put("temperature", 0.2);
            ArrayNode msgs = body.putArray("messages");
            messages.forEach(msgs::add);
            if (tools != null && !tools.isEmpty()) {
                body.set("tools", tools);
            }

            String inputJson = json.writeValueAsString(msgs);
            SpanContent.put(span, props.captureContent(), GenAiAttributes.INPUT_MESSAGES, inputJson);
            SpanContent.put(span, props.captureContent(), GenAiAttributes.LANGFUSE_OBSERVATION_INPUT, inputJson);

            JsonNode response = http.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            if (response == null) {
                throw new IllegalStateException("Empty response from LLM");
            }

            JsonNode choice = response.path("choices").path(0);
            JsonNode message = choice.path("message");
            String finishReason = choice.path("finish_reason").asText("unknown");
            long inTok = response.path("usage").path("prompt_tokens").asLong(0);
            long outTok = response.path("usage").path("completion_tokens").asLong(0);

            String outputJson = json.writeValueAsString(json.createArrayNode().add(message));
            span.setAttribute(GenAiAttributes.RESPONSE_MODEL, response.path("model").asText(props.model()));
            span.setAttribute(GenAiAttributes.RESPONSE_ID, response.path("id").asText(""));
            span.setAttribute(GenAiAttributes.FINISH_REASONS, List.of(finishReason));
            span.setAttribute(GenAiAttributes.USAGE_INPUT_TOKENS, inTok);
            span.setAttribute(GenAiAttributes.USAGE_OUTPUT_TOKENS, outTok);
            SpanContent.put(span, props.captureContent(), GenAiAttributes.OUTPUT_MESSAGES, outputJson);
            SpanContent.put(span, props.captureContent(), GenAiAttributes.LANGFUSE_OBSERVATION_OUTPUT, outputJson);

            return new ChatResult(message, finishReason, inTok, outTok);
        } catch (Exception e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR, e.getMessage() == null ? "LLM call failed" : e.getMessage());
            span.setAttribute("error.type", e.getClass().getName());
            throw (e instanceof RuntimeException re) ? re : new IllegalStateException(e);
        } finally {
            span.end();
        }
    }
}
