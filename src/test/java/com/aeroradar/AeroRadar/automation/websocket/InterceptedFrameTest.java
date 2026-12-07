package com.aeroradar.AeroRadar.automation.websocket;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class InterceptedFrameTest {
    @Test
    void extractsOnlyDiagnosticsFromTheOriginalText() {
        String raw = """
                { "sequenceNumber": 2, "streamId": "fixture", "type": "AIRCRAFT_UPDATE",
                  "payload": { "aircraft": { "aircraftId": "AR-01", "altitude": "35000" } } }
                """;
        var metadata = InterceptedFrame.inspect(raw);
        var frame = new InterceptedFrame(2, 1, raw, metadata, 10, 12L, InterceptedFrame.ForwardingStatus.FORWARDED);
        assertEquals(raw, frame.rawJson());
        assertEquals("fixture", metadata.streamId());
        assertEquals("AIRCRAFT_UPDATE", metadata.messageType());
        assertEquals(2L, metadata.sequenceNumber());
        assertEquals("AR-01", metadata.aircraftId());
        assertNull(metadata.error());
    }

    @Test
    void reportsInvalidJsonAndUnusableMetadataWithoutCoercion() {
        assertEquals("INVALID_JSON", InterceptedFrame.inspect("{").error());
        assertEquals("INVALID_JSON", InterceptedFrame.inspect("{} {}").error());
        assertEquals("NON_TEXT_FRAME", InterceptedFrame.inspect(null).error());
        assertEquals("INVALID_ENVELOPE", InterceptedFrame.inspect("[]").error());
        var sequence = InterceptedFrame.inspect("""
                {"streamId":"fixture","type":"SNAPSHOT","sequenceNumber":"1"}
                """);
        assertEquals("INVALID_ENVELOPE_METADATA", sequence.error());
        assertNull(sequence.sequenceNumber());
        var identity = InterceptedFrame.inspect("""
                {"streamId":"fixture","type":"AIRCRAFT_UPDATE","sequenceNumber":2,"payload":{}}
                """);
        assertEquals("MISSING_AIRCRAFT_ID", identity.error());
        assertEquals(2L, identity.sequenceNumber());
    }
}
