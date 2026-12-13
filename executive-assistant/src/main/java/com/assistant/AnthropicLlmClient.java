package com.assistant;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AnthropicLlmClient implements LlmClient {

    private final RestClient restClient;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;
    private final int maxTokens;

    public AnthropicLlmClient(
            ObjectMapper mapper,
            @Value("${app.anthropic.api-key}") String apiKey,
            @Value("${app.anthropic.model}") String model,
            @Value("${app.anthropic.base-url}") String baseUrl,
            @Value("${app.anthropic.max-tokens:2048}") int maxTokens
    ) {
        this.mapper = mapper;
        this.apiKey = apiKey;
        this.model = model;
        this.maxTokens = maxTokens;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("anthropic-version", "2023-06-01")
                .defaultHeader("content-type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public LlmResponse chat(String systemPrompt, List<Map<String, Object>> messages, List<ToolProvider.ToolDefinition> tools) {
        if (!isConfigured()) {
            throw new IllegalStateException("ANTHROPIC_API_KEY is not set.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_tokens", maxTokens);
        body.put("system", systemPrompt);
        body.put("messages", messages);

        if (tools != null && !tools.isEmpty()) {
            List<Map<String, Object>> toolSchemas = tools.stream().map(t -> Map.<String, Object>of(
                    "name", t.name(),
                    "description", t.description(),
                    "input_schema", t.inputSchema()
            )).toList();
            body.put("tools", toolSchemas);
        }

        String rawJson = restClient.post()
                .header("x-api-key", apiKey)
                .body(body)
                .retrieve()
                .body(String.class);

        return parseResponse(rawJson);
    }

    private LlmResponse parseResponse(String rawJson) {
        try {
            JsonNode root = mapper.readTree(rawJson);
            String stopReason = root.path("stop_reason").asText("");
            StringBuilder textBuilder = new StringBuilder();
            List<ToolCall> toolCalls = new ArrayList<>();
            List<Map<String, Object>> rawBlocks = new ArrayList<>();

            for (JsonNode block : root.path("content")) {
                rawBlocks.add(mapper.convertValue(block, new TypeReference<>() {}));
                String type = block.path("type").asText();

                if ("text".equals(type)) {
                    if (!textBuilder.isEmpty()) textBuilder.append("\n");
                    textBuilder.append(block.path("text").asText());
                } else if ("tool_use".equals(type)) {
                    String id = block.path("id").asText();
                    String name = block.path("name").asText();
                    Map<String, Object> input = mapper.convertValue(block.path("input"), new TypeReference<>() {});
                    toolCalls.add(new ToolCall(id, name, input != null ? input : Map.of()));
                }
            }

            return new LlmResponse(textBuilder.toString(), toolCalls, rawBlocks, stopReason);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Anthropic response: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String providerName() {
        return "Anthropic (" + model + ")";
    }
}
