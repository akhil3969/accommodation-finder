package com.accommodationfinder.security;

import com.accommodationfinder.model.Role;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Asks Spring for every /api endpoint that exists and calls each one, so a new endpoint
 * that somebody forgets to protect fails the build instead of going live.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndpointAuthorizationIT {

    /** Everything a visitor may call without an account. Adding a line here is a decision. */
    private static final Set<String> PUBLIC = Set.of(
            "POST /api/auth/register", "POST /api/auth/login", "POST /api/auth/verify-email",
            "POST /api/auth/forgot-password", "POST /api/auth/reset-password",
            "GET /api/rooms", "GET /api/rooms/cities", "GET /api/rooms/{id}",
            "GET /api/reviews/room/{roomId}", "GET /api/bookings/room/{roomId}/ranges",
            "GET /api/images/{name}", "GET /api/reports/reasons",
            "GET /api/aid/room/{roomId}", "GET /api/aid/room/{roomId}/summary",
            "GET /api/aid/visale/room/{roomId}", "GET /api/aid/zone",
            "POST /api/aid/estimate", "POST /api/aid/visale",
            "POST /api/public/errors", "POST /api/public/vitals",
            "POST /api/public/page-views",
            "GET /api/newcomer/guides", "GET /api/newcomer/guides/{slug}",
            "GET /api/newcomer/neighbourhood/{roomId}", "GET /api/newcomer/safety/{roomId}");

    @Autowired private MockMvc mvc;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;
    @Autowired private UserRepository users;
    @Autowired private RoomRepository rooms;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwt;

    @Test
    void onlyTheListedEndpointsAnswerWithoutAToken() throws Exception {
        Set<String> open = new TreeSet<>();
        for (String endpoint : endpoints()) {
            if (call(endpoint, null) != 401) {
                open.add(endpoint);
            }
        }
        assertThat(open).containsExactlyInAnyOrderElementsOf(PUBLIC);
    }

    @Test
    void everyAdminEndpointRefusesTenantsAndLandlords() throws Exception {
        TestFixtures fixtures = new TestFixtures(users, rooms, encoder, jwt);
        Set<String> admin = new TreeSet<>(endpoints());
        admin.removeIf(endpoint -> !endpoint.contains(" /api/admin/"));
        assertThat(admin).hasSizeGreaterThan(20);

        for (Role role : new Role[]{Role.TENANT, Role.LANDLORD}) {
            String token = fixtures.bearer(fixtures.user(role, true));
            for (String endpoint : admin) {
                assertThat(call(endpoint, token)).as("%s as %s", endpoint, role).isEqualTo(403);
            }
        }
    }

    private Set<String> endpoints() {
        Set<String> found = new TreeSet<>();
        mappings.getHandlerMethods().keySet().forEach(info ->
                info.getPatternValues().stream().filter(path -> path.startsWith("/api/")).forEach(path ->
                        info.getMethodsCondition().getMethods().forEach(method -> found.add(method + " " + path))));
        assertThat(found).hasSizeGreaterThan(70);
        return found;
    }

    private int call(String endpoint, String token) throws Exception {
        String[] parts = endpoint.split(" ");
        var request = request(HttpMethod.valueOf(parts[0]), parts[1].replaceAll("\\{[^}]+}", "999999"))
                .contentType(MediaType.APPLICATION_JSON).content("{}");
        if (token != null) {
            request.header("Authorization", token);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
}
