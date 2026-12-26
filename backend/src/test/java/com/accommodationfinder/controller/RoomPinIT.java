package com.accommodationfinder.controller;

import com.accommodationfinder.model.Role;
import com.accommodationfinder.model.Room;
import com.accommodationfinder.model.User;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.service.GeocodingService;
import com.accommodationfinder.service.GeocodingService.GeocodeResult;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The map pin must follow the address when a landlord edits a listing. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RoomPinIT {

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private RoomRepository rooms;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwt;
    @MockitoBean private GeocodingService geocoding;
    private TestFixtures fixtures;
    private User landlord;
    private Room room;

    @BeforeEach
    void parisListing() {
        fixtures = new TestFixtures(users, rooms, encoder, jwt);
        landlord = fixtures.user(Role.LANDLORD, true);
        room = fixtures.room(landlord);
        room.setAddress("1 rue de Rivoli");
        room.setPostalCode("75001");
        room.setLatitude(new BigDecimal("48.85"));
        room.setLongitude(new BigDecimal("2.35"));
        room = rooms.save(room);
    }

    @Test
    void newAddressMovesThePinEvenWhenTheFormSendsTheOldCoordinates() throws Exception {
        when(geocoding.geocode(any(), any(), any())).thenReturn(Optional.of(new GeocodeResult(
                new BigDecimal("48.80"), new BigDecimal("2.51"), null, "94500", "Champigny-sur-Marne", "94017", 0.9)));
        edit("2 rue Jean Jaures", "48.85", "2.35");
        assertPin("48.80", "2.51");
    }

    @Test
    void failedLookupRemovesTheWrongPin() throws Exception {
        when(geocoding.geocode(any(), any(), any())).thenReturn(Optional.empty());
        edit("2 rue Jean Jaures", "48.85", "2.35");
        assertThat(rooms.findById(room.getId()).orElseThrow().getLatitude()).isNull();
    }

    @Test
    void sameAddressOrHandPlacedPinIsNotLookedUpAgain() throws Exception {
        edit("1 rue de Rivoli", "48.85", "2.35");
        assertPin("48.85", "2.35");
        edit("2 rue Jean Jaures", "48.81", "2.52");
        assertPin("48.81", "2.52");
        verify(geocoding, never()).geocode(any(), any(), any());
    }

    private void edit(String address, String latitude, String longitude) throws Exception {
        mvc.perform(put("/api/rooms/{id}", room.getId())
                        .header("Authorization", fixtures.bearer(landlord))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Studio near the canal","city":"Paris","postalCode":"75001","price":850,
                                 "roomType":"STUDIO","address":"%s","latitude":%s,"longitude":%s}
                                """.formatted(address, latitude, longitude)))
                .andExpect(status().isOk());
    }

    private void assertPin(String latitude, String longitude) {
        Room saved = rooms.findById(room.getId()).orElseThrow();
        assertThat(saved.getLatitude()).isEqualByComparingTo(latitude);
        assertThat(saved.getLongitude()).isEqualByComparingTo(longitude);
    }
}
