package com.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.client.util.DateTime;
import com.google.api.services.calendar.Calendar;
import com.google.api.services.calendar.model.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Component
public class CalendarToolProvider implements ToolProvider {

    private static final String PRIMARY = "primary";
    private final GoogleAuthConfig googleAuth;
    private final ObjectMapper mapper;
    private final ZoneId zoneId;

    public CalendarToolProvider(
            GoogleAuthConfig googleAuth,
            ObjectMapper mapper,
            @Value("${app.timezone:Asia/Kolkata}") String timezone
    ) {
        this.googleAuth = googleAuth;
        this.mapper = mapper;
        this.zoneId = ZoneId.of(timezone);
    }

    @Override
    public List<ToolDefinition> getToolDefinitions() {
        return List.of(
                new ToolDefinition(
                        "list_events",
                        "List Google Calendar events. Supports date range (RFC3339) or keyword search. Defaults to today if no range is given.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "timeMin", Map.of("type", "string", "description", "Start of range in RFC3339, e.g. 2026-12-13T00:00:00+05:30"),
                                        "timeMax", Map.of("type", "string", "description", "End of range in RFC3339"),
                                        "query", Map.of("type", "string", "description", "Optional keyword to filter events")
                                )
                        )
                ),
                new ToolDefinition(
                        "create_event",
                        "Create a new Google Calendar event.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "title", Map.of("type", "string", "description", "Event summary/title"),
                                        "startTime", Map.of("type", "string", "description", "Start time in RFC3339 format"),
                                        "endTime", Map.of("type", "string", "description", "End time in RFC3339 format"),
                                        "description", Map.of("type", "string", "description", "Optional description"),
                                        "location", Map.of("type", "string", "description", "Optional location"),
                                        "attendees", Map.of("type", "array", "items", Map.of("type", "string"), "description", "Optional list of attendee emails")
                                ),
                                "required", List.of("title", "startTime", "endTime")
                        )
                ),
                new ToolDefinition(
                        "update_event",
                        "Update an existing Google Calendar event by eventId. Only provided fields are modified.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "eventId", Map.of("type", "string", "description", "The Google Calendar event ID"),
                                        "title", Map.of("type", "string"),
                                        "startTime", Map.of("type", "string", "description", "RFC3339"),
                                        "endTime", Map.of("type", "string", "description", "RFC3339"),
                                        "description", Map.of("type", "string"),
                                        "location", Map.of("type", "string")
                                ),
                                "required", List.of("eventId")
                        )
                ),
                new ToolDefinition(
                        "delete_event",
                        "Delete a Google Calendar event by eventId.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "eventId", Map.of("type", "string", "description", "The Google Calendar event ID")
                                ),
                                "required", List.of("eventId")
                        )
                )
        );
    }

    @Override
    public boolean supports(String toolName) {
        return List.of("list_events", "create_event", "update_event", "delete_event").contains(toolName);
    }

    @Override
    public String execute(String toolName, Map<String, Object> args) {
        try {
            return switch (toolName) {
                case "list_events" -> listEvents(args);
                case "create_event" -> createEvent(args);
                case "update_event" -> updateEvent(args);
                case "delete_event" -> deleteEvent(args);
                default -> "{\"error\": \"Unknown calendar tool: " + toolName + "\"}";
            };
        } catch (Exception e) {
            return "{\"error\": \"" + String.valueOf(e.getMessage()).replace("\"", "'") + "\"}";
        }
    }

    private String listEvents(Map<String, Object> args) throws Exception {
        Calendar cal = googleAuth.getCalendar();
        String timeMin = str(args, "timeMin");
        String timeMax = str(args, "timeMax");
        String query = str(args, "query");

        if (timeMin == null && query == null) {
            LocalDate today = LocalDate.now(zoneId);
            timeMin = today.atStartOfDay(zoneId).toOffsetDateTime().toString();
            timeMax = today.plusDays(1).atStartOfDay(zoneId).toOffsetDateTime().toString();
        }

        Calendar.Events.List req = cal.events().list(PRIMARY)
                .setSingleEvents(true)
                .setOrderBy("startTime")
                .setMaxResults(25);

        if (timeMin != null) req.setTimeMin(new DateTime(timeMin));
        if (timeMax != null) req.setTimeMax(new DateTime(timeMax));
        if (query != null) req.setQ(query);

        List<Event> items = req.execute().getItems();
        List<Map<String, Object>> result = new ArrayList<>();
        if (items != null) {
            for (Event e : items) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("eventId", e.getId());
                item.put("title", e.getSummary());
                item.put("start", e.getStart() != null ? (e.getStart().getDateTime() != null ? e.getStart().getDateTime().toStringRfc3339() : e.getStart().getDate().toStringRfc3339()) : "");
                item.put("end", e.getEnd() != null ? (e.getEnd().getDateTime() != null ? e.getEnd().getDateTime().toStringRfc3339() : e.getEnd().getDate().toStringRfc3339()) : "");
                if (e.getLocation() != null) item.put("location", e.getLocation());
                if (e.getDescription() != null) item.put("description", e.getDescription());
                result.add(item);
            }
        }
        return mapper.writeValueAsString(result);
    }

    private String createEvent(Map<String, Object> args) throws Exception {
        Event event = new Event()
                .setSummary(str(args, "title"))
                .setDescription(str(args, "description"))
                .setLocation(str(args, "location"))
                .setStart(new EventDateTime().setDateTime(new DateTime(str(args, "startTime"))).setTimeZone(zoneId.getId()))
                .setEnd(new EventDateTime().setDateTime(new DateTime(str(args, "endTime"))).setTimeZone(zoneId.getId()));

        if (args.get("attendees") instanceof List<?> list) {
            List<EventAttendee> attendees = list.stream()
                    .map(email -> new EventAttendee().setEmail(email.toString()))
                    .toList();
            event.setAttendees(attendees);
        }

        Event created = googleAuth.getCalendar().events().insert(PRIMARY, event).execute();
        return mapper.writeValueAsString(Map.of(
                "status", "created",
                "eventId", created.getId(),
                "title", created.getSummary() != null ? created.getSummary() : "",
                "link", created.getHtmlLink() != null ? created.getHtmlLink() : ""
        ));
    }

    private String updateEvent(Map<String, Object> args) throws Exception {
        String eventId = str(args, "eventId");
        Calendar cal = googleAuth.getCalendar();
        Event event = cal.events().get(PRIMARY, eventId).execute();

        if (str(args, "title") != null) event.setSummary(str(args, "title"));
        if (str(args, "description") != null) event.setDescription(str(args, "description"));
        if (str(args, "location") != null) event.setLocation(str(args, "location"));
        if (str(args, "startTime") != null) {
            event.setStart(new EventDateTime().setDateTime(new DateTime(str(args, "startTime"))).setTimeZone(zoneId.getId()));
        }
        if (str(args, "endTime") != null) {
            event.setEnd(new EventDateTime().setDateTime(new DateTime(str(args, "endTime"))).setTimeZone(zoneId.getId()));
        }

        Event updated = cal.events().update(PRIMARY, eventId, event).execute();
        return mapper.writeValueAsString(Map.of(
                "status", "updated",
                "eventId", updated.getId(),
                "title", updated.getSummary() != null ? updated.getSummary() : ""
        ));
    }

    private String deleteEvent(Map<String, Object> args) throws Exception {
        String eventId = str(args, "eventId");
        googleAuth.getCalendar().events().delete(PRIMARY, eventId).execute();
        return mapper.writeValueAsString(Map.of("status", "deleted", "eventId", eventId));
    }

    private String str(Map<String, Object> args, String key) {
        Object v = args.get(key);
        return v != null && !v.toString().isBlank() ? v.toString() : null;
    }
}
