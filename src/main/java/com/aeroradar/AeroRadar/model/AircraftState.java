package com.aeroradar.AeroRadar.model;

import java.time.Instant;

public record AircraftState(
        String aircraftId,
        String callsign,
        double x,
        double y,
        int altitude,
        int heading,
        int speed,
        AircraftStatus status,
        long sequenceNumber,
        Instant timestamp
) {
    public static final int MAX_SPEED_KNOTS = 700;
}
