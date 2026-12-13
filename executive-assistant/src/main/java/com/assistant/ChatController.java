package com.assistant;

import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class ChatController {

    private final AgentService agentService;
    private final MemoryService memoryService;
    private final BriefService briefService;
    private final GoogleAuthConfig googleAuth;
    private final LlmClient llmClient;

    public ChatController(
            AgentService agentService,
            MemoryService memoryService,
            BriefService briefService,
            GoogleAuthConfig googleAuth,
            LlmClient llmClient
    ) {
        this.agentService = agentService;
        this.memoryService = memoryService;
        this.briefService = briefService;
        this.googleAuth = googleAuth;
        this.llmClient = llmClient;
    }

    public record ChatRequest(String message) {}

    @PostMapping("/chat")
    public Map<String, Object> chat(@RequestBody ChatRequest req) {
        String reply = agentService.chat(req.message());
        return Map.of("reply", reply, "memory", memoryService.getMemory());
    }

    @PostMapping("/chat/clear")
    public Map<String, String> clearChat() {
        agentService.clearHistory();
        return Map.of("status", "cleared");
    }

    @GetMapping("/memory")
    public MemoryService.MemoryData getMemory() {
        return memoryService.getMemory();
    }

    @PostMapping("/brief")
    public Map<String, Object> runBriefNow() {
        return briefService.generateAndSendBrief();
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of(
                "googleConnected", googleAuth.isConnected(),
                "googleError", googleAuth.getAuthError() != null ? googleAuth.getAuthError() : "",
                "llmConfigured", llmClient.isConfigured(),
                "llmProvider", llmClient.providerName()
        );
    }
}
