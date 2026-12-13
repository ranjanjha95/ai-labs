package com.assistant;

import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.calendar.Calendar;
import com.google.api.services.calendar.CalendarScopes;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.GmailScopes;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.File;
import java.io.FileReader;
import java.util.List;

@Configuration
public class GoogleAuthConfig {

    private static final Logger log = LoggerFactory.getLogger(GoogleAuthConfig.class);
    private static final String APP_NAME = "AI Executive Assistant";
    private static final List<String> SCOPES = List.of(
            CalendarScopes.CALENDAR,
            GmailScopes.GMAIL_MODIFY,
            GmailScopes.GMAIL_SEND
    );

    @Value("${app.google.credentials-path}")
    private String credentialsPath;

    @Value("${app.google.tokens-dir}")
    private String tokensDir;

    @Value("${app.google.callback-port:8888}")
    private int callbackPort;

    private Calendar calendarClient;
    private Gmail gmailClient;
    private String authError;

    @PostConstruct
    public void init() {
        File credFile = new File(credentialsPath);
        if (!credFile.exists()) {
            authError = "Missing credentials.json at " + credFile.getAbsolutePath();
            log.warn("Google OAuth skipped: {}", authError);
            return;
        }
        try {
            NetHttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
            GsonFactory jsonFactory = GsonFactory.getDefaultInstance();

            GoogleClientSecrets secrets = GoogleClientSecrets.load(jsonFactory, new FileReader(credFile));
            GoogleAuthorizationCodeFlow flow = new GoogleAuthorizationCodeFlow.Builder(
                    transport, jsonFactory, secrets, SCOPES)
                    .setDataStoreFactory(new FileDataStoreFactory(new File(tokensDir)))
                    .setAccessType("offline")
                    .build();

            LocalServerReceiver receiver = new LocalServerReceiver.Builder()
                    .setPort(callbackPort)
                    .build();

            Credential credential = new AuthorizationCodeInstalledApp(flow, receiver).authorize("user");

            this.calendarClient = new Calendar.Builder(transport, jsonFactory, credential)
                    .setApplicationName(APP_NAME)
                    .build();
            this.gmailClient = new Gmail.Builder(transport, jsonFactory, credential)
                    .setApplicationName(APP_NAME)
                    .build();

            log.info("Google Calendar & Gmail clients initialized successfully.");
        } catch (Exception e) {
            authError = e.getMessage();
            log.error("Google OAuth initialization failed", e);
        }
    }

    public Calendar getCalendar() {
        if (calendarClient == null) {
            throw new IllegalStateException("Google Calendar not connected: " + authError);
        }
        return calendarClient;
    }

    public Gmail getGmail() {
        if (gmailClient == null) {
            throw new IllegalStateException("Gmail not connected: " + authError);
        }
        return gmailClient;
    }

    public boolean isConnected() {
        return calendarClient != null && gmailClient != null;
    }

    public String getAuthError() {
        return authError;
    }
}
