package com.accommodationfinder.monitoring;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AlertServiceTest {

    private static final String SLACK = "https://hooks.slack.test/abc";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();

    private Instant now = Instant.parse("2026-12-23T10:00:00Z");

    private AlertService service(String url) {
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        return new AlertService(url, Duration.ofMinutes(15), clock, builder.build());
    }

    @Test
    void theSameProblemAlertsOncePerQuietPeriodAndAnotherOneStillGetsThrough() {
        server.expect(ExpectedCount.times(2), requestTo(SLACK)).andExpect(jsonPath("$.text").value("database down"))
                .andRespond(withSuccess());
        server.expect(ExpectedCount.once(), requestTo(SLACK)).andExpect(jsonPath("$.text").value("mail down"))
                .andRespond(withSuccess());
        AlertService alerts = service(SLACK);

        alerts.send("db", "database down");
        alerts.send("db", "database down");
        alerts.send("mail", "mail down");
        now = now.plus(Duration.ofMinutes(16));
        alerts.send("db", "database down");

        server.verify();
    }

    @Test
    void discordGetsTheFieldItReads() {
        String discord = "https://discord.com/api/webhooks/1/x";
        server.expect(requestTo(discord)).andExpect(jsonPath("$.content").value("hello")).andRespond(withSuccess());
        service(discord).send("a", "hello");
        server.verify();
    }

    @Test
    void aBrokenWebhookNeverBreaksTheCaller() {
        server.expect(requestTo(SLACK)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertThatCode(() -> service(SLACK).send("a", "hello")).doesNotThrowAnyException();
    }

    @Test
    void withoutAWebhookNothingIsSent() {
        server.expect(ExpectedCount.never(), requestTo(SLACK));
        service("").send("a", "hello");
        server.verify();
    }
}
