package com.aeroradar.AeroRadar.websocket;

import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadarMessageSerializationTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID STREAM = UUID.fromString("fd93a9a2-1d19-4a70-945f-8dae351fa315");
    private static final Instant SAMPLE_TIME = Instant.parse("2026-01-01T00:00:00.250Z");

    @Test
    void updateMatchesThePublishedShapeWithStringAltitudeAndOnlyTransportMetadata() throws Exception {
        AircraftState state = new AircraftState("AR-01", "AERO01", 124.4, 120, 35_000, 90, 440,
                AircraftStatus.ACTIVE, 24, SAMPLE_TIME);
        var payload = new RadarMessage.Update(RadarMessage.AircraftWireState.from(state, state.status()));
        var message = new RadarMessage(RadarMessage.Type.AIRCRAFT_UPDATE, STREAM, 2,
                RadarMessage.TIMESTAMP.format(SAMPLE_TIME), payload);

        assertEquals(JSON.readTree("""
                {
                  "type": "AIRCRAFT_UPDATE",
                  "streamId": "fd93a9a2-1d19-4a70-945f-8dae351fa315",
                  "sequenceNumber": 2,
                  "timestamp": "2026-01-01T00:00:00.250Z",
                  "payload": {
                    "aircraft": {"aircraftId":"AR-01","callsign":"AERO01","x":124.4,"y":120.0,
                      "altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}
                  }
                }
                """), encode(message));
    }

    @Test
    void snapshotCopiesItsPayloadAndFormatsZeroFractionWithThreeDigits() throws Exception {
        AircraftState state = new AircraftState("AR-01", "AERO01", 120, 120, 0, 90, 440,
                AircraftStatus.ACTIVE, 24, Instant.EPOCH);
        var aircraft = new ArrayList<>(List.of(RadarMessage.AircraftWireState.from(state, AircraftStatus.LOADING)));
        var payload = new RadarMessage.Snapshot(aircraft);
        aircraft.clear();
        JsonNode snapshot = encode(new RadarMessage(RadarMessage.Type.SNAPSHOT, STREAM, 1,
                RadarMessage.TIMESTAMP.format(Instant.EPOCH), payload));
        assertEquals("SNAPSHOT", snapshot.path("type").asText());
        assertEquals("1970-01-01T00:00:00.000Z", snapshot.path("timestamp").asText());
        assertTrue(snapshot.path("sequenceNumber").isIntegralNumber());
        assertEquals(1, snapshot.path("sequenceNumber").asInt());
        assertEquals(1, snapshot.at("/payload/aircraft").size());
        assertTrue(snapshot.at("/payload/aircraft/0/altitude").isTextual());
        assertEquals("0", snapshot.at("/payload/aircraft/0/altitude").asText());
        assertEquals("LOADING", snapshot.at("/payload/aircraft/0/status").asText());
    }

    private static JsonNode encode(RadarMessage message) throws Exception {
        return JSON.readTree(JSON.writerFor(RadarMessage.class).writeValueAsString(message));
    }
}
