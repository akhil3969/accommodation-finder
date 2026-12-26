package com.accommodationfinder.controller;

import com.accommodationfinder.model.*;
import com.accommodationfinder.repository.*;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.support.TestFixtures;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Full HTTP/security/service/persistence stack on H2; not browser or MySQL tests. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CoreJourneysIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired BookingRepository bookings;
    @Autowired NotificationRepository notifications;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtService jwt;
    TestFixtures fixtures;
    User landlord;
    User tenant;
    User stranger;
    Room room;

    @BeforeEach
    void fixture() {
        fixtures = new TestFixtures(users, rooms, encoder, jwt);
        landlord = fixtures.user(Role.LANDLORD, true);
        tenant = fixtures.user(Role.TENANT, true);
        stranger = fixtures.user(Role.LANDLORD, true);
        room = fixtures.room(landlord);
    }

    private long request() throws Exception {
        String body = mvc.perform(post("/api/bookings")
            .header("Authorization", fixtures.bearer(tenant)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("roomId", room.getId(), "checkIn", LocalDate.now().plusDays(10),
                "checkOut", LocalDate.now().plusDays(40), "guests", 1, "message", "Bonjour, interested in this room"))))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.totalPrice").value(850.0))
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    @Test
    void hiddenListingCannotBeReadOrBookedAndUnsupportedSortReturns400() throws Exception {
        room.setHidden(true);
        rooms.saveAndFlush(room);
        for (String path : new String[]{"/api/aid/room/", "/api/newcomer/safety/", "/api/newcomer/neighbourhood/"}) {
            mvc.perform(get(path + room.getId())).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/rooms/{id}", room.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/rooms/{id}", room.getId()).header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isOk());
        mvc.perform(post("/api/bookings").header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "roomId", room.getId(), "checkIn", LocalDate.now().plusDays(10),
                "checkOut", LocalDate.now().plusDays(40), "guests", 1))))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/rooms").param("sort", "landlord.password,asc"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/rooms").param("query", "' OR 1=1 --"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void aBannedLandlordsListingLeavesTheSiteUntilTheBanIsLifted() throws Exception {
        String title = "Banned " + room.getId();
        room.setTitle(title);
        rooms.saveAndFlush(room);
        landlord.setEnabled(false);
        users.saveAndFlush(landlord);
        mvc.perform(get("/api/rooms").param("query", title))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get("/api/rooms/{id}", room.getId())).andExpect(status().isNotFound());
        mvc.perform(post("/api/bookings").header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "roomId", room.getId(), "checkIn", LocalDate.now().plusDays(10),
                "checkOut", LocalDate.now().plusDays(45), "guests", 1))))
            .andExpect(status().isConflict());

        landlord = users.findById(landlord.getId()).orElseThrow();
        landlord.setEnabled(true);
        users.saveAndFlush(landlord);
        mvc.perform(get("/api/rooms").param("query", title))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void searchRequestConfirmRefreshAndCancelWithSafeRetries() throws Exception {
        mvc.perform(get("/api/rooms").param("city", "Paris").param("maxPrice", "900"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray());
        long id = request();
        mvc.perform(get("/api/bookings/requests").header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(id));
        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(patch("/api/bookings/{id}/decision", id)
                .header("Authorization", fixtures.bearer(landlord)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"CONFIRMED\",\"response\":\"Welcome\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        }
        assertThat(notifications.countByRecipientIdAndReadFalse(tenant.getId())).isEqualTo(1);
        assertThat(rooms.findById(room.getId()).orElseThrow().getAvailable()).isFalse();
        mvc.perform(get("/api/bookings/{id}", id).header("Authorization", fixtures.bearer(tenant)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(patch("/api/bookings/{id}/cancel", id)
                .header("Authorization", fixtures.bearer(tenant)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        }
        assertThat(notifications.countByRecipientIdAndReadFalse(landlord.getId())).isEqualTo(2);
        assertThat(bookings.findByRoomIdAndStatusInOrderByCheckInAsc(room.getId(), List.of(BookingStatus.CANCELLED)))
            .hasSize(1);
        assertThat(rooms.findById(room.getId()).orElseThrow().getAvailable()).isTrue();
    }

    @Test
    void invalidDecisionsAndOtherUsersCannotChangeOrReadBooking() throws Exception {
        long id = request();
        mvc.perform(patch("/api/bookings/{id}/decision", id)
            .header("Authorization", fixtures.bearer(landlord)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"COMPLETED\"}"))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/bookings/{id}", id).header("Authorization", fixtures.bearer(stranger)))
            .andExpect(status().isForbidden());
        mvc.perform(patch("/api/bookings/{id}/decision", id)
            .header("Authorization", fixtures.bearer(stranger)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"CONFIRMED\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(patch("/api/bookings/{id}/cancel", id).header("Authorization", fixtures.bearer(stranger)))
            .andExpect(status().isForbidden());
        assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(notifications.countByRecipientIdAndReadFalse(tenant.getId())).isZero();
    }

    @Test
    void repeatedRequestAndInvalidPayloadDoNotCreateExtraBookings() throws Exception {
        request();
        mvc.perform(post("/api/bookings").header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "roomId", room.getId(), "checkIn", LocalDate.now().plusDays(10),
                "checkOut", LocalDate.now().plusDays(40), "guests", 1))))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/bookings").header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content("{\"guests\":0}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.roomId").exists());
        assertThat(bookings.findByRoomIdAndStatusInOrderByCheckInAsc(room.getId(), List.of(BookingStatus.PENDING)))
            .hasSize(1);
        assertThat(notifications.countByRecipientIdAndReadFalse(landlord.getId())).isEqualTo(1);
    }

    @Test
    void reviewsRequireCompletedStayAndRemainUnique() throws Exception {
        long id = request();
        String url = "/api/reviews/room/" + room.getId();
        String review = "{\"rating\":5,\"comment\":\"Quiet and comfortable studio\"}";
        mvc.perform(post(url).header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(review)).andExpect(status().isBadRequest());
        Booking booking = bookings.findById(id).orElseThrow();
        booking.setStatus(BookingStatus.CONFIRMED);
        booking = bookings.saveAndFlush(booking);
        mvc.perform(post(url).header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(review)).andExpect(status().isBadRequest());
        booking.setStatus(BookingStatus.COMPLETED);
        bookings.saveAndFlush(booking);
        mvc.perform(post(url).header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(review)).andExpect(status().isCreated());
        mvc.perform(post(url).header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(review)).andExpect(status().isConflict());
    }

    @Test
    void chatPersistsUnicodeAndKeepsOtherUsersOutOfTheConversation() throws Exception {
        String message = "Bonjour — est-ce disponible ? <script>alert('x')</script>";
        mvc.perform(post("/api/messages").header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "roomId", room.getId(), "recipientId", landlord.getId(), "content", message))))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.content").value(message));
        mvc.perform(get("/api/messages/conversation").header("Authorization", fixtures.bearer(landlord))
            .param("roomId", room.getId().toString()).param("userId", tenant.getId().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].content").value(message));
        mvc.perform(get("/api/messages/conversation").header("Authorization", fixtures.bearer(stranger))
            .param("roomId", room.getId().toString()).param("userId", tenant.getId().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/messages").header("Authorization", fixtures.bearer(tenant))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "roomId", room.getId(), "recipientId", landlord.getId(), "content", " "))))
            .andExpect(status().isBadRequest());
    }

    @Test
    void ownerCanChangeAvailabilityButStrangersAndAnonymousUsersCannot() throws Exception {
        String url = "/api/rooms/" + room.getId() + "/availability";
        mvc.perform(patch(url).contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(patch(url).header("Authorization", fixtures.bearer(stranger))
            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
            .andExpect(status().isForbidden());
        mvc.perform(patch(url).header("Authorization", fixtures.bearer(landlord))
            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
        assertThat(rooms.findById(room.getId()).orElseThrow().getAvailable()).isFalse();
    }
}
