package com.aeroradar.AeroRadar.simulation;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.exception.AircraftValidationException;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.aeroradar.AeroRadar.model.AircraftUpdate;
import com.aeroradar.AeroRadar.validation.AircraftStateValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AircraftSimulationServiceTest {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(START, ZoneOffset.UTC);
    private static final Duration TICK = Duration.ofMillis(250);
    private static final SimulationProperties DEFAULTS = new SimulationProperties(960, 640, TICK, 0.04, TICK);
    private static final List<String> IDS = List.of("AR-01", "AR-02", "AR-03", "AR-04", "AR-05", "AR-06");

    @Test
    void initializesExactFixtureAndReturnsAnImmutableSnapshot() {
        AircraftSimulationService service = new AircraftSimulationService(DEFAULTS, FIXED_CLOCK);
        List<AircraftState> snapshot = service.snapshot();
        AircraftStateValidator validator = new AircraftStateValidator(DEFAULTS);

        assertEquals(IDS, snapshot.stream().map(AircraftState::aircraftId).toList());
        assertEquals(List.of("AERO01", "AERO02", "AERO03", "AERO04", "AERO05", "AERO06"),
                snapshot.stream().map(AircraftState::callsign).toList());
        assertEquals(List.of(120.0, 360.0, 640.0, 180.0, 440.0, 760.0),
                snapshot.stream().map(AircraftState::x).toList());
        assertEquals(List.of(120.0, 120.0, 120.0, 420.0, 420.0, 420.0),
                snapshot.stream().map(AircraftState::y).toList());
        for (AircraftState state : snapshot) {
            assertEquals(state, validator.validate(state));
            assertEquals(START, state.timestamp());
            assertEquals(1, state.sequenceNumber());
            assertEquals(AircraftStatus.LOADING, state.status());
        }
        assertEquals(snapshot.getFirst(), service.findById("AR-01").orElseThrow());
        assertTrue(service.findById("AR-99").isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.removeFirst());
        service.advanceTick();
        assertEquals(120.0, snapshot.getFirst().x());
        assertEquals(124.4, service.snapshot().getFirst().x(), 1e-9);
    }

    @Test
    void reproducesRoundRobinHistoryAcrossBoundariesAndAfterReset() {
        AircraftSimulationService first = new AircraftSimulationService(DEFAULTS, FIXED_CLOCK);
        AircraftSimulationService second = new AircraftSimulationService(DEFAULTS, FIXED_CLOCK);
        AircraftStateValidator validator = new AircraftStateValidator(DEFAULTS);
        List<AircraftState> initial = first.snapshot();
        assertEquals(initial, second.snapshot());
        for (int tick = 0; tick < 1_500; tick++) {
            AircraftState update = first.advanceTick();
            assertEquals(second.advanceTick(), update);
            assertEquals(IDS.get(tick % IDS.size()), update.aircraftId());
            assertEquals(tick + 2, update.sequenceNumber());
            assertEquals(update, validator.validate(update));
            assertEquals(START, update.timestamp());
        }
        assertEquals(first.snapshot(), second.snapshot());
        AircraftState firstAircraft = first.findById("AR-01").orElseThrow();
        assertEquals(270, firstAircraft.heading());
        assertEquals(676, firstAircraft.x(), 1e-8);
        first.reset();
        assertEquals(initial, first.snapshot());
        AircraftState update = first.advanceTick();
        assertEquals("AR-01", update.aircraftId());
        assertEquals(2, update.sequenceNumber());
        assertEquals(124.4, update.x(), 1e-9);
    }

    @Test
    void derivesLoadingFromLogicalTicksAndRejectsIllegalTransitions() {
        SimulationProperties properties = new SimulationProperties(960, 640, TICK, 0.04, TICK.multipliedBy(3));
        AircraftSimulationService service = new AircraftSimulationService(properties, FIXED_CLOCK);
        AircraftUpdate earlyActive = update("35000", AircraftStatus.ACTIVE);
        assertEquals("INVALID_STATUS_TRANSITION",
                assertThrows(AircraftValidationException.class, () -> service.applyUpdate(earlyActive)).code());

        assertEquals(AircraftStatus.LOADING, service.advanceTick().status());
        assertEquals(AircraftStatus.LOADING, service.advanceTick().status());
        assertEquals(AircraftStatus.ACTIVE, service.advanceTick().status());
        assertEquals(AircraftStatus.LOADING, service.findById("AR-01").orElseThrow().status());
        for (int tick = 0; tick < 3; tick++) {
            assertEquals(AircraftStatus.ACTIVE, service.advanceTick().status());
        }
        assertEquals(AircraftStatus.ACTIVE, service.advanceTick().status());
        List<AircraftState> before = service.snapshot();
        AircraftUpdate invalidReversion = update("35000", AircraftStatus.LOADING);
        assertEquals("INVALID_STATUS_TRANSITION",
                assertThrows(AircraftValidationException.class, () -> service.applyUpdate(invalidReversion)).code());
        assertEquals(before, service.snapshot());
    }

    @Test
    void samplesInjectedClockAndKeepsNondecreasingMillisecondTimestamps() {
        AtomicReference<Instant> instant = new AtomicReference<>(START.plusNanos(123));
        AircraftSimulationService service = new AircraftSimulationService(DEFAULTS, new TestClock(instant, ZoneOffset.UTC));
        assertEquals(START, service.snapshot().getFirst().timestamp());
        instant.set(START.plusMillis(400).plusNanos(123));
        assertEquals(START.plusMillis(400), service.advanceTick().timestamp());
        instant.set(START.minusSeconds(1));
        AircraftState next = service.advanceTick();
        assertEquals(START.plusMillis(400), next.timestamp());
        assertEquals(3, next.sequenceNumber());
        service.reset();
        assertEquals(START.minusSeconds(1), service.snapshot().getFirst().timestamp());
    }

    @ParameterizedTest
    @ValueSource(strings = {"35000.75", "1e+7", "60001"})
    void rejectsInvalidUpdateAtomicallyAndKeepsSequenceAvailable(String rawAltitude) {
        AircraftSimulationService service = new AircraftSimulationService(DEFAULTS, FIXED_CLOCK);
        service.advanceTick();
        List<AircraftState> before = service.snapshot();
        AircraftUpdate invalid = update(rawAltitude, AircraftStatus.ACTIVE);
        AircraftValidationException error = assertThrows(AircraftValidationException.class,
                () -> service.applyUpdate(invalid));
        assertEquals("altitude", error.field());
        assertEquals(rawAltitude, error.rejectedValue());
        assertEquals(before, service.snapshot());

        AircraftState accepted = service.applyUpdate(update("60000", AircraftStatus.ACTIVE));
        assertEquals(3, accepted.sequenceNumber());
        assertEquals(60_000, accepted.altitude());
        assertEquals(200.0, accepted.x());
        assertEquals(before.subList(1, 6), service.snapshot().subList(1, 6));
        AircraftState nextTick = service.advanceTick();
        assertEquals("AR-02", nextTick.aircraftId());
        assertEquals(4, nextTick.sequenceNumber());
    }

    @Test
    void serializesConcurrentTicksAndKeepsSnapshotsComplete() throws Exception {
        AircraftSimulationService service = new AircraftSimulationService(DEFAULTS, FIXED_CLOCK);
        try (var executor = Executors.newFixedThreadPool(4)) {
            List<Callable<Long>> tasks = IntStream.range(0, 60)
                    .mapToObj(index -> (Callable<Long>) () -> {
                        long sequence = service.advanceTick().sequenceNumber();
                        assertEquals(IDS, service.snapshot().stream().map(AircraftState::aircraftId).toList());
                        return sequence;
                    })
                    .toList();
            var results = executor.invokeAll(tasks, 5, TimeUnit.SECONDS);
            var sequences = new ArrayList<Long>();
            for (var result : results) {
                sequences.add(result.get());
            }
            assertEquals(LongStream.rangeClosed(2, 61).boxed().toList(), sequences.stream().sorted().toList());
            assertEquals(61, service.findById("AR-06").orElseThrow().sequenceNumber());
        }
    }

    private static AircraftUpdate update(String altitude, AircraftStatus status) {
        return new AircraftUpdate("AR-01", "AERO01", 200, 130, altitude, 90, 440, status);
    }

    private static final class TestClock extends Clock {
        private final AtomicReference<Instant> instant;
        private final ZoneId zone;

        private TestClock(AtomicReference<Instant> instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new TestClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant.get();
        }
    }
}
