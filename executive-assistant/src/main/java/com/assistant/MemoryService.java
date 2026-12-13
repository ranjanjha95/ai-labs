package com.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.*;

@Service
public class MemoryService {

    private static final Logger log = LoggerFactory.getLogger(MemoryService.class);

    public record MemoryData(
            List<String> userPreferences,
            List<String> keyContacts,
            List<String> importantCommitments,
            List<String> recentContext
    ) {
        public MemoryData {
            userPreferences = userPreferences != null ? new ArrayList<>(userPreferences) : new ArrayList<>();
            keyContacts = keyContacts != null ? new ArrayList<>(keyContacts) : new ArrayList<>();
            importantCommitments = importantCommitments != null ? new ArrayList<>(importantCommitments) : new ArrayList<>();
            recentContext = recentContext != null ? new ArrayList<>(recentContext) : new ArrayList<>();
        }

        public static MemoryData empty() {
            return new MemoryData(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        }
    }

    private final File memoryFile;
    private final ObjectMapper mapper;
    private final LlmClient llmClient;
    private MemoryData currentMemory = MemoryData.empty();

    public MemoryService(
            @Value("${app.memory-path:./data/memory.json}") String memoryPath,
            ObjectMapper mapper,
            LlmClient llmClient
    ) {
        this.memoryFile = new File(memoryPath);
        this.mapper = mapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.llmClient = llmClient;
    }

    @PostConstruct
    public synchronized void load() {
        try {
            File parent = memoryFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();

            if (!memoryFile.exists()) {
                currentMemory = MemoryData.empty();
                save();
            } else {
                currentMemory = mapper.readValue(memoryFile, MemoryData.class);
            }
        } catch (IOException e) {
            log.error("Failed to load memory.json, starting empty", e);
            currentMemory = MemoryData.empty();
        }
    }

    public synchronized MemoryData getMemory() {
        return currentMemory;
    }

    public synchronized String getMemoryAsJson() {
        try {
            return mapper.writeValueAsString(currentMemory);
        } catch (IOException e) {
            return "{}";
        }
    }

    /**
     * Lightweight LLM call to extract only new/updated facts and merge cleanly without duplicates.
     */
    public synchronized void extractAndMerge(String userMessage, String assistantReply) {
        if (!llmClient.isConfigured()) return;

        String systemPrompt = """
                You extract durable personal facts from a conversation turn into JSON.
                Return ONLY valid JSON with these exact keys (arrays of short strings):
                {"userPreferences":[], "keyContacts":[], "importantCommitments":[], "recentContext":[]}
                Rules:
                - Include ONLY genuinely new or updated facts (preferences, people/emails, deadlines, active projects).
                - Do NOT repeat facts already in existing memory.
                - If nothing new is worth remembering, return empty arrays.
                - Output raw JSON only, no markdown fences.
                """;

        String prompt = "Existing memory:\n" + getMemoryAsJson()
                + "\n\nUser: " + userMessage
                + "\nAssistant: " + assistantReply;

        try {
            LlmClient.LlmResponse resp = llmClient.chat(
                    systemPrompt,
                    List.of(Map.of("role", "user", "content", prompt)),
                    List.of()
            );

            String json = resp.text().trim();
            if (json.startsWith("```")) {
                json = json.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("```$", "").trim();
            }

            MemoryData delta = mapper.readValue(json, MemoryData.class);
            boolean changed = mergeUnique(currentMemory.userPreferences(), delta.userPreferences())
                    | mergeUnique(currentMemory.keyContacts(), delta.keyContacts())
                    | mergeUnique(currentMemory.importantCommitments(), delta.importantCommitments())
                    | mergeUnique(currentMemory.recentContext(), delta.recentContext());

            // Keep recentContext bounded to the last 10 items
            if (currentMemory.recentContext().size() > 10) {
                currentMemory.recentContext().subList(0, currentMemory.recentContext().size() - 10).clear();
            }
            if (changed) save();
        } catch (Exception e) {
            log.debug("Memory extraction skipped: {}", e.getMessage());
        }
    }

    private boolean mergeUnique(List<String> target, List<String> additions) {
        if (additions == null || additions.isEmpty()) return false;
        boolean added = false;
        for (String item : additions) {
            if (item != null && !item.isBlank() && target.stream().noneMatch(e -> e.equalsIgnoreCase(item.trim()))) {
                target.add(item.trim());
                added = true;
            }
        }
        return added;
    }

    private void save() throws IOException {
        mapper.writeValue(memoryFile, currentMemory);
    }
}
