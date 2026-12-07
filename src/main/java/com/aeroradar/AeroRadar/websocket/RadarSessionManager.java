package com.aeroradar.AeroRadar.websocket;

import com.aeroradar.AeroRadar.config.WebSocketProperties;
import com.aeroradar.AeroRadar.exception.AircraftValidationException;
import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.aeroradar.AeroRadar.simulation.AircraftSimulationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public final class RadarSessionManager implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(RadarSessionManager.class);
    private static final int MAX_DIAGNOSTIC_LENGTH = 128;

    private final AircraftSimulationService simulation;
    private final ObjectWriter json;
    private final WebSocketProperties properties;
    // The ordering lock covers both snapshot registration and the entire tick-to-enqueue operation.
    private final Object order = new Object();
    private final Map<String, RadarSession> sessions = new HashMap<>();
    private final Set<RadarSession> writers = new HashSet<>();
    private boolean closed;

    public RadarSessionManager(AircraftSimulationService simulation, ObjectMapper json, WebSocketProperties properties) {
        this.simulation = simulation;
        this.json = json.writerFor(RadarMessage.class);
        this.properties = properties;
    }

    public void register(WebSocketSession socket) {
        CloseStatus rejection;
        synchronized (order) {
            if (sessions.containsKey(socket.getId())) {
                return;
            }
            if (closed || writers.size() >= properties.maxSessions()) {
                rejection = closed ? CloseStatus.GOING_AWAY : CloseStatus.SERVICE_OVERLOAD;
            } else {
                List<AircraftState> snapshot = simulation.snapshot();
                RadarSession client = new RadarSession(socket, json, properties.queueCapacity(), this::writerExited);
                var payload = new RadarMessage.Snapshot(snapshot.stream()
                        .map(aircraft -> RadarMessage.AircraftWireState.from(aircraft, AircraftStatus.LOADING))
                        .toList());
                client.enqueue(RadarMessage.Type.SNAPSHOT, RadarMessage.TIMESTAMP.format(latestTimestamp(snapshot)), payload);
                sessions.put(client.id(), client);
                writers.add(client);
                client.start();
                log.info("radar_connected streamId={} snapshotQueued=true", client.streamId());
                return;
            }
        }
        log.warn("radar_connection_rejected closeCode={}", rejection.getCode());
        RadarSession.closeSocket(socket, rejection);
    }

    public AircraftState advanceTick() {
        synchronized (order) {
            if (closed) {
                throw new IllegalStateException("Radar streaming is stopped");
            }
            AircraftState state;
            try {
                state = simulation.advanceTick();
            } catch (AircraftValidationException failure) {
                if (!sessions.isEmpty()) {
                    var payload = new RadarMessage.ValidationError(failure.code(), null, failure.field(),
                            diagnosticValue(failure.rejectedValue()), null);
                    broadcast(RadarMessage.Type.VALIDATION_ERROR, latestTimestamp(simulation.snapshot()), payload);
                }
                throw failure;
            }
            if (!sessions.isEmpty()) {
                var payload = new RadarMessage.Update(RadarMessage.AircraftWireState.from(state, state.status()));
                broadcast(RadarMessage.Type.AIRCRAFT_UPDATE, state.timestamp(), payload);
            }
            return state;
        }
    }

    public int activeSessions() {
        synchronized (order) {
            return sessions.size();
        }
    }

    void disconnect(WebSocketSession socket, CloseStatus status) {
        synchronized (order) {
            RadarSession client = sessions.remove(socket.getId());
            if (client != null) {
                client.stop(status);
            }
        }
    }

    private void broadcast(RadarMessage.Type type, Instant timestamp, RadarMessage.Payload payload) {
        String wireTimestamp = RadarMessage.TIMESTAMP.format(timestamp);
        Iterator<RadarSession> iterator = sessions.values().iterator();
        while (iterator.hasNext()) {
            RadarSession client = iterator.next();
            if (!client.enqueue(type, wireTimestamp, payload)) {
                iterator.remove();
                client.stop(CloseStatus.SERVICE_OVERLOAD);
                log.warn("radar_queue_limit streamId={} capacity={}", client.streamId(), properties.queueCapacity());
            }
        }
    }

    private void writerExited(RadarSession client) {
        synchronized (order) {
            sessions.remove(client.id(), client);
            writers.remove(client);
        }
        log.info("radar_disconnected streamId={}", client.streamId());
    }

    @Override
    @PreDestroy
    public void close() {
        List<RadarSession> retiring;
        synchronized (order) {
            closed = true;
            retiring = List.copyOf(writers);
            retiring.forEach(client -> client.stop(CloseStatus.GOING_AWAY));
            sessions.clear();
        }
        long deadline = System.nanoTime() + properties.sendTimeout().multipliedBy(2).plusSeconds(1).toNanos();
        for (RadarSession client : retiring) {
            try {
                if (!client.awaitExit(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())))) {
                    log.warn("radar_writer_stop_timeout streamId={}", client.streamId());
                    client.interrupt();
                }
            } catch (InterruptedException interrupted) {
                retiring.forEach(RadarSession::interrupt);
                Thread.currentThread().interrupt();
                break;
            }
        }
        log.info("radar_streaming_stopped connections={}", retiring.size());
    }

    private static Instant latestTimestamp(List<AircraftState> snapshot) {
        return snapshot.stream().map(AircraftState::timestamp).max(Instant::compareTo).orElseThrow();
    }

    private static Object diagnosticValue(Object value) {
        if (value == null || value instanceof Number) {
            return value;
        }
        String text = value.toString();
        return text.substring(0, Math.min(MAX_DIAGNOSTIC_LENGTH, text.length()));
    }
}
