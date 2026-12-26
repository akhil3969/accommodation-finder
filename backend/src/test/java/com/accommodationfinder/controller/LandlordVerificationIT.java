package com.accommodationfinder.controller;

import com.accommodationfinder.model.Role;
import com.accommodationfinder.model.User;
import com.accommodationfinder.model.VerificationStatus;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A landlord must be able to get from "never asked" to "verified" using only the API. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LandlordVerificationIT {

    private static final String REQUEST = "/api/users/me/verification-request";

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private RoomRepository rooms;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwt;
    private TestFixtures fixtures;

    @BeforeEach
    void fixture() {
        fixtures = new TestFixtures(users, rooms, encoder, jwt);
    }

    @Test
    void landlordAsksAndAdminApproves() throws Exception {
        User landlord = fixtures.user(Role.LANDLORD, true);
        User admin = fixtures.user(Role.ADMIN, true);

        mvc.perform(post(REQUEST).header("Authorization", fixtures.bearer(landlord)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
        mvc.perform(patch("/api/admin/moderation/verifications/{id}", landlord.getId())
                        .header("Authorization", fixtures.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true,\"note\":\"Identity checked\"}"))
                .andExpect(status().is2xxSuccessful());
        assertThat(statusOf(landlord)).isEqualTo(VerificationStatus.VERIFIED);

        // Asking again must not throw away the badge.
        mvc.perform(post(REQUEST).header("Authorization", fixtures.bearer(landlord)))
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));
    }

    @Test
    void tenantsUnconfirmedEmailsAndMissingPhonesAreRefused() throws Exception {
        mvc.perform(post(REQUEST).header("Authorization", fixtures.bearer(fixtures.user(Role.TENANT, true))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(REQUEST).header("Authorization", fixtures.bearer(fixtures.user(Role.LANDLORD, false))))
                .andExpect(status().isForbidden());

        User noPhone = fixtures.user(Role.LANDLORD, true);
        noPhone.setPhone(null);
        users.save(noPhone);
        mvc.perform(post(REQUEST).header("Authorization", fixtures.bearer(noPhone)))
                .andExpect(status().isBadRequest());
    }

    private VerificationStatus statusOf(User user) {
        return users.findById(user.getId()).orElseThrow().getVerificationStatus();
    }
}
