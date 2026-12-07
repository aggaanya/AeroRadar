package com.aeroradar.AeroRadar.websocket;

import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;

import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import java.util.UUID;

record RadarMessage(Type type, UUID streamId, long sequenceNumber, String timestamp, Payload payload) {
    static final DateTimeFormatter TIMESTAMP = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();

    enum Type { SNAPSHOT, AIRCRAFT_UPDATE, VALIDATION_ERROR }

    sealed interface Payload permits Snapshot, Update, ValidationError {}

    record Snapshot(List<AircraftWireState> aircraft) implements Payload {
        Snapshot {
            aircraft = List.copyOf(aircraft);
        }
    }

    record Update(AircraftWireState aircraft) implements Payload {}

    record ValidationError(String code, String aircraftId, String field, Object receivedValue,
                           Long lastAcceptedSequenceNumber) implements Payload {}

    record AircraftWireState(String aircraftId, String callsign, double x, double y, String altitude,
                             int heading, int speed, AircraftStatus status) {
        static AircraftWireState from(AircraftState state, AircraftStatus status) {
            return new AircraftWireState(state.aircraftId(), state.callsign(), state.x(), state.y(),
                    Integer.toString(state.altitude()), state.heading(), state.speed(), status);
        }
    }
}
