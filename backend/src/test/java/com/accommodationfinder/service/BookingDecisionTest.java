package com.accommodationfinder.service;

import com.accommodationfinder.dto.BookingDtos.BookingDecisionRequest;
import com.accommodationfinder.exception.BadRequestException;
import com.accommodationfinder.exception.ConflictException;
import com.accommodationfinder.exception.ForbiddenException;
import com.accommodationfinder.mapper.BookingMapper;
import com.accommodationfinder.model.*;
import com.accommodationfinder.repository.BookingRepository;
import com.accommodationfinder.repository.RoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingDecisionTest {
    @Mock BookingRepository bookings;
    @Mock RoomRepository rooms;
    @Mock NotificationService realtime;
    @Mock UserNotificationService notifications;
    @Spy BookingMapper mapper = new BookingMapper();
    @InjectMocks BookingService service;
    User landlord;
    User tenant;
    Booking booking;

    @BeforeEach
    void fixture() {
        landlord = new User("Owner", "owner@test.fr", "hash", Role.LANDLORD);
        landlord.setId(1L);
        tenant = new User("Tenant", "tenant@test.fr", "hash", Role.TENANT);
        tenant.setId(2L);
        Room room = new Room();
        room.setId(10L);
        room.setLandlord(landlord);
        room.setAvailable(false);
        booking = new Booking();
        booking.setId(100L);
        booking.setRoom(room);
        booking.setTenant(tenant);
        booking.setCheckIn(LocalDate.now().minusDays(40));
        booking.setCheckOut(LocalDate.now());
        when(bookings.findByIdForUpdate(100L)).thenReturn(Optional.of(booking));
    }

    static Stream<Arguments> transitions() {
        return Arrays.stream(BookingStatus.values()).flatMap(from ->
            Arrays.stream(BookingStatus.values()).map(to -> Arguments.of(from, to)));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("transitions")
    void enforcesEveryDecisionTransition(BookingStatus from, BookingStatus to) {
        booking.setStatus(from);
        var request = new BookingDecisionRequest(to, "Original response");
        if (to == BookingStatus.PENDING || to == BookingStatus.CANCELLED) {
            assertThatThrownBy(() -> service.decide(100L, request, landlord))
                .isInstanceOf(BadRequestException.class);
        } else if (from == to) {
            assertThat(service.decide(100L, request, landlord).status()).isEqualTo(from);
            verify(bookings, never()).save(any());
            verifyNoInteractions(realtime, notifications);
        } else if ((from == BookingStatus.PENDING && (to == BookingStatus.CONFIRMED || to == BookingStatus.REJECTED))
                || (from == BookingStatus.CONFIRMED && to == BookingStatus.COMPLETED)) {
            when(bookings.save(booking)).thenReturn(booking);
            assertThat(service.decide(100L, request, landlord).status()).isEqualTo(to);
            verify(notifications).notify(any(), any(), any(), any(), any());
        } else {
            assertThatThrownBy(() -> service.decide(100L, request, landlord))
                .isInstanceOf(ConflictException.class);
            assertThat(booking.getStatus()).isEqualTo(from);
            verify(bookings, never()).save(any());
            verifyNoInteractions(realtime, notifications);
        }
    }

    @Test
    void cannotCompleteBeforeCheckOut() {
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setCheckOut(LocalDate.now().plusDays(1));
        assertThatThrownBy(() -> service.decide(100L,
            new BookingDecisionRequest(BookingStatus.COMPLETED, null), landlord))
            .isInstanceOf(ConflictException.class).hasMessageContaining("check-out");
        verify(bookings, never()).save(any());
    }

    @Test
    void repeatedDecisionPreservesResponseAndDoesNotNotifyAgain() {
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setLandlordResponse("Already accepted");
        assertThat(service.decide(100L, new BookingDecisionRequest(BookingStatus.CONFIRMED, "Retry"), landlord)
            .landlordResponse()).isEqualTo("Already accepted");
        verifyNoInteractions(realtime, notifications);
    }

    @Test
    void checksOwnershipBeforeAcknowledgingARetry() {
        booking.setStatus(BookingStatus.CONFIRMED);
        assertThatThrownBy(() -> service.decide(100L,
            new BookingDecisionRequest(BookingStatus.CONFIRMED, null), tenant))
            .isInstanceOf(ForbiddenException.class);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(BookingStatus.class)
    void cancellationOnlyChangesActiveBookings(BookingStatus from) {
        booking.setStatus(from);
        if (from == BookingStatus.PENDING || from == BookingStatus.CONFIRMED) {
            when(bookings.save(booking)).thenReturn(booking);
            assertThat(service.cancel(100L, tenant).status()).isEqualTo(BookingStatus.CANCELLED);
            verify(notifications).notify(any(), any(), any(), any(), any());
        } else if (from == BookingStatus.CANCELLED) {
            assertThat(service.cancel(100L, tenant).status()).isEqualTo(BookingStatus.CANCELLED);
            verifyNoInteractions(realtime, notifications);
        } else {
            assertThatThrownBy(() -> service.cancel(100L, tenant)).isInstanceOf(ConflictException.class);
            verify(bookings, never()).save(any());
        }
    }

    @Test
    void landlordCannotCancelAsTenant() {
        assertThatThrownBy(() -> service.cancel(100L, landlord)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void landlordCanCallOffAnAcceptedStayOnlyBeforeItStarts() {
        booking.setStatus(BookingStatus.CONFIRMED);
        assertThatThrownBy(() -> service.cancel(100L, landlord))
            .isInstanceOf(ConflictException.class).hasMessageContaining("already started");
        booking.setCheckIn(LocalDate.now().plusDays(5));
        booking.setCheckOut(LocalDate.now().plusDays(60));
        when(bookings.save(booking)).thenReturn(booking);
        assertThat(service.cancel(100L, landlord).status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(booking.getRoom().getAvailable()).isFalse();
        verify(notifications).notify(eq(tenant), any(), any(), any(), any());
    }
}
