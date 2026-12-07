package com.aeroradar.AeroRadar.validation;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.exception.AircraftValidationException;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.aeroradar.AeroRadar.model.AircraftUpdate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AircraftStateValidatorTest {
    private static final Instant TIME = Instant.parse("2026-01-01T00:00:00Z");
    private final AircraftStateValidator validator = new AircraftStateValidator(
            new SimulationProperties(960, 640, Duration.ofMillis(250), 0.04, Duration.ofMillis(250)));

    @ParameterizedTest
    @CsvSource({"0,0", "10000,10000", "35000,35000", "60000,60000"})
    void acceptsCanonicalAltitude(String raw, int feet) {
        assertEquals(feet, validator.validateAltitude(raw));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"35000.75", "1e+7", "-100", "NaN", "Infinity", " 35000", "35000 ", " ",
            "035000", "00", "+1", "1_000", "１００", "35000\n"})
    void preservesOriginalMalformedAltitudeInStructuredError(String raw) {
        assertError("INVALID_ALTITUDE_FORMAT", "altitude", raw, () -> validator.validateAltitude(raw));
    }

    @ParameterizedTest
    @ValueSource(strings = {"60001", "99999"})
    void rejectsCanonicalAltitudeAboveRange(String raw) {
        assertError("ALTITUDE_OUT_OF_RANGE", "altitude", raw, () -> validator.validateAltitude(raw));
    }

    @ParameterizedTest
    @ValueSource(doubles = {11.999, 948.001, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsInvalidX(double x) {
        assertError("INVALID_COORDINATE", "x", x, () -> validate(x, 120, 90, 440, 1, TIME));
    }

    @ParameterizedTest
    @ValueSource(doubles = {11.999, 628.001, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsInvalidY(double y) {
        assertError("INVALID_COORDINATE", "y", y, () -> validate(120, y, 90, 440, 1, TIME));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 360})
    void rejectsInvalidHeading(int heading) {
        assertError("INVALID_HEADING", "heading", heading, () -> validate(120, 120, heading, 440, 1, TIME));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 701})
    void rejectsInvalidSpeed(int speed) {
        assertError("INVALID_SPEED", "speed", speed, () -> validate(120, 120, 90, speed, 1, TIME));
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, 0, 9_007_199_254_740_992L})
    void rejectsInvalidSequence(long sequence) {
        assertError("INVALID_SEQUENCE_NUMBER", "sequenceNumber", sequence,
                () -> validate(120, 120, 90, 440, sequence, TIME));
    }

    @Test
    void validatesTimestampAndInclusiveNumericBoundaries() {
        assertError("INVALID_TIMESTAMP", "timestamp", null, () -> validate(120, 120, 90, 440, 1, null));
        Instant tooPrecise = TIME.plusNanos(1);
        assertError("INVALID_TIMESTAMP", "timestamp", tooPrecise,
                () -> validate(120, 120, 90, 440, 1, tooPrecise));
        validate(12, 12, 0, 0, 1, TIME);
        validate(948, 628, 359, 700, AircraftStateValidator.MAX_SEQUENCE_NUMBER, TIME.plusMillis(1));
    }

    @Test
    void rejectsMissingIdentityAndCallsignMismatch() {
        assertError("INVALID_AIRCRAFT_ID", "aircraftId", null, () -> validateUpdate(null, "AERO01", AircraftStatus.ACTIVE));
        assertError("INVALID_AIRCRAFT_ID", "aircraftId", "AR-99", () -> validateUpdate("AR-99", "AERO01", AircraftStatus.ACTIVE));
        assertError("INVALID_CALLSIGN", "callsign", "AERO02", () -> validateUpdate("AR-01", "AERO02", AircraftStatus.ACTIVE));
        assertError("INVALID_CALLSIGN", "callsign", null, () -> validateUpdate("AR-01", null, AircraftStatus.ACTIVE));
    }

    @Test
    void rejectsMissingOrDiagnosticStatusesAtTheAuthoritativeBoundary() {
        for (AircraftStatus status : new AircraftStatus[]{null, AircraftStatus.STALE, AircraftStatus.ERROR}) {
            assertError("INVALID_STATUS", "status", status, () -> validateUpdate("AR-01", "AERO01", status));
        }
    }

    private void validate(double x, double y, int heading, int speed, long sequence, Instant time) {
        validator.validate(new AircraftState("AR-01", "AERO01", x, y, 35_000, heading, speed,
                AircraftStatus.ACTIVE, sequence, time));
    }

    private void validateUpdate(String id, String callsign, AircraftStatus status) {
        validator.validateUpdate(new AircraftUpdate(id, callsign, 120, 120, "35000", 90, 440, status), 2, TIME);
    }

    private static void assertError(String code, String field, Object value, Runnable action) {
        AircraftValidationException error = assertThrows(AircraftValidationException.class, action::run);
        assertEquals(code, error.code());
        assertEquals(field, error.field());
        assertEquals(value, error.rejectedValue());
        assertFalse(error.getMessage().isBlank());
    }
}
