package com.assistant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

@Service
public class BriefService {

    private static final Logger log = LoggerFactory.getLogger(BriefService.class);

    private final CalendarToolProvider calendarTool;
    private final GmailToolProvider gmailTool;
    private final MemoryService memoryService;
    private final LlmClient llmClient;
    private final String userEmail;
    private final ZoneId zoneId;

    public BriefService(
            CalendarToolProvider calendarTool,
            GmailToolProvider gmailTool,
            MemoryService memoryService,
            LlmClient llmClient,
            @Value("${app.user-email:}") String userEmail,
            @Value("${app.timezone:Asia/Kolkata}") String timezone
    ) {
        this.calendarTool = calendarTool;
        this.gmailTool = gmailTool;
        this.memoryService = memoryService;
        this.llmClient = llmClient;
        this.userEmail = userEmail;
        this.zoneId = ZoneId.of(timezone);
    }

    @Scheduled(cron = "0 0 9 * * *", zone = "${app.timezone:Asia/Kolkata}")
    public void scheduledMorningBrief() {
        log.info("Running scheduled 9:00 AM Morning Brief...");
        generateAndSendBrief();
    }

    public Map<String, Object> generateAndSendBrief() {
        String todayEvents = calendarTool.execute("list_events", Map.of());
        String recentEmails = gmailTool.execute("search_emails", Map.of("query", "is:unread OR newer_than:1d", "maxResults", 10));
        String memory = memoryService.getMemoryAsJson();

        String systemPrompt = """
                You are an executive assistant writing a concise, actionable Morning Brief email.
                Format cleanly in plain text with three sections:
                1. TODAY'S MEETINGS (times in local timezone)
                2. IMPORTANT EMAILS (sender + action needed)
                3. PRIORITIES & REMINDERS (based on memory and commitments)
                Keep it crisp and scannable.
                """;

        String userPrompt = "Date: " + LocalDate.now(zoneId) + " (" + zoneId + ")\n\n"
                + "Calendar Events Today:\n" + todayEvents + "\n\n"
                + "Recent/Unread Emails:\n" + recentEmails + "\n\n"
                + "Memory:\n" + memory;

        LlmClient.LlmResponse response = llmClient.chat(
                systemPrompt,
                List.of(Map.of("role", "user", "content", userPrompt)),
                List.of()
        );

        String briefText = response.text();
        String emailStatus = "skipped (USER_EMAIL not configured)";

        if (userEmail != null && !userEmail.isBlank()) {
            emailStatus = gmailTool.execute("send_or_draft_email", Map.of(
                    "action", "send",
                    "to", userEmail,
                    "subject", "Morning Executive Brief — " + LocalDate.now(zoneId),
                    "body", briefText
            ));
        }

        return Map.of("brief", briefText, "emailStatus", emailStatus);
    }
}
