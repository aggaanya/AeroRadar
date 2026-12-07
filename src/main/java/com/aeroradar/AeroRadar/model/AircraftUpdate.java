package com.aeroradar.AeroRadar.model;

/**
 * Candidate payload with altitude in its original string form. The simulation assigns metadata.
 */
public record AircraftUpdate(
        String aircraftId,
        String callsign,
        double x,
        double y,
        String altitude,
        int heading,
        int speed,
        AircraftStatus status
) {
}
