package com.aeroradar.AeroRadar.simulation;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AircraftMovementCalculatorTest {
    private static final double TOLERANCE = 1e-9;
    private final AircraftMovementCalculator movement = new AircraftMovementCalculator(
            new SimulationProperties(960, 640, Duration.ofMillis(250), 0.04, Duration.ofMillis(250)));

    @ParameterizedTest
    @CsvSource({"0,120,119", "90,121,120", "180,120,121", "270,119,120"})
    void movesInCardinalDirections(int heading, double x, double y) {
        assertPosition(movement.move(aircraft(120, 120, heading, 100)), x, y, heading);
    }

    @ParameterizedTest
    @CsvSource({
            "947.5,120,90,947.5,120,270",
            "947,120,90,948,120,270",
            "12.5,120,270,12.5,120,90",
            "120,627.5,180,120,627.5,0",
            "120,12.5,0,120,12.5,180",
            "948,628,135,947.2928932188,627.2928932188,315"
    })
    void reflectsAtWallsAndCorners(double x, double y, int heading,
                                   double expectedX, double expectedY, int expectedHeading) {
        assertPosition(movement.move(aircraft(x, y, heading, 100)), expectedX, expectedY, expectedHeading);
    }

    @Test
    void leavesStationaryAircraftUnchangedAtTheBoundary() {
        assertPosition(movement.move(aircraft(948, 628, 135, 0)), 948, 628, 135);
    }

    private static AircraftState aircraft(double x, double y, int heading, int speed) {
        return new AircraftState("AR-01", "AERO01", x, y, 35_000, heading, speed,
                AircraftStatus.ACTIVE, 1, Instant.EPOCH);
    }

    private static void assertPosition(AircraftMovementCalculator.Position position, double x, double y, int heading) {
        assertEquals(x, position.x(), TOLERANCE);
        assertEquals(y, position.y(), TOLERANCE);
        assertEquals(heading, position.heading());
    }
}
