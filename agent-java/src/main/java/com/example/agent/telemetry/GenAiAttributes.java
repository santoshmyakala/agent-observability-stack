package com.example.agent.telemetry;

import io.opentelemetry.api.common.AttributeKey;

import java.util.List;

/**
 * Attribute names from the OpenTelemetry GenAI semantic conventions,
 * plus a few vendor keys that make the Langfuse UI show nicer input/output panels.
 * Other backends simply keep the extra keys as span attributes.
 */
public final class GenAiAttributes {

    private GenAiAttributes() {
    }

    // --- operation & model
    public static final String OPERATION_NAME = "gen_ai.operation.name";
    public static final String PROVIDER_NAME = "gen_ai.provider.name";
    /** Older name for the provider; still read by several backends. */
    public static final String SYSTEM = "gen_ai.system";
    public static final String REQUEST_MODEL = "gen_ai.request.model";
    public static final String RESPONSE_MODEL = "gen_ai.response.model";
    public static final String RESPONSE_ID = "gen_ai.response.id";
    public static final AttributeKey<List<String>> FINISH_REASONS =
            AttributeKey.stringArrayKey("gen_ai.response.finish_reasons");

    // --- usage
    public static final String USAGE_INPUT_TOKENS = "gen_ai.usage.input_tokens";
    public static final String USAGE_OUTPUT_TOKENS = "gen_ai.usage.output_tokens";

    // --- content (JSON strings)
    public static final String INPUT_MESSAGES = "gen_ai.input.messages";
    public static final String OUTPUT_MESSAGES = "gen_ai.output.messages";

    // --- agent
    public static final String AGENT_NAME = "gen_ai.agent.name";
    public static final String CONVERSATION_ID = "gen_ai.conversation.id";

    // --- tools
    public static final String TOOL_NAME = "gen_ai.tool.name";
    public static final String TOOL_CALL_ID = "gen_ai.tool.call.id";
    public static final String TOOL_TYPE = "gen_ai.tool.type";
    public static final String TOOL_CALL_ARGUMENTS = "gen_ai.tool.call.arguments";
    public static final String TOOL_CALL_RESULT = "gen_ai.tool.call.result";

    // --- session / user (generic keys read by Langfuse, Opik and Laminar)
    public static final String SESSION_ID = "session.id";
    public static final String USER_ID = "user.id";

    // --- Langfuse-specific helpers
    public static final String LANGFUSE_OBSERVATION_TYPE = "langfuse.observation.type";
    public static final String LANGFUSE_OBSERVATION_INPUT = "langfuse.observation.input";
    public static final String LANGFUSE_OBSERVATION_OUTPUT = "langfuse.observation.output";
    public static final String LANGFUSE_SESSION_ID = "langfuse.session.id";
    public static final String LANGFUSE_USER_ID = "langfuse.user.id";
    public static final String LANGFUSE_TRACE_NAME = "langfuse.trace.name";
}
