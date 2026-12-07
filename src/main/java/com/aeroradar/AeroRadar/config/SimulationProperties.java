package com.aeroradar.AeroRadar.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

import static com.aeroradar.AeroRadar.model.AircraftState.MAX_SPEED_KNOTS;

@ConfigurationProperties("aeroradar.simulation")
public record SimulationProperties(
        @DefaultValue("" + DEFAULT_WIDTH) int width,
        @DefaultValue("" + DEFAULT_HEIGHT) int height,
        @DefaultValue("250ms") Duration tickDuration,
        @DefaultValue("0.04") double movementScale,
        @DefaultValue("250ms") Duration initialLoadingDuration
) {
    public static final int DEFAULT_WIDTH = 960;
    public static final int DEFAULT_HEIGHT = 640;
    public static final int INSET = 12;

    public SimulationProperties {
        if (width <= 2 * INSET || height <= 2 * INSET) {
            throw new IllegalArgumentException("Simulation dimensions must exceed twice the marker inset");
        }
        if (tickDuration == null || tickDuration.isNegative() || tickDuration.isZero()
                || tickDuration.getNano() % 1_000_000 != 0) {
            throw new IllegalArgumentException("Tick duration must be positive and use whole milliseconds");
        }
        if (initialLoadingDuration == null || initialLoadingDuration.isNegative()
                || initialLoadingDuration.getNano() % 1_000_000 != 0) {
            throw new IllegalArgumentException("Loading duration must be nonnegative and use whole milliseconds");
        }
        if (!Double.isFinite(movementScale) || movementScale <= 0) {
            throw new IllegalArgumentException("Movement scale must be finite and positive");
        }
        double maxStep = distance(MAX_SPEED_KNOTS, tickDuration, movementScale);
        if (maxStep >= Math.min(width, height) - 2 * INSET) {
            throw new IllegalArgumentException("Maximum movement in one tick must be shorter than either axis span");
        }
    }

    public double distancePerTick(int speedKnots) {
        return distance(speedKnots, tickDuration, movementScale);
    }

    private static double distance(int speedKnots, Duration tickDuration, double movementScale) {
        double seconds = tickDuration.getSeconds() + tickDuration.getNano() / 1_000_000_000.0;
        return speedKnots * seconds * movementScale;
    }
}
