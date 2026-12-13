package com.assistant;

import java.util.List;
import java.util.Map;

/**
 * Integration Agnostic interface.
 * Add Slack, Jira, or Notion later by creating a new @Component implementing this interface.
 */
public interface ToolProvider {

    List<ToolDefinition> getToolDefinitions();

    boolean supports(String toolName);

    String execute(String toolName, Map<String, Object> args);

    record ToolDefinition(String name, String description, Map<String, Object> inputSchema) {}
}
