package com.aeroradar.AeroRadar.automation.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MathematicalStateMutatorTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FRAME = """
            {"type":"AIRCRAFT_UPDATE","streamId":"fixture","sequenceNumber":2,
             "payload":{"aircraft":{"aircraftId":"AR-01","x":124.4,"altitude":"35000"}}}
            """;

    @Test
    void mutatesOnlyTheAltitudeScalarAndKeepsAllEnvelopeFields() throws Exception {
        var original = JSON.readTree(FRAME);
        for (String replacement : List.of("\"35000.75\"", "\"1e+7\"", "\"NaN\"", "\"Infinity\"",
                "\"99999999999999999999\"", "\"-35000\"", "35000", "null", "\"\"")) {
            var altitude = JSON.readTree(replacement);
            var mutator = new MathematicalStateMutator("test", meta -> meta.sequenceNumber() == 2, altitude);
            var change = mutator.mutate(FRAME, InterceptedFrame.inspect(FRAME));
            var altered = JSON.readTree(change.replacement());
            assertEquals(altitude, altered.at("/payload/aircraft/altitude"));
            assertEquals("35000", change.originalValue().asText());
            ((com.fasterxml.jackson.databind.node.ObjectNode) altered.at("/payload/aircraft"))
                    .set("altitude", change.originalValue());
            assertEquals(original, altered);
        }
    }

    @Test
    void skipsMalformedOrUnselectedFramesAndRejectsCompositeValues() throws Exception {
        var altitude = JSON.readTree("null");
        var selector = new MathematicalStateMutator("swap", frame -> frame.sequenceNumber() == 3, altitude);
        assertNull(selector.mutate(FRAME, InterceptedFrame.inspect(FRAME)));
        assertNull(selector.mutate("invalid", InterceptedFrame.inspect("invalid")));
        assertThrows(IllegalArgumentException.class,
                () -> new MathematicalStateMutator("swap", frame -> true, JSON.createObjectNode()));
    }
}
