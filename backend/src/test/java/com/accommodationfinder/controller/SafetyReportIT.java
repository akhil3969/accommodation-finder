package com.accommodationfinder.controller;

import com.accommodationfinder.model.Role;
import com.accommodationfinder.model.Room;
import com.accommodationfinder.model.User;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The scam warnings, over HTTP: these pages failed only once the database session had closed. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SafetyReportIT {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtService jwt;
    TestFixtures fixtures;
    User admin;
    Room room;

    @BeforeEach
    void fixture() {
        fixtures = new TestFixtures(users, rooms, encoder, jwt);
        admin = fixtures.user(Role.ADMIN, true);
        room = fixtures.room(fixtures.user(Role.LANDLORD, true));
        room.setDescription("I am currently abroad, send the deposit by Western Union, WhatsApp only");
        room = rooms.save(room);
    }

    @Test
    void visitorsSeeWarningsAndAdminsSeeTheFlaggedListing() throws Exception {
        mvc.perform(post("/api/admin/rooms/rescore").header("Authorization", fixtures.bearer(admin)))
            .andExpect(status().isOk());
        mvc.perform(get("/api/newcomer/safety/{id}", room.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.warnings", not(empty())));
        mvc.perform(get("/api/admin/moderation/high-risk").header("Authorization", fixtures.bearer(admin)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItem(room.getId().intValue())));
    }

    @Test
    void anUnscoredListingStillHasASafetyReport() throws Exception {
        mvc.perform(get("/api/newcomer/safety/{id}", room.getId())).andExpect(status().isOk());
        mvc.perform(get("/api/newcomer/safety/{id}", 999_999)).andExpect(status().isNotFound());
    }
}
