package com.accommodationfinder.monitoring;

import com.accommodationfinder.model.Role;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.service.RoomService;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.monitoring.metrics-token=scrape-me")
@AutoConfigureMockMvc
@AutoConfigureObservability(tracing = false)
@ActiveProfiles("test")
class MonitoringIT {

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private RoomRepository rooms;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwt;
    @MockitoBean private AlertService alerts;
    @MockitoBean private RoomService roomService;

    @Test
    void anUnexpectedErrorAlertsWithARequestIdButWithoutTheExceptionText() throws Exception {
        when(roomService.listCities()).thenThrow(new IllegalStateException("password=hunter2"));

        String id = mvc.perform(get("/api/rooms/cities"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f]{8}")))
                .andReturn().getResponse().getHeader("X-Request-Id");

        verify(alerts).send(anyString(), argThat(text -> text.contains(id)
                && text.contains("GET /api/rooms/cities") && !text.contains("hunter2")));
    }

    @Test
    void aClientMistakeDoesNotAlert() throws Exception {
        mvc.perform(get("/api/public/nothing-here")).andExpect(status().isNotFound());
        verifyNoInteractions(alerts);
    }

    @Test
    void browserCrashesAreReportedAndSpeedIsMeasured() throws Exception {
        mvc.perform(post("/api/public/errors").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"x is undefined\",\"page\":\"/rooms/1\"}")).andExpect(status().isNoContent());
        verify(alerts).send(eq("browser-error"), anyString());

        mvc.perform(post("/api/public/vitals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"LCP\",\"value\":1234.5}")).andExpect(status().isNoContent());
        mvc.perform(post("/api/public/vitals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"made-up\",\"value\":1}")).andExpect(status().isBadRequest());
        mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer scrape-me"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("web_vitals")));
    }

    @Test
    void metricsNeedAnAdminOrTheMetricsToken() throws Exception {
        TestFixtures fixtures = new TestFixtures(users, rooms, encoder, jwt);
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer wrong"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header("Authorization", fixtures.bearer(fixtures.user(Role.TENANT, true))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").header("Authorization", fixtures.bearer(fixtures.user(Role.ADMIN, true))))
                .andExpect(status().isOk());
        mvc.perform(get("/actuator/env").header("Authorization", "Bearer scrape-me")).andExpect(status().isNotFound());
    }
}
