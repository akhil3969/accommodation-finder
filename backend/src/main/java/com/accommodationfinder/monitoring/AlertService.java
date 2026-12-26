package com.accommodationfinder.monitoring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells a person that something broke, through a Slack or Discord webhook
 * ({@code ALERT_WEBHOOK_URL}). Without one, problems are only in the log.
 *
 * The same problem alerts at most once per quiet period: a database outage should send one
 * message, not one per request. Messages never carry exception text, which can hold
 * personal data; the request id in them leads to the full log entry.
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);
    private static final int MAX_TRACKED = 500;

    private final String webhookUrl;
    private final Duration quietPeriod;
    private final Clock clock;
    private final RestClient http;
    private final Map<String, Instant> lastSent = new ConcurrentHashMap<>();

    @Autowired
    public AlertService(@Value("${app.monitoring.alert-webhook-url:}") String webhookUrl,
                        @Value("${app.monitoring.alert-quiet-period:15m}") Duration quietPeriod) {
        this(webhookUrl, quietPeriod, Clock.systemUTC(), RestClient.builder().requestFactory(timeouts()).build());
    }

    AlertService(String webhookUrl, Duration quietPeriod, Clock clock, RestClient http) {
        this.webhookUrl = webhookUrl;
        this.quietPeriod = quietPeriod;
        this.clock = clock;
        this.http = http;
    }

    /** @param problem what identifies "the same problem", e.g. exception type plus endpoint */
    @Async
    public void send(String problem, String message) {
        if (webhookUrl.isBlank() || !shouldSend(problem)) {
            return;
        }
        // Discord reads "content", Slack and most others read "text".
        String field = webhookUrl.contains("discord") ? "content" : "text";
        try {
            http.post().uri(webhookUrl).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(field, message)).retrieve().toBodilessEntity();
        } catch (RuntimeException ex) {
            // The URL is a credential, and exception messages repeat it.
            log.error("Could not deliver an alert ({})", ex.getClass().getSimpleName());
        }
    }

    private boolean shouldSend(String problem) {
        Instant now = clock.instant();
        if (lastSent.size() > MAX_TRACKED) {
            lastSent.values().removeIf(sent -> sent.plus(quietPeriod).isBefore(now));
        }
        Instant previous = lastSent.putIfAbsent(problem, now);
        if (previous == null) {
            return true;
        }
        // replace() succeeds for one caller only, so two requests failing together send one alert.
        return !previous.plus(quietPeriod).isAfter(now) && lastSent.replace(problem, previous, now);
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(5000);
        return factory;
    }
}
