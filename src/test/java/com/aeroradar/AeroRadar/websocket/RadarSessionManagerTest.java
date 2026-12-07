package com.aeroradar.AeroRadar.websocket;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.config.WebSocketProperties;
import com.aeroradar.AeroRadar.exception.AircraftValidationException;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.simulation.AircraftSimulationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RadarSessionManagerTest {
    private static final Duration TICK = Duration.ofMillis(250);
    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(1);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void registrationDuringACommittedTickUsesTheNewSnapshotAndNextUpdate() throws Exception {
        AircraftSimulationService real = simulation();
        AircraftSimulationService instrumented = mock(AircraftSimulationService.class);
        CountDownLatch committed = new CountDownLatch(1);
        CountDownLatch releaseTick = new CountDownLatch(1);
        CountDownLatch registering = new CountDownLatch(1);
        when(instrumented.snapshot()).thenAnswer(call -> real.snapshot());
        when(instrumented.advanceTick()).thenAnswer(call -> {
            AircraftState state = real.advanceTick();
            if (state.sequenceNumber() == 2) {
                committed.countDown();
                await(releaseTick);
            }
            return state;
        });
        Transport socket = new Transport("new-during-tick", false, false);
        try (RadarSessionManager manager = manager(instrumented, 4, 4);
             var workers = Executors.newFixedThreadPool(2)) {
            var ticking = workers.submit(manager::advanceTick);
            try {
                await(committed);
                var registeringTask = workers.submit(() -> {
                    registering.countDown();
                    manager.register(socket.session);
                });
                await(registering);
                releaseTick.countDown();
                assertEquals(2, ticking.get(5, SECONDS).sequenceNumber());
                registeringTask.get(5, SECONDS);
                JsonNode initial = socket.receive();
                assertEquals("SNAPSHOT", initial.path("type").asText());
                assertEquals(124.4, initial.at("/payload/aircraft/0/x").asDouble(), 1e-9);
                assertEquals("LOADING", initial.at("/payload/aircraft/0/status").asText());
                manager.advanceTick();
                assertUpdate(socket.receive(), 2, "AR-02");
            } finally {
                releaseTick.countDown();
            }
        }
    }

    @Test
    void aTickStartingDuringSnapshotRegistrationIsQueuedAfterTheSnapshot() throws Exception {
        AircraftSimulationService real = simulation();
        AircraftSimulationService instrumented = mock(AircraftSimulationService.class);
        CountDownLatch captured = new CountDownLatch(1);
        CountDownLatch releaseSnapshot = new CountDownLatch(1);
        CountDownLatch ticking = new CountDownLatch(1);
        when(instrumented.snapshot()).thenAnswer(call -> {
            List<AircraftState> snapshot = real.snapshot();
            captured.countDown();
            await(releaseSnapshot);
            return snapshot;
        });
        when(instrumented.advanceTick()).thenAnswer(call -> real.advanceTick());
        Transport socket = new Transport("tick-during-snapshot", false, false);
        try (RadarSessionManager manager = manager(instrumented, 4, 4);
             var workers = Executors.newFixedThreadPool(2)) {
            var registering = workers.submit(() -> manager.register(socket.session));
            try {
                await(captured);
                var tick = workers.submit(() -> {
                    ticking.countDown();
                    return manager.advanceTick();
                });
                await(ticking);
                releaseSnapshot.countDown();
                registering.get(5, SECONDS);
                tick.get(5, SECONDS);
                JsonNode initial = socket.receive();
                assertEquals("SNAPSHOT", initial.path("type").asText());
                assertEquals(120.0, initial.at("/payload/aircraft/0/x").asDouble());
                assertUpdate(socket.receive(), 2, "AR-01");
            } finally {
                releaseSnapshot.countDown();
            }
        }
    }

    @Test
    void overloadEvictsOnlyTheBlockedWriterAndRetainsItsSlotUntilExit() throws Exception {
        Transport slow = new Transport("blocked", true, false);
        Transport healthy = new Transport("healthy", false, false);
        Transport excess = new Transport("excess", false, false);
        try (RadarSessionManager manager = manager(simulation(), 2, 2)) {
            try {
                manager.register(slow.session);
                await(slow.entered);
                manager.register(healthy.session);
                assertEquals("SNAPSHOT", healthy.receive().path("type").asText());
                for (int tick = 1; tick <= 3; tick++) {
                    assertEquals(tick + 1L, manager.advanceTick().sequenceNumber());
                    assertUpdate(healthy.receive(), tick + 1L, "AR-0" + tick);
                }
                assertEquals(1, manager.activeSessions());
                manager.register(excess.session);
                assertEquals(CloseStatus.SERVICE_OVERLOAD, excess.closed.poll(5, SECONDS));
                slow.release.countDown();
                assertEquals(CloseStatus.SERVICE_OVERLOAD, slow.closed.poll(5, SECONDS));
                assertEquals("SNAPSHOT", slow.receive().path("type").asText());
                assertNull(slow.sent.poll());
                manager.advanceTick();
                assertUpdate(healthy.receive(), 5, "AR-04");
            } finally {
                slow.release.countDown();
            }
        }
        assertEquals(CloseStatus.GOING_AWAY, healthy.closed.poll(5, SECONDS));
    }

    @Test
    void concurrentRegistrationsHaveSeparateSequencesAndOneWriterPerSocket() throws Exception {
        Transport first = new Transport("first", false, false);
        Transport second = new Transport("second", false, false);
        try (RadarSessionManager manager = manager(simulation(), 16, 4);
             var workers = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var a = workers.submit(() -> registerTogether(manager, first, ready, start));
            var b = workers.submit(() -> registerTogether(manager, second, ready, start));
            await(ready);
            start.countDown();
            a.get(5, SECONDS);
            b.get(5, SECONDS);
            assertEquals(1, first.receive().path("sequenceNumber").asInt());
            assertEquals(1, second.receive().path("sequenceNumber").asInt());
            for (int tick = 1; tick <= 6; tick++) {
                manager.advanceTick();
            }
            for (int tick = 1; tick <= 6; tick++) {
                assertUpdate(first.receive(), tick + 1L, "AR-0" + tick);
                assertUpdate(second.receive(), tick + 1L, "AR-0" + tick);
            }
        }
    }

    @Test
    void aFailedTransportClosesAndDoesNotInterruptAHealthyStream() throws Exception {
        Transport failed = new Transport("failed", false, true);
        Transport healthy = new Transport("unaffected", false, false);
        try (RadarSessionManager manager = manager(simulation(), 4, 4)) {
            manager.register(failed.session);
            assertEquals(CloseStatus.SERVER_ERROR, failed.closed.poll(5, SECONDS));
            manager.register(healthy.session);
            healthy.receive();
            manager.advanceTick();
            assertUpdate(healthy.receive(), 2, "AR-01");
        }
    }

    @Test
    void validationErrorKeepsWireSequenceAndDoesNotConsumeSimulationRevision() throws Exception {
        AircraftSimulationService real = simulation();
        AircraftSimulationService instrumented = mock(AircraftSimulationService.class);
        var rejected = new AircraftValidationException("INVALID_ALTITUDE_FORMAT", "altitude", "35000.75", "Invalid altitude");
        when(instrumented.snapshot()).thenAnswer(call -> real.snapshot());
        when(instrumented.advanceTick()).thenThrow(rejected).thenAnswer(call -> real.advanceTick());
        Transport socket = new Transport("validation", false, false);
        try (RadarSessionManager manager = manager(instrumented, 4, 4)) {
            manager.register(socket.session);
            socket.receive();
            assertThrows(AircraftValidationException.class, manager::advanceTick);
            JsonNode error = socket.receive();
            assertEquals("VALIDATION_ERROR", error.path("type").asText());
            assertEquals(2, error.path("sequenceNumber").asInt());
            assertEquals("INVALID_ALTITUDE_FORMAT", error.at("/payload/code").asText());
            assertEquals("altitude", error.at("/payload/field").asText());
            assertEquals("35000.75", error.at("/payload/receivedValue").asText());
            assertTrue(error.at("/payload/lastAcceptedSequenceNumber").isNull());
            assertTrue(error.at("/payload/aircraftId").isNull());
            assertEquals(2, manager.advanceTick().sequenceNumber());
            assertUpdate(socket.receive(), 3, "AR-01");
        }
    }

    private static void registerTogether(RadarSessionManager manager, Transport socket, CountDownLatch ready,
                                         CountDownLatch start) {
        ready.countDown();
        try {
            await(start);
            manager.register(socket.session);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private static RadarSessionManager manager(AircraftSimulationService simulation, int capacity, int connections) {
        return new RadarSessionManager(simulation, JSON, new WebSocketProperties(capacity, connections, SEND_TIMEOUT));
    }

    private static AircraftSimulationService simulation() {
        return new AircraftSimulationService(new SimulationProperties(960, 640, TICK, 0.04, TICK),
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    }

    private static void assertUpdate(JsonNode message, long sequence, String id) {
        assertEquals("AIRCRAFT_UPDATE", message.path("type").asText());
        assertEquals(sequence, message.path("sequenceNumber").asLong());
        assertEquals(id, message.at("/payload/aircraft/aircraftId").asText());
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(5, SECONDS), "Synchronization deadline expired");
    }

    private static final class Transport {
        private final WebSocketSession session = mock(WebSocketSession.class);
        private final AtomicBoolean open = new AtomicBoolean(true);
        private final AtomicBoolean sending = new AtomicBoolean();
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release;
        private final BlockingQueue<JsonNode> sent = new LinkedBlockingQueue<>();
        private final BlockingQueue<CloseStatus> closed = new LinkedBlockingQueue<>();

        private Transport(String id, boolean block, boolean fail) throws IOException {
            release = new CountDownLatch(block ? 1 : 0);
            when(session.getId()).thenReturn(id);
            when(session.isOpen()).thenAnswer(call -> open.get());
            doAnswer(call -> {
                assertTrue(sending.compareAndSet(false, true), "Concurrent session sends");
                try {
                    entered.countDown();
                    await(release);
                    if (fail) {
                        throw new IOException("Injected test send failure");
                    }
                    TextMessage message = call.getArgument(0);
                    sent.add(JSON.readTree(message.getPayload()));
                    return null;
                } finally {
                    sending.set(false);
                }
            }).when(session).sendMessage(any());
            doAnswer(call -> {
                open.set(false);
                closed.add(call.getArgument(0));
                return null;
            }).when(session).close(any(CloseStatus.class));
        }

        private JsonNode receive() throws InterruptedException {
            JsonNode message = sent.poll(5, SECONDS);
            assertNotNull(message, "Expected a queued WebSocket message");
            return message;
        }
    }
}
