package com.aeroradar.AeroRadar.automation.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import static com.aeroradar.AeroRadar.validation.AircraftStateValidator.MAX_SEQUENCE_NUMBER;

public record InterceptedFrame(long index, long connectionId, String rawJson, Metadata metadata,
                               long interceptedNanos, Long forwardingNanos, ForwardingStatus forwardingStatus) {
    private static final ObjectReader JSON = new ObjectMapper().reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public enum ForwardingStatus { FORWARDED, FAILED, CONNECTION_CLOSED, CANCELLED, OVERFLOW }

    public record Metadata(String streamId, String messageType, Long sequenceNumber, String aircraftId, String error) {}

    static Metadata inspect(String rawJson) {
        if (rawJson == null) {
            return unavailable("NON_TEXT_FRAME");
        }
        try {
            JsonNode root = JSON.readTree(rawJson);
            if (root == null || !root.isObject()) {
                return unavailable("INVALID_ENVELOPE");
            }
            String stream = text(root.path("streamId"));
            String type = text(root.path("type"));
            JsonNode sequenceNode = root.path("sequenceNumber");
            Long sequence = sequenceNode.isIntegralNumber() && sequenceNode.canConvertToLong()
                    && sequenceNode.longValue() > 0 && sequenceNode.longValue() <= MAX_SEQUENCE_NUMBER
                    ? sequenceNode.longValue() : null;
            String aircraft = switch (type == null ? "" : type) {
                case "AIRCRAFT_UPDATE" -> text(root.at("/payload/aircraft/aircraftId"));
                case "VALIDATION_ERROR" -> text(root.at("/payload/aircraftId"));
                default -> null;
            };
            String error = stream == null || type == null || sequence == null ? "INVALID_ENVELOPE_METADATA"
                    : "AIRCRAFT_UPDATE".equals(type) && aircraft == null ? "MISSING_AIRCRAFT_ID" : null;
            return new Metadata(stream, type, sequence, aircraft, error);
        } catch (JsonProcessingException invalid) {
            return unavailable("INVALID_JSON");
        }
    }

    private static Metadata unavailable(String error) {
        return new Metadata(null, null, null, null, error);
    }

    private static String text(JsonNode node) {
        return node.isTextual() && !node.textValue().isBlank() ? node.textValue() : null;
    }
}
