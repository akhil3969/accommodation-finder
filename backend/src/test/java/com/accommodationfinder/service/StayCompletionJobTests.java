package com.accommodationfinder.service;

import com.accommodationfinder.model.*;
import com.accommodationfinder.repository.BookingRepository;
import com.accommodationfinder.repository.NotificationRepository;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class StayCompletionJobTests {

    @Autowired private StayCompletionJob job;
    @Autowired private BookingRepository bookings;
    @Autowired private NotificationRepository notifications;
    @Autowired private UserRepository users;
    @Autowired private RoomRepository rooms;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwt;
    private User tenant;
    private Room room;

    @BeforeEach
    void fixture() {
        TestFixtures fixtures = new TestFixtures(users, rooms, encoder, jwt);
        tenant = fixtures.user(Role.TENANT, true);
        room = fixtures.room(fixtures.user(Role.LANDLORD, true));
    }

    @Test
    void completesAFinishedStayOnceAndTellsTheTenant() {
        Long id = booking(BookingStatus.CONFIRMED, LocalDate.now().minusDays(1));
        job.run();
        job.run();
        assertThat(statusOf(id)).isEqualTo(BookingStatus.COMPLETED);
        assertThat(notifications.countByRecipientIdAndReadFalse(tenant.getId())).isEqualTo(1);
    }

    @Test
    void leavesOngoingAndUnconfirmedStaysAlone() {
        Long leavingToday = booking(BookingStatus.CONFIRMED, LocalDate.now());
        Long neverAccepted = booking(BookingStatus.PENDING, LocalDate.now().minusDays(1));
        job.run();
        assertThat(statusOf(leavingToday)).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(statusOf(neverAccepted)).isEqualTo(BookingStatus.PENDING);
    }

    private Long booking(BookingStatus status, LocalDate checkOut) {
        Booking booking = new Booking();
        booking.setRoom(room);
        booking.setTenant(tenant);
        booking.setCheckIn(checkOut.minusDays(30));
        booking.setCheckOut(checkOut);
        booking.setGuests(1);
        booking.setTotalPrice(BigDecimal.valueOf(850));
        booking.setStatus(status);
        return bookings.save(booking).getId();
    }

    private BookingStatus statusOf(Long id) {
        return bookings.findById(id).orElseThrow().getStatus();
    }
}
