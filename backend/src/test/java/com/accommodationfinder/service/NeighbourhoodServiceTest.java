package com.accommodationfinder.service;

import com.accommodationfinder.model.Room;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class NeighbourhoodServiceTest {

    @Test
    void sayingNothingIsNearbyNeedsAnAnswerFromTheMapService() {
        Room room = new Room();
        room.setId(1L);
        room.setLatitude(BigDecimal.valueOf(48.85));
        room.setLongitude(BigDecimal.valueOf(2.35));

        var info = new NeighbourhoodService(new ObjectMapper(), "http://unused.invalid", false).forRoom(room, null);

        assertThat(info.dataAvailable()).isFalse();
        assertThat(info.highlights()).isEmpty();
        assertThat(info.dataNote()).contains("could not reach the map service");
    }
}
