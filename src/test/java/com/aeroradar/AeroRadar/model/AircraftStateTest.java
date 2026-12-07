package com.aeroradar.AeroRadar.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class AircraftStateTest {
    @Test
    void preservesValuesAndUsesRecordEquality() {
        Instant timestamp = Instant.parse("2026-01-01T00:00:00.250Z");
        AircraftState state = new AircraftState("AR-01", "AERO01", 124.4, 120, 35_000, 90, 440,
                AircraftStatus.ACTIVE, 2, timestamp);
        AircraftState equivalent = new AircraftState("AR-01", "AERO01", 124.4, 120, 35_000, 90, 440,
                AircraftStatus.ACTIVE, 2, timestamp);
        AircraftState later = new AircraftState("AR-01", "AERO01", 124.4, 120, 35_000, 90, 440,
                AircraftStatus.ACTIVE, 3, timestamp);

        assertAll(
                () -> assertEquals("AR-01", state.aircraftId()),
                () -> assertEquals("AERO01", state.callsign()),
                () -> assertEquals(124.4, state.x()),
                () -> assertEquals(120, state.y()),
                () -> assertEquals(35_000, state.altitude()),
                () -> assertEquals(90, state.heading()),
                () -> assertEquals(440, state.speed()),
                () -> assertEquals(AircraftStatus.ACTIVE, state.status()),
                () -> assertEquals(2, state.sequenceNumber()),
                () -> assertEquals(timestamp, state.timestamp()),
                () -> assertEquals(equivalent, state),
                () -> assertEquals(equivalent.hashCode(), state.hashCode()),
                () -> assertNotEquals(state, later)
        );
    }
}
