package com.assistant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);
    private static final int MAX_ITERATIONS = 6;

    private final LlmClient llmClient;
    private final List<ToolProvider> toolProviders;
    private final MemoryService memoryService;
    private final ZoneId zoneId;

    // Simple in-memory conversation history for this PoC
    private final List<Map<String, Object>> history = new ArrayList<>();

    public AgentService(
            LlmClient llmClient,
            List<ToolProvider> toolProviders,
            MemoryService memoryService,
            @Value("${app.timezone:Asia/Kolkata}") String timezone
    ) {
        this.llmClient = llmClient;
        this.toolProviders = toolProviders;
        this.memoryService = memoryService;
        this.zoneId = ZoneId.of(timezone);
    }

    public synchronized String chat(String userMessage) {
        history.add(Map.of("role", "user", "content", userMessage));

        List<ToolProvider.ToolDefinition> allTools = toolProviders.stream()
                .flatMap(p -> p.getToolDefinitions().stream())
                .toList();

        String systemPrompt = buildSystemPrompt();
        String finalReply = "I reached the maximum number of tool steps without a final answer.";

        for (int step = 0; step < MAX_ITERATIONS; step++) {
            LlmClient.LlmResponse response = llmClient.chat(systemPrompt, history, allTools);

            // Append assistant message (raw content blocks preserve both text and tool_use)
            history.add(Map.of("role", "assistant", "content", response.rawContentBlocks()));

            if (!response.hasToolCalls()) {
                finalReply = response.text();
                break;
            }

            // Execute each requested tool and return tool_result blocks
            List<Map<String, Object>> toolResults = new ArrayList<>();
            for (LlmClient.ToolCall call : response.toolCalls()) {
                log.info("Executing tool: {} with args: {}", call.name(), call.input());
                String output = dispatchTool(call.name(), call.input());
                toolResults.add(Map.of(
                        "type", "tool_result",
                        "tool_use_id", call.id(),
                        "content", output
                ));
            }
            history.add(Map.of("role", "user", "content", toolResults));
        }

        // Update persistent memory after the turn completes
        memoryService.extractAndMerge(userMessage, finalReply);
        return finalReply;
    }

    public synchronized void clearHistory() {
        history.clear();
    }

    private String dispatchTool(String toolName, Map<String, Object> args) {
        return toolProviders.stream()
                .filter(p -> p.supports(toolName))
                .findFirst()
                .map(p -> p.execute(toolName, args))
                .orElse("{\"error\": \"No provider found for tool: " + toolName + "\"}");
    }

    private String buildSystemPrompt() {
        ZonedDateTime now = ZonedDateTime.now(zoneId);
        String formattedNow = now.format(DateTimeFormatter.ofPattern("EEEE, yyyy-MM-dd HH:mm:ss z (XXX)"));

        return """
                You are a sharp, concise AI Executive Assistant managing the user's Google Calendar and Gmail.

                Current Date & Time: %s
                Timezone: %s

                Persistent User Memory:
                %s

                Rules:
                1. Always resolve relative dates ("today", "tomorrow at 3 PM", "next Monday") using the exact Current Date & Time and Timezone above, formatted as RFC3339 (e.g., 2026-12-14T15:00:00+05:30).
                2. SAFETY CONFIRMATION: Before calling tools to SEND an email, TRASH an email, or DELETE a calendar event, you MUST first summarize the exact action (recipient/subject or event title/time) and ask the user for explicit confirmation. Only execute after they confirm.
                3. Never fabricate calendar events, emails, or tool results. Always report actual API responses or clear error messages.
                4. For updates or deletions, search/list first to get the exact eventId or messageId so you never create duplicates.
                """.formatted(formattedNow, zoneId.getId(), memoryService.getMemoryAsJson());
    }
}
