package com.aeroradar.AeroRadar.validation;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.exception.AircraftValidationException;
import com.aeroradar.AeroRadar.model.AircraftFixture;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.aeroradar.AeroRadar.model.AircraftUpdate;

import java.time.Instant;
import java.util.regex.Pattern;

import static com.aeroradar.AeroRadar.config.SimulationProperties.INSET;
import static com.aeroradar.AeroRadar.model.AircraftState.MAX_SPEED_KNOTS;

public final class AircraftStateValidator {
    public static final long MAX_SEQUENCE_NUMBER = 9_007_199_254_740_991L;
    public static final int MAX_ALTITUDE_FEET = 60_000;
    public static final int MAX_HEADING = 359;
    private static final Pattern CANONICAL_ALTITUDE = Pattern.compile("0|[1-9][0-9]{0,4}");

    private final SimulationProperties properties;

    public AircraftStateValidator(SimulationProperties properties) {
        this.properties = properties;
    }

    public int validateAltitude(String altitude) {
        if (altitude == null || !CANONICAL_ALTITUDE.matcher(altitude).matches()) {
            throw new AircraftValidationException("INVALID_ALTITUDE_FORMAT", "altitude", altitude,
                    "Altitude must be a canonical unsigned decimal string");
        }
        int feet = Integer.parseInt(altitude);
        validateAltitudeRange(feet, altitude);
        return feet;
    }

    public AircraftState validateUpdate(AircraftUpdate update, long sequenceNumber, Instant timestamp) {
        if (update == null) {
            throw new AircraftValidationException("INVALID_STATE", "aircraft", null, "An aircraft update is required");
        }
        int altitude = validateAltitude(update.altitude());
        return validate(new AircraftState(update.aircraftId(), update.callsign(), update.x(), update.y(),
                altitude, update.heading(), update.speed(), update.status(), sequenceNumber, timestamp));
    }

    public AircraftState validate(AircraftState state) {
        if (state == null) {
            throw new AircraftValidationException("INVALID_STATE", "aircraft", null, "An aircraft state is required");
        }
        AircraftFixture fixture = AircraftFixture.ROSTER.stream()
                .filter(entry -> entry.aircraftId().equals(state.aircraftId()))
                .findFirst()
                .orElseThrow(() -> new AircraftValidationException("INVALID_AIRCRAFT_ID",
                        "aircraftId", state.aircraftId(), "Aircraft ID must match the fictional roster"));
        if (!fixture.callsign().equals(state.callsign())) {
            throw new AircraftValidationException("INVALID_CALLSIGN", "callsign", state.callsign(),
                    "Callsign must match the roster entry for the aircraft ID");
        }
        validateCoordinate("x", state.x(), properties.width() - INSET);
        validateCoordinate("y", state.y(), properties.height() - INSET);
        validateAltitudeRange(state.altitude(), state.altitude());
        validateRange("INVALID_HEADING", "heading", state.heading(), 0, MAX_HEADING);
        validateRange("INVALID_SPEED", "speed", state.speed(), 0, MAX_SPEED_KNOTS);
        if (state.status() != AircraftStatus.LOADING && state.status() != AircraftStatus.ACTIVE) {
            throw new AircraftValidationException("INVALID_STATUS", "status", state.status(),
                    "Authoritative aircraft status must be LOADING or ACTIVE");
        }
        validateRange("INVALID_SEQUENCE_NUMBER", "sequenceNumber", state.sequenceNumber(), 1, MAX_SEQUENCE_NUMBER);
        Instant timestamp = state.timestamp();
        if (timestamp == null || timestamp.getNano() % 1_000_000 != 0) {
            throw new AircraftValidationException("INVALID_TIMESTAMP", "timestamp", timestamp,
                    "Timestamp must be a UTC instant with whole-millisecond precision");
        }
        return state;
    }

    private static void validateCoordinate(String field, double value, int max) {
        if (!Double.isFinite(value) || value < INSET || value > max) {
            throw new AircraftValidationException("INVALID_COORDINATE", field, value,
                    field + " must be finite and between " + INSET + " and " + max);
        }
    }

    private static void validateAltitudeRange(int feet, Object rejectedValue) {
        if (feet < 0 || feet > MAX_ALTITUDE_FEET) {
            throw new AircraftValidationException("ALTITUDE_OUT_OF_RANGE", "altitude", rejectedValue,
                    "Altitude must be between 0 and " + MAX_ALTITUDE_FEET + " feet");
        }
    }

    private static void validateRange(String code, String field, Number rejectedValue, long min, long max) {
        long value = rejectedValue.longValue();
        if (value < min || value > max) {
            throw new AircraftValidationException(code, field, rejectedValue,
                    field + " must be between " + min + " and " + max);
        }
    }
}
