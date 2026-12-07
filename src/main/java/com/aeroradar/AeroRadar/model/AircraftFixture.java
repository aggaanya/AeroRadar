package com.aeroradar.AeroRadar.model;

import java.util.List;

public record AircraftFixture(String aircraftId, String callsign, double x, double y,
                              int altitude, int heading, int speed) {

    public static final List<AircraftFixture> ROSTER = List.of(
            new AircraftFixture("AR-01", "AERO01", 120, 120, 35_000, 90, 440),
            new AircraftFixture("AR-02", "AERO02", 360, 120, 33_000, 135, 420),
            new AircraftFixture("AR-03", "AERO03", 640, 120, 31_000, 180, 410),
            new AircraftFixture("AR-04", "AERO04", 180, 420, 29_000, 225, 400),
            new AircraftFixture("AR-05", "AERO05", 440, 420, 27_000, 270, 380),
            new AircraftFixture("AR-06", "AERO06", 760, 420, 25_000, 315, 360)
    );
}
