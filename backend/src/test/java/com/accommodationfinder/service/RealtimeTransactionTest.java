package com.accommodationfinder.service;

import com.accommodationfinder.dto.RoomDtos.AvailabilityEvent;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.Mockito.*;

class RealtimeTransactionTest {
    @Test
    void holdsEventsUntilCommitAndDiscardsThemOnRollback() {
        var broker = mock(SimpMessagingTemplate.class);
        var service = new NotificationService(broker);
        var event = new AvailabilityEvent(1L, false, "Studio", "Paris");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.availabilityChanged(event);
            verifyNoInteractions(broker);
            for (var callback : TransactionSynchronizationManager.getSynchronizations()) {
                callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
            verifyNoInteractions(broker);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.availabilityChanged(event);
            verifyNoInteractions(broker);
            for (var callback : TransactionSynchronizationManager.getSynchronizations()) callback.afterCommit();
            verify(broker).convertAndSend("/topic/rooms/availability", event);
            verify(broker).convertAndSend("/topic/rooms/1/availability", event);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
