package com.accommodationfinder.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import static org.assertj.core.api.Assertions.assertThat;

/** Regression: any visitor could once broadcast fake listings by sending straight to /topic. */
class WebSocketAuthChannelInterceptorTest {

    private final WebSocketAuthChannelInterceptor interceptor = new WebSocketAuthChannelInterceptor(null, null);

    @ParameterizedTest
    @CsvSource({
            "SEND, /app/chat.send, true",
            "SEND, /topic/rooms/new, false",
            "SEND, /user/victim@test.fr/queue/messages, false",
            "SEND, /queue/messages-user123, false",
            "SUBSCRIBE, /topic/rooms/new, true",
            "SUBSCRIBE, /user/queue/messages, true",
            "SUBSCRIBE, /queue/messages-user123, false",
    })
    void clientsMayOnlySendToTheAppAndListenToTopicsOrTheirOwnQueue(StompCommand command, String destination,
                                                                    boolean allowed) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setDestination(destination);
        Message<byte[]> frame = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThat(interceptor.preSend(frame, null) != null).isEqualTo(allowed);
    }
}
