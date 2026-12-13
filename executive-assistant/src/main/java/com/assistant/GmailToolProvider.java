package com.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.*;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
public class GmailToolProvider implements ToolProvider {

    private static final String ME = "me";
    private final GoogleAuthConfig googleAuth;
    private final ObjectMapper mapper;

    public GmailToolProvider(GoogleAuthConfig googleAuth, ObjectMapper mapper) {
        this.googleAuth = googleAuth;
        this.mapper = mapper;
    }

    @Override
    public List<ToolDefinition> getToolDefinitions() {
        return List.of(
                new ToolDefinition(
                        "search_emails",
                        "Search or list Gmail messages using Gmail search syntax (e.g., 'is:unread', 'from:boss@company.com', 'newer_than:1d').",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "query", Map.of("type", "string", "description", "Gmail search query. Leave empty for recent inbox emails."),
                                        "maxResults", Map.of("type", "integer", "description", "Max emails to return (default 10)")
                                )
                        )
                ),
                new ToolDefinition(
                        "get_email_details",
                        "Fetch the full body and headers of a specific email by messageId.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "messageId", Map.of("type", "string", "description", "The Gmail message ID")
                                ),
                                "required", List.of("messageId")
                        )
                ),
                new ToolDefinition(
                        "send_or_draft_email",
                        "Send an email immediately or save it as a Gmail draft.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "action", Map.of("type", "string", "enum", List.of("send", "draft"), "description", "Whether to 'send' or save as 'draft'"),
                                        "to", Map.of("type", "string", "description", "Recipient email address"),
                                        "subject", Map.of("type", "string", "description", "Email subject"),
                                        "body", Map.of("type", "string", "description", "Plain text email body")
                                ),
                                "required", List.of("action", "to", "subject", "body")
                        )
                ),
                new ToolDefinition(
                        "update_or_delete_email",
                        "Mark an email as read/unread, add/remove labels, or move it to Trash.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "messageId", Map.of("type", "string", "description", "The Gmail message ID"),
                                        "action", Map.of("type", "string", "enum", List.of("mark_read", "mark_unread", "trash", "modify_labels")),
                                        "addLabels", Map.of("type", "array", "items", Map.of("type", "string")),
                                        "removeLabels", Map.of("type", "array", "items", Map.of("type", "string"))
                                ),
                                "required", List.of("messageId", "action")
                        )
                )
        );
    }

    @Override
    public boolean supports(String toolName) {
        return List.of("search_emails", "get_email_details", "send_or_draft_email", "update_or_delete_email").contains(toolName);
    }

    @Override
    public String execute(String toolName, Map<String, Object> args) {
        try {
            return switch (toolName) {
                case "search_emails" -> searchEmails(args);
                case "get_email_details" -> getEmailDetails(args);
                case "send_or_draft_email" -> sendOrDraftEmail(args);
                case "update_or_delete_email" -> updateOrDeleteEmail(args);
                default -> "{\"error\": \"Unknown gmail tool: " + toolName + "\"}";
            };
        } catch (Exception e) {
            return "{\"error\": \"" + String.valueOf(e.getMessage()).replace("\"", "'") + "\"}";
        }
    }

    private String searchEmails(Map<String, Object> args) throws Exception {
        Gmail gmail = googleAuth.getGmail();
        String query = args.get("query") != null ? args.get("query").toString() : "";
        long max = args.get("maxResults") instanceof Number n ? n.longValue() : 10L;

        ListMessagesResponse listResp = gmail.users().messages().list(ME)
                .setQ(query)
                .setMaxResults(max)
                .execute();

        List<Map<String, Object>> results = new ArrayList<>();
        if (listResp.getMessages() != null) {
            for (Message stub : listResp.getMessages()) {
                Message msg = gmail.users().messages().get(ME, stub.getId())
                        .setFormat("metadata")
                        .setMetadataHeaders(List.of("From", "Subject", "Date"))
                        .execute();

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("messageId", msg.getId());
                item.put("from", header(msg, "From"));
                item.put("subject", header(msg, "Subject"));
                item.put("date", header(msg, "Date"));
                item.put("snippet", msg.getSnippet());
                results.add(item);
            }
        }
        return mapper.writeValueAsString(results);
    }

    private String getEmailDetails(Map<String, Object> args) throws Exception {
        String id = args.get("messageId").toString();
        Message msg = googleAuth.getGmail().users().messages().get(ME, id).setFormat("full").execute();

        String body = extractTextBody(msg.getPayload());
        if (body.isBlank() && msg.getSnippet() != null) {
            body = msg.getSnippet();
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("messageId", msg.getId());
        details.put("from", header(msg, "From"));
        details.put("to", header(msg, "To"));
        details.put("subject", header(msg, "Subject"));
        details.put("date", header(msg, "Date"));
        details.put("body", body);
        return mapper.writeValueAsString(details);
    }

    private String sendOrDraftEmail(Map<String, Object> args) throws Exception {
        String action = args.get("action").toString();
        String to = args.get("to").toString();
        String subject = args.get("subject").toString();
        String body = args.get("body").toString();

        // Build RFC 2822 raw message without extra Jakarta Mail dependencies
        String rawMime = "To: " + to + "\r\n"
                + "Subject: " + subject + "\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                + body;
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(rawMime.getBytes(StandardCharsets.UTF_8));
        Message message = new Message().setRaw(encoded);

        Gmail gmail = googleAuth.getGmail();
        if ("send".equalsIgnoreCase(action)) {
            Message sent = gmail.users().messages().send(ME, message).execute();
            return mapper.writeValueAsString(Map.of("status", "sent", "messageId", sent.getId()));
        } else {
            Draft draft = gmail.users().drafts().create(ME, new Draft().setMessage(message)).execute();
            return mapper.writeValueAsString(Map.of("status", "draft_created", "draftId", draft.getId()));
        }
    }

    private String updateOrDeleteEmail(Map<String, Object> args) throws Exception {
        Gmail gmail = googleAuth.getGmail();
        String id = args.get("messageId").toString();
        String action = args.get("action").toString();

        switch (action) {
            case "trash" -> {
                gmail.users().messages().trash(ME, id).execute();
                return mapper.writeValueAsString(Map.of("status", "trashed", "messageId", id));
            }
            case "mark_read" -> gmail.users().messages().modify(ME, id,
                    new ModifyMessageRequest().setRemoveLabelIds(List.of("UNREAD"))).execute();
            case "mark_unread" -> gmail.users().messages().modify(ME, id,
                    new ModifyMessageRequest().setAddLabelIds(List.of("UNREAD"))).execute();
            case "modify_labels" -> {
                ModifyMessageRequest req = new ModifyMessageRequest();
                if (args.get("addLabels") instanceof List<?> add) {
                    req.setAddLabelIds(add.stream().map(Object::toString).toList());
                }
                if (args.get("removeLabels") instanceof List<?> rem) {
                    req.setRemoveLabelIds(rem.stream().map(Object::toString).toList());
                }
                gmail.users().messages().modify(ME, id, req).execute();
            }
            default -> throw new IllegalArgumentException("Unsupported action: " + action);
        }
        return mapper.writeValueAsString(Map.of("status", action + "_completed", "messageId", id));
    }

    private String header(Message msg, String name) {
        if (msg.getPayload() == null || msg.getPayload().getHeaders() == null) return "";
        return msg.getPayload().getHeaders().stream()
                .filter(h -> name.equalsIgnoreCase(h.getName()))
                .map(MessagePartHeader::getValue)
                .findFirst()
                .orElse("");
    }

    private String extractTextBody(MessagePart part) {
        if (part == null) return "";
        if ("text/plain".equalsIgnoreCase(part.getMimeType()) && part.getBody() != null && part.getBody().getData() != null) {
            return new String(Base64.getUrlDecoder().decode(part.getBody().getData()), StandardCharsets.UTF_8);
        }
        if (part.getParts() != null) {
            for (MessagePart sub : part.getParts()) {
                String text = extractTextBody(sub);
                if (!text.isBlank()) return text;
            }
        }
        return "";
    }
}
