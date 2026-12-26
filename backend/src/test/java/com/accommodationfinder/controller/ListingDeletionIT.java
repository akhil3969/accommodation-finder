package com.accommodationfinder.controller;

import com.accommodationfinder.dto.BookingDtos.BookingDecisionRequest;
import com.accommodationfinder.dto.BookingDtos.BookingRequest;
import com.accommodationfinder.dto.MessageDtos.SendMessageRequest;
import com.accommodationfinder.model.*;
import com.accommodationfinder.repository.*;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.service.BookingService;
import com.accommodationfinder.service.MessageService;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Deleting a listing people have already saved, requested or written about. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ListingDeletionIT {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired BookingRepository bookings;
    @Autowired FavoriteRepository favorites;
    @Autowired NotificationRepository notifications;
    @Autowired BookingService bookingService;
    @Autowired MessageService messageService;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtService jwt;
    TestFixtures fixtures;
    User landlord;
    User tenant;
    Room room;
    Long bookingId;

    @BeforeEach
    void fixture() {
        fixtures = new TestFixtures(users, rooms, encoder, jwt);
        landlord = fixtures.user(Role.LANDLORD, true);
        tenant = fixtures.user(Role.TENANT, true);
        room = fixtures.room(landlord);
        favorites.save(new Favorite(tenant, room));
        messageService.send(new SendMessageRequest(landlord.getId(), room.getId(), "Is it free?"), tenant);
        LocalDate checkIn = LocalDate.now().plusDays(20);
        bookingId = bookingService.request(
            new BookingRequest(room.getId(), checkIn, checkIn.plusDays(60), 1, null), tenant).id();
    }

    @Test
    void openRequestsAreDeclinedAndTheListingDisappearsButHistoryStays() throws Exception {
        mvc.perform(delete("/api/rooms/{id}", room.getId()).header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isNoContent());

        assertThat(bookings.findById(bookingId).orElseThrow().getStatus()).isEqualTo(BookingStatus.REJECTED);
        assertThat(notifications.countByRecipientIdAndReadFalse(tenant.getId())).isEqualTo(1);
        assertThat(favorites.findRoomIdsByUserId(tenant.getId())).isEmpty();
        mvc.perform(get("/api/rooms/{id}", room.getId()).header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/rooms/mine").header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get("/api/bookings/mine").header("Authorization", fixtures.bearer(tenant)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].roomTitle").value(room.getTitle()));
        mvc.perform(get("/api/messages/inbox").header("Authorization", fixtures.bearer(tenant)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void anAcceptedStayStopsTheLandlordButNotAnAdmin() throws Exception {
        bookingService.decide(bookingId, new BookingDecisionRequest(BookingStatus.CONFIRMED, null), landlord);
        mvc.perform(delete("/api/rooms/{id}", room.getId()).header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isConflict());
        assertThat(rooms.findById(room.getId()).orElseThrow().getDeletedAt()).isNull();

        User admin = fixtures.user(Role.ADMIN, true);
        mvc.perform(delete("/api/admin/rooms/{id}", room.getId()).header("Authorization", fixtures.bearer(admin)))
            .andExpect(status().isNoContent());
        assertThat(bookings.findById(bookingId).orElseThrow().getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(rooms.findById(room.getId()).orElseThrow().getDeletedAt()).isNotNull();
    }
}
