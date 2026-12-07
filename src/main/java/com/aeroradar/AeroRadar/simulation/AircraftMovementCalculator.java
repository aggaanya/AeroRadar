package com.aeroradar.AeroRadar.simulation;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.model.AircraftState;

import static com.aeroradar.AeroRadar.config.SimulationProperties.INSET;

final class AircraftMovementCalculator {
    private final SimulationProperties properties;

    AircraftMovementCalculator(SimulationProperties properties) {
        this.properties = properties;
    }

    Position move(AircraftState aircraft) {
        int heading = aircraft.heading();
        double radians = StrictMath.toRadians(heading);
        double distance = properties.distancePerTick(aircraft.speed());
        double dx = heading % 180 == 0 ? 0 : distance * StrictMath.sin(radians);
        double dy = heading % 180 == 90 ? 0 : -distance * StrictMath.cos(radians);

        double maxX = properties.width() - INSET;
        double maxY = properties.height() - INSET;
        double x = aircraft.x() + dx;
        double y = aircraft.y() + dy;
        if (hitsBoundary(x, dx, maxX)) {
            x = reflect(x, dx, maxX);
            heading = (360 - heading) % 360;
        }
        if (hitsBoundary(y, dy, maxY)) {
            y = reflect(y, dy, maxY);
            heading = (540 - heading) % 360;
        }
        return new Position(Math.clamp(x, INSET, maxX), Math.clamp(y, INSET, maxY), heading);
    }

    private static boolean hitsBoundary(double coordinate, double delta, double max) {
        return (delta < 0 && coordinate <= INSET) || (delta > 0 && coordinate >= max);
    }

    private static double reflect(double coordinate, double delta, double max) {
        double boundary = delta < 0 ? INSET : max;
        return 2 * boundary - coordinate;
    }

    record Position(double x, double y, int heading) {}
}
