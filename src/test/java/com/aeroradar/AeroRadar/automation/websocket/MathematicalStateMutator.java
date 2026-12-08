package com.aeroradar.AeroRadar.automation.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Objects;
import java.util.function.Predicate;

public final class MathematicalStateMutator implements FrameMutationPolicy {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final String id;
    private final Predicate<InterceptedFrame.Metadata> selector;
    private final JsonNode altitude;

    public MathematicalStateMutator(String id, Predicate<InterceptedFrame.Metadata> selector, JsonNode altitude) {
        this.id = Objects.requireNonNull(id);
        this.selector = Objects.requireNonNull(selector);
        this.altitude = Objects.requireNonNull(altitude).deepCopy();
        if (!altitude.isValueNode()) throw new IllegalArgumentException("An altitude mutation must be a scalar");
    }

    @Override
    public Mutation mutate(String raw, InterceptedFrame.Metadata metadata) {
        if (metadata.error() != null || !"AIRCRAFT_UPDATE".equals(metadata.messageType()) || !selector.test(metadata)) {
            return null;
        }
        try {
            JsonNode message = JSON.readTree(raw);
            if (!(message.at("/payload/aircraft") instanceof ObjectNode aircraft)
                    || !aircraft.path("altitude").isTextual()) return null;
            JsonNode original = aircraft.replace("altitude", altitude);
            return new Mutation(id, JSON.writeValueAsString(message), original, altitude);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("Cannot mutate a selected radar frame", invalid);
        }
    }
}
