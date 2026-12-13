# AI Executive Assistant Chatbot (PoC)

A lightweight, locally runnable AI Executive Assistant built with **Java 21**, **Spring Boot 3.x**, **Anthropic Claude API**, **Google Calendar API**, and **Gmail API**.

## Prerequisites (Windows 11)
- Oracle JDK 21 (`java -version`)
- Maven 3.9+ (`mvn -version`)
- Anthropic API Key
- Google Cloud Project with Calendar & Gmail APIs enabled

## Google Cloud OAuth 2.0 Checklist
1. Go to [Google Cloud Console](https://console.cloud.google.com/) and create a project.
2. Enable **Google Calendar API** and **Gmail API** under *APIs & Services > Library*.
3. Configure **OAuth Consent Screen** (External), add your own Gmail address under *Test Users*, and add scopes:
   - `https://www.googleapis.com/auth/calendar`
   - `https://www.googleapis.com/auth/gmail.modify`
   - `https://www.googleapis.com/auth/gmail.send`
4. Go to *Credentials > Create Credentials > OAuth Client ID > Desktop App*.
5. Download the JSON file, rename it to `credentials.json`, and place it in the project root (`executive-assistant/credentials.json`).

## Running Locally (Windows PowerShell)
```powershell
$env:ANTHROPIC_API_KEY="sk-ant-api03-..."
$env:USER_EMAIL="your.email@gmail.com"
$env:APP_TIMEZONE="Asia/Kolkata"

mvn spring-boot:run
```
- On first startup, your browser will open for Google OAuth consent. Tokens are saved automatically to `./tokens/`.
- Open `http://localhost:8080` in your browser.
