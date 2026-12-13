package com.assistant;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@Primary
public class GeminiLlmClient implements LlmClient {

    private final RestClient restClient;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;

    public GeminiLlmClient(
            ObjectMapper mapper,
            @Value("${app.gemini.api-key:}") String apiKey,
            @Value("${app.gemini.model:gemini-4-hydrogen}") String model
    ) {
        this.mapper = mapper;
        this.apiKey = apiKey;
        this.model = model;
        this.restClient = RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com/v1beta")
                .defaultHeader("content-type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public LlmResponse chat(
            String systemPrompt,
            List<Map<String, Object>> messages,
            List<ToolProvider.ToolDefinition> tools
    ) {
        if (!isConfigured()) {
            throw new IllegalStateException("GEMINI_API_KEY is not set.");
        }

        Map<String, Object> body = new LinkedHashMap<>();

        if (systemPrompt != null && !systemPrompt.isBlank()) {
            body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
        }

        body.put("contents", toGeminiContents(messages));

        if (tools != null && !tools.isEmpty()) {
            List<Map<String, Object>> declarations = tools.stream().map(t -> Map.<String, Object>of(
                    "name", t.name(),
                    "description", t.description(),
                    "parameters", t.inputSchema()
            )).toList();
            body.put("tools", List.of(Map.of("functionDeclarations", declarations)));
        }

        String rawJson = restClient.post()
                .uri("/models/{model}:generateContent", model)
                .header("x-goog-api-key", apiKey)
                .body(body)
                .retrieve()
                .body(String.class);

        return parseResponse(rawJson);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> toGeminiContents(List<Map<String, Object>> messages) {
        List<Map<String, Object>> contents = new ArrayList<>();

        for (Map<String, Object> msg : messages) {
            String role = "assistant".equals(msg.get("role")) ? "model" : "user";
            Object content = msg.get("content");

            if (content instanceof String text) {
                contents.add(Map.of("role", role, "parts", List.of(Map.of("text", text))));
            } else if (content instanceof List<?> blocks) {
                List<Map<String, Object>> parts = new ArrayList<>();
                for (Object item : blocks) {
                    if (!(item instanceof Map<?, ?> rawMap)) continue;
                    Map<String, Object> block = (Map<String, Object>) rawMap;

                    if ("tool_result".equals(block.get("type"))) {
                        String toolUseId = String.valueOf(block.get("tool_use_id"));
                        String toolName = toolUseId.contains("::")
                                ? toolUseId.substring(0, toolUseId.indexOf("::"))
                                : toolUseId;
                        parts.add(Map.of(
                                "functionResponse", Map.of(
                                        "name", toolName,
                                        "response", Map.of("result", String.valueOf(block.get("content")))
                                )
                        ));
                    } else {
                        parts.add(block);
                    }
                }
                if (!parts.isEmpty()) {
                    contents.add(Map.of("role", role, "parts", parts));
                }
            }
        }
        return contents;
    }

    private LlmResponse parseResponse(String rawJson) {
        try {
            JsonNode root = mapper.readTree(rawJson);
            JsonNode candidate = root.path("candidates").path(0);
            String finishReason = candidate.path("finishReason").asText("");
            JsonNode partsNode = candidate.path("content").path("parts");

            StringBuilder textBuilder = new StringBuilder();
            List<ToolCall> toolCalls = new ArrayList<>();
            List<Map<String, Object>> rawParts = new ArrayList<>();

            int callIdx = 0;
            for (JsonNode part : partsNode) {
                rawParts.add(mapper.convertValue(part, new TypeReference<>() {}));

                if (part.has("text") && !part.path("thought").asBoolean(false)) {
                    if (!textBuilder.isEmpty()) textBuilder.append("\n");
                    textBuilder.append(part.path("text").asText());
                }
                if (part.has("functionCall")) {
                    JsonNode fc = part.path("functionCall");
                    String name = fc.path("name").asText();
                    Map<String, Object> args = mapper.convertValue(fc.path("args"), new TypeReference<>() {});
                    toolCalls.add(new ToolCall(name + "::" + (callIdx++), name, args != null ? args : Map.of()));
                }
            }

            return new LlmResponse(textBuilder.toString(), toolCalls, rawParts, finishReason);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Gemini response: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String providerName() {
        return "Gemini (" + model + ")";
    }
}
