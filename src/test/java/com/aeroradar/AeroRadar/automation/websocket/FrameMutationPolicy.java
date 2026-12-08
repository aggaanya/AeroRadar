package com.aeroradar.AeroRadar.automation.websocket;

import com.fasterxml.jackson.databind.JsonNode;

@FunctionalInterface
public interface FrameMutationPolicy {
    FrameMutationPolicy IDENTITY = (raw, metadata) -> null;

    /** Returns a replacement for a matching frame. All other frames retain their original bytes. */
    Mutation mutate(String raw, InterceptedFrame.Metadata metadata);

    record Mutation(String id, String replacement, JsonNode originalValue, JsonNode replacementValue) {}
}
