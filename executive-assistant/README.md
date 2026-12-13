# AI Executive Assistant Chatbot (PoC)

A lightweight, locally runnable AI Executive Assistant built with **Java 21**, **Spring Boot 3.x**, **Google Calendar API**, **Gmail API**, and a provider-agnostic LLM layer supporting **Google Gemini** (default) and **Anthropic Claude**.

## Architecture Highlights
- **Provider-Agnostic LLM (`LlmClient`)**: Decouples `AgentService` from the underlying AI provider. Ships with `GeminiLlmClient` (`@Primary` default) and `AnthropicLlmClient`—switching providers requires zero changes to `AgentService`.
- **Extensible Tool Registry (`ToolProvider`)**: `AgentService` injects `List<ToolProvider>` automatically (`CalendarToolProvider`, `GmailToolProvider`). Adding Slack, Jira, or Notion requires zero changes to the agent loop.
- **Zero-Framework Agent Loop (`AgentService`)**: Native multi-step tool calling (capped at 6 iterations) with prompt-driven safety confirmation before sending emails, trashing emails, or deleting calendar events.
- **Persistent Structured Memory (`MemoryService`)**: Extracts durable facts (`userPreferences`, `keyContacts`, `importantCommitments`, `recentContext`) into `./data/memory.json` after each turn.
- **Automated Morning Brief (`BriefService`)**: Scheduled at 9:00 AM daily (`Asia/Kolkata`) and triggerable on-demand via `POST /api/brief` or the UI button.

## Prerequisites
- Java 21 (JDK 21)
- Maven 3.9+
- Google Gemini API Key (from [Google AI Studio](https://aistudio.google.com/apikey)) **or** Anthropic API Key
- Google Cloud Project with **Google Calendar API** and **Gmail API** enabled

## Google Cloud OAuth 2.0 Setup
1. Open [Google Cloud Console](https://console.cloud.google.com/) and create/select a project.
2. Under **APIs & Services > Library**, enable **Google Calendar API** and **Gmail API**.
3. Under **Google Auth Platform > Data access**, add these three scopes:
   - `https://www.googleapis.com/auth/calendar`
   - `https://www.googleapis.com/auth/gmail.modify`
   - `https://www.googleapis.com/auth/gmail.send`
4. Under **Google Auth Platform > Audience**, add your Gmail address under **Test users**.
5. Under **Google Auth Platform > Clients**, create a **Desktop app** OAuth client, download the JSON, rename it to `credentials.json`, and place it in `executive-assistant/credentials.json`.

## Running Locally (Windows PowerShell)

### Option A: Using Google Gemini (Default)
```powershell
$env:GEMINI_API_KEY="your-gemini-api-key"
$env:USER_EMAIL="your.email@gmail.com"
$env:APP_TIMEZONE="Asia/Kolkata"

mvn spring-boot:run
