package com.accommodationfinder.service;

import com.accommodationfinder.repository.BookingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * Marks confirmed stays as completed once the check-out day has passed.
 *
 * <p>Only a completed stay can be reviewed. If the landlord were the only one able to
 * complete it, a landlord expecting a bad review could simply never press the button.
 */
@Component
public class StayCompletionJob {

    private static final Logger log = LoggerFactory.getLogger(StayCompletionJob.class);

    private final BookingRepository bookingRepository;
    private final BookingService bookingService;

    public StayCompletionJob(BookingRepository bookingRepository, BookingService bookingService) {
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
    }

    /** Hourly, so a server that was asleep or restarting overnight still catches up. */
    @Scheduled(cron = "${app.bookings.completion-cron:0 10 * * * *}")
    public void run() {
        List<Long> finished = bookingRepository.findIdsOfFinishedStays(LocalDate.now());
        for (Long id : finished) {
            try {
                // One transaction per booking: a failure must not undo the others.
                bookingService.completeFinishedStay(id);
            } catch (RuntimeException ex) {
                log.warn("Could not complete booking {}, will retry next run: {}", id, ex.getMessage());
            }
        }
    }
}
