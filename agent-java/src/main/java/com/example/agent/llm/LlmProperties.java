package com.example.agent.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for any OpenAI-compatible chat completions API
 * (Ollama, OpenAI, Azure OpenAI, vLLM, LM Studio ...).
 *
 * @param baseUrl  e.g. http://ollama:11434/v1 or https://api.openai.com/v1
 * @param apiKey   API key; Ollama ignores it
 * @param model    model name, e.g. llama3.2 or gpt-4o-mini
 * @param provider value for the gen_ai.provider.name attribute, e.g. ollama or openai
 * @param maxSteps maximum LLM round-trips per user request (guards against tool loops)
 * @param captureContent record prompts, completions and tool payloads on spans (turn off in production)
 */
@ConfigurationProperties(prefix = "llm")
public record LlmProperties(String baseUrl, String apiKey, String model, String provider, int maxSteps,
                            boolean captureContent) {
}
