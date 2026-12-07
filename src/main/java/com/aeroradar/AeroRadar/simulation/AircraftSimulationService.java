package com.aeroradar.AeroRadar.simulation;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.exception.AircraftValidationException;
import com.aeroradar.AeroRadar.model.AircraftFixture;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.aeroradar.AeroRadar.model.AircraftUpdate;
import com.aeroradar.AeroRadar.validation.AircraftStateValidator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.aeroradar.AeroRadar.config.SimulationProperties.DEFAULT_HEIGHT;
import static com.aeroradar.AeroRadar.config.SimulationProperties.DEFAULT_WIDTH;
import static com.aeroradar.AeroRadar.config.SimulationProperties.INSET;

public final class AircraftSimulationService {
    private final SimulationProperties properties;
    private final Clock clock;
    private final AircraftStateValidator validator;
    private final AircraftMovementCalculator movementCalculator;

    private Map<String, AircraftState> aircraft;
    private Duration logicalElapsed;
    private int nextAircraftIndex;
    private long sequenceNumber;
    private Instant lastTimestamp;

    public AircraftSimulationService(SimulationProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties);
        this.clock = Objects.requireNonNull(clock);
        validator = new AircraftStateValidator(properties);
        movementCalculator = new AircraftMovementCalculator(properties);
        reset();
    }

    public synchronized List<AircraftState> snapshot() {
        return List.copyOf(aircraft.values());
    }

    public synchronized Optional<AircraftState> findById(String aircraftId) {
        return Optional.ofNullable(aircraft.get(aircraftId));
    }

    public synchronized AircraftState advanceTick() {
        String id = AircraftFixture.ROSTER.get(nextAircraftIndex).aircraftId();
        AircraftState previous = aircraft.get(id);
        Duration nextElapsed = logicalElapsed.plus(properties.tickDuration());
        AircraftMovementCalculator.Position position = movementCalculator.move(previous);
        AircraftState next = validator.validate(new AircraftState(
                id, previous.callsign(), position.x(), position.y(), previous.altitude(), position.heading(),
                previous.speed(), statusAt(nextElapsed), sequenceNumber + 1, nextTimestamp()));

        commit(next);
        logicalElapsed = nextElapsed;
        nextAircraftIndex = (nextAircraftIndex + 1) % AircraftFixture.ROSTER.size();
        return next;
    }

    /**
     * Applies a manual update between ticks. Manual updates consume a revision without advancing logical time.
     */
    public synchronized AircraftState applyUpdate(AircraftUpdate update) {
        AircraftState next = validator.validateUpdate(update, sequenceNumber + 1, nextTimestamp());
        if (next.status() != statusAt(logicalElapsed)) {
            throw new AircraftValidationException("INVALID_STATUS_TRANSITION", "status", next.status(),
                    "Update status must match the current logical loading duration");
        }
        commit(next);
        return next;
    }

    public synchronized void reset() {
        Instant timestamp = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Map<String, AircraftState> initial = new LinkedHashMap<>();
        for (AircraftFixture entry : AircraftFixture.ROSTER) {
            AircraftState state = validator.validate(new AircraftState(entry.aircraftId(), entry.callsign(),
                    scaleCoordinate(entry.x(), DEFAULT_WIDTH, properties.width()),
                    scaleCoordinate(entry.y(), DEFAULT_HEIGHT, properties.height()),
                    entry.altitude(), entry.heading(), entry.speed(), AircraftStatus.LOADING, 1, timestamp));
            initial.put(state.aircraftId(), state);
        }
        aircraft = initial;
        logicalElapsed = Duration.ZERO;
        nextAircraftIndex = 0;
        sequenceNumber = 1;
        lastTimestamp = timestamp;
    }

    private AircraftStatus statusAt(Duration elapsed) {
        return elapsed.compareTo(properties.initialLoadingDuration()) < 0
                ? AircraftStatus.LOADING : AircraftStatus.ACTIVE;
    }

    private Instant nextTimestamp() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return now.isBefore(lastTimestamp) ? lastTimestamp : now;
    }

    private void commit(AircraftState state) {
        aircraft.put(state.aircraftId(), state);
        sequenceNumber = state.sequenceNumber();
        lastTimestamp = state.timestamp();
    }

    private static double scaleCoordinate(double coordinate, int defaultDimension, int dimension) {
        return INSET + (coordinate - INSET) * ((double) (dimension - 2 * INSET) / (defaultDimension - 2 * INSET));
    }
}
