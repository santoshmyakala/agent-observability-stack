package com.example.agent.agent;

import com.example.agent.llm.ChatResult;
import com.example.agent.llm.LlmClient;
import com.example.agent.llm.LlmProperties;
import com.example.agent.telemetry.GenAiAttributes;
import com.example.agent.telemetry.SpanContent;
import com.example.agent.tools.BankingTools;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * A tool-calling agent loop: ask the LLM, run any tools it requests,
 * feed the results back, repeat until it answers or maxSteps is reached.
 *
 * Trace shape (the same in every backend):
 *
 *   invoke_agent banking-agent          (root, one per user request)
 *   ├── chat llama3.2                    (LLM call #1, asks for a tool)
 *   ├── execute_tool get_account_balance
 *   └── chat llama3.2                    (LLM call #2, final answer)
 */
@Service
public class BankingAgent {

    public static final String AGENT_NAME = "banking-agent";

    private static final Logger log = LoggerFactory.getLogger(BankingAgent.class);

    private static final String SYSTEM_PROMPT = """
            You are a helpful banking assistant for a demo bank.
            The signed-in user owns accounts ACC-1001 (SEK) and ACC-2002 (EUR).
            Use the tools to look up balances and transactions or to convert currency.
            Never invent numbers: if a tool returns an error, say so.
            Keep answers short and friendly.
            """;

    private final LlmClient llm;
    private final LlmProperties props;
    private final BankingTools tools;
    private final ObjectMapper json;
    private final Tracer tracer;

    public BankingAgent(LlmClient llm, LlmProperties props, BankingTools tools, ObjectMapper json, OpenTelemetry otel) {
        this.llm = llm;
        this.props = props;
        this.tools = tools;
        this.json = json;
        this.tracer = otel.getTracer("banking-agent");
    }

    public AgentResponse run(String sessionId, String userId, String userMessage) {
        Span root = tracer.spanBuilder("invoke_agent " + AGENT_NAME)
                .setSpanKind(SpanKind.INTERNAL)
                .setAttribute(GenAiAttributes.OPERATION_NAME, "invoke_agent")
                .setAttribute(GenAiAttributes.AGENT_NAME, AGENT_NAME)
                .setAttribute(GenAiAttributes.PROVIDER_NAME, props.provider())
                .setAttribute(GenAiAttributes.REQUEST_MODEL, props.model())
                .setAttribute(GenAiAttributes.CONVERSATION_ID, sessionId)
                .setAttribute(GenAiAttributes.SESSION_ID, sessionId)
                .setAttribute(GenAiAttributes.USER_ID, userId)
                .setAttribute(GenAiAttributes.LANGFUSE_SESSION_ID, sessionId)
                .setAttribute(GenAiAttributes.LANGFUSE_USER_ID, userId)
                .setAttribute(GenAiAttributes.LANGFUSE_TRACE_NAME, AGENT_NAME)
                .setAttribute(GenAiAttributes.LANGFUSE_OBSERVATION_TYPE, "agent")
                .startSpan();
        boolean capture = props.captureContent();
        SpanContent.put(root, capture, GenAiAttributes.LANGFUSE_OBSERVATION_INPUT, userMessage);

        try (Scope ignored = root.makeCurrent()) {
            List<ObjectNode> messages = new ArrayList<>();
            messages.add(message("system", SYSTEM_PROMPT));
            messages.add(message("user", userMessage));

            ArrayNode toolDefs = tools.definitions();
            List<String> toolsUsed = new ArrayList<>();
            long inTokens = 0;
            long outTokens = 0;

            for (int step = 1; step <= props.maxSteps(); step++) {
                ChatResult result = llm.chat(messages, toolDefs);
                inTokens += result.inputTokens();
                outTokens += result.outputTokens();

                if (!result.hasToolCalls()) {
                    String answer = result.content();
                    SpanContent.put(root, capture, GenAiAttributes.LANGFUSE_OBSERVATION_OUTPUT, answer);
                    root.setAttribute(GenAiAttributes.USAGE_INPUT_TOKENS, inTokens);
                    root.setAttribute(GenAiAttributes.USAGE_OUTPUT_TOKENS, outTokens);
                    root.setAttribute("agent.steps", step);
                    return new AgentResponse(answer, toolsUsed, step, inTokens, outTokens,
                            root.getSpanContext().getTraceId());
                }

                // Echo the assistant's tool request back into the conversation, then run each tool.
                messages.add((ObjectNode) result.message().deepCopy());
                for (JsonNode call : result.message().path("tool_calls")) {
                    String name = call.path("function").path("name").asText();
                    String callId = call.path("id").asText("call-" + step + "-" + toolsUsed.size());
                    JsonNode args = parseArguments(call.path("function").path("arguments"));
                    String output = runTool(name, callId, args);
                    toolsUsed.add(name);

                    ObjectNode toolMsg = message("tool", output);
                    toolMsg.put("tool_call_id", callId);
                    toolMsg.put("name", name);
                    messages.add(toolMsg);
                }
            }

            String answer = "Sorry, I could not finish that request within " + props.maxSteps() + " steps.";
            SpanContent.put(root, capture, GenAiAttributes.LANGFUSE_OBSERVATION_OUTPUT, answer);
            root.setAttribute("agent.max_steps_reached", true);
            root.setStatus(StatusCode.ERROR, "max steps reached");
            return new AgentResponse(answer, toolsUsed, props.maxSteps(), inTokens, outTokens,
                    root.getSpanContext().getTraceId());
        } catch (RuntimeException e) {
            root.recordException(e);
            root.setStatus(StatusCode.ERROR, String.valueOf(e.getMessage()));
            root.setAttribute("error.type", e.getClass().getName());
            log.error("Agent run failed", e);
            throw e;
        } finally {
            root.end();
        }
    }

    private String runTool(String name, String callId, JsonNode args) {
        Span span = tracer.spanBuilder("execute_tool " + name)
                .setSpanKind(SpanKind.INTERNAL)
                .setAttribute(GenAiAttributes.OPERATION_NAME, "execute_tool")
                .setAttribute(GenAiAttributes.TOOL_NAME, name)
                .setAttribute(GenAiAttributes.TOOL_CALL_ID, callId)
                .setAttribute(GenAiAttributes.TOOL_TYPE, "function")
                .setAttribute(GenAiAttributes.LANGFUSE_OBSERVATION_TYPE, "tool")
                .startSpan();
        boolean capture = props.captureContent();
        SpanContent.put(span, capture, GenAiAttributes.TOOL_CALL_ARGUMENTS, args.toString());
        SpanContent.put(span, capture, GenAiAttributes.LANGFUSE_OBSERVATION_INPUT, args.toString());
        try (Scope ignored = span.makeCurrent()) {
            String output = tools.execute(name, args);
            SpanContent.put(span, capture, GenAiAttributes.TOOL_CALL_RESULT, output);
            SpanContent.put(span, capture, GenAiAttributes.LANGFUSE_OBSERVATION_OUTPUT, output);
            if (output.contains("\"error\"")) {
                span.setStatus(StatusCode.ERROR, "tool returned an error");
            }
            return output;
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR, String.valueOf(e.getMessage()));
            return "{\"error\":\"tool failed: " + e.getClass().getSimpleName() + "\"}";
        } finally {
            span.end();
        }
    }

    /** OpenAI returns arguments as a JSON string; some servers return an object. Accept both. */
    private JsonNode parseArguments(JsonNode raw) {
        if (raw.isObject()) {
            return raw;
        }
        try {
            return json.readTree(raw.asText("{}"));
        } catch (Exception e) {
            return json.createObjectNode();
        }
    }

    private ObjectNode message(String role, String content) {
        ObjectNode m = json.createObjectNode();
        m.put("role", role);
        m.put("content", content);
        return m;
    }
}
