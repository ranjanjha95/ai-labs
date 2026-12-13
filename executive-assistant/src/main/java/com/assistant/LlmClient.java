package com.assistant;

import java.util.List;
import java.util.Map;

/**
 * AI Provider Agnostic interface.
 * Swap Anthropic for OpenAI or Gemini by adding a new @Component implementing this interface.
 */
public interface LlmClient {

    LlmResponse chat(String systemPrompt, List<Map<String, Object>> messages, List<ToolProvider.ToolDefinition> tools);

    boolean isConfigured();

    String providerName();

    record ToolCall(String id, String name, Map<String, Object> input) {}

    record LlmResponse(
            String text,
            List<ToolCall> toolCalls,
            List<Map<String, Object>> rawContentBlocks,
            String stopReason
    ) {
        public boolean hasToolCalls() {
            return toolCalls != null && !toolCalls.isEmpty();
        }
    }
}
