package com.aeroradar.AeroRadar.integration;

import com.aeroradar.AeroRadar.simulation.SimulationScheduler;
import com.aeroradar.AeroRadar.websocket.RadarSessionManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "aeroradar.simulation.scheduling-enabled=false")
class RadarWebSocketIntegrationTest {
    private static final List<String> IDS = List.of("AR-01", "AR-02", "AR-03", "AR-04", "AR-05", "AR-06");
    private static final ObjectMapper JSON = new ObjectMapper();
    static final Duration TIMEOUT = Duration.ofSeconds(5);

    @LocalServerPort
    private int port;
    @Autowired
    private RadarSessionManager sessions;
    @Autowired
    private SimulationScheduler scheduler;

    @Test
    void streamsSnapshotsRoundRobinUpdatesAndFreshReconnectState() throws Exception {
        assertFalse(scheduler.isRunning());
        try (HttpClient http = HttpClient.newHttpClient();
             Client first = Client.open(http, "127.0.0.1", port, "http://127.0.0.1:" + port)) {
            JsonNode initial = first.receive();
            String firstStream = assertSnapshot(initial);
            assertEquals(120.0, initial.at("/payload/aircraft/0/x").asDouble());

            sessions.advanceTick();
            JsonNode firstUpdate = first.receive();
            assertUpdate(firstUpdate, firstStream, 2, "AR-01");
            assertEquals(124.4, firstUpdate.at("/payload/aircraft/x").asDouble(), 1e-9);
            assertFalse(Instant.parse(firstUpdate.path("timestamp").asText())
                    .isBefore(Instant.parse(initial.path("timestamp").asText())));

            try (Client second = Client.open(http, "localhost", port, null)) {
                JsonNode secondSnapshot = second.receive();
                String secondStream = assertSnapshot(secondSnapshot);
                assertNotEquals(firstStream, secondStream);
                assertEquals(124.4, secondSnapshot.at("/payload/aircraft/0/x").asDouble(), 1e-9);
                for (int index = 1; index < IDS.size(); index++) {
                    sessions.advanceTick();
                    JsonNode left = first.receive();
                    JsonNode right = second.receive();
                    assertUpdate(left, firstStream, index + 2L, IDS.get(index));
                    assertUpdate(right, secondStream, index + 1L, IDS.get(index));
                    assertEquals(left.path("payload"), right.path("payload"));
                    assertEquals(left.path("timestamp"), right.path("timestamp"));
                }
                first.disconnect();
                await().atMost(TIMEOUT).until(() -> sessions.activeSessions() == 1);
                sessions.advanceTick();
                assertUpdate(second.receive(), secondStream, 7, "AR-01");

                try (Client reconnected = Client.open(http, "127.0.0.1", port, null)) {
                    JsonNode fresh = reconnected.receive();
                    String freshStream = assertSnapshot(fresh);
                    assertNotEquals(firstStream, freshStream);
                    assertNotEquals(secondStream, freshStream);
                    assertEquals(128.8, fresh.at("/payload/aircraft/0/x").asDouble(), 1e-9);
                    sessions.advanceTick();
                    assertUpdate(second.receive(), secondStream, 8, "AR-02");
                    assertUpdate(reconnected.receive(), freshStream, 2, "AR-02");
                }
            }
        }
        await().atMost(TIMEOUT).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void rejectsACrossOriginUpgrade() throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> Client.open(http, "127.0.0.1", port, "http://localhost:" + port));
            var handshake = assertInstanceOf(WebSocketHandshakeException.class, failure.getCause());
            assertEquals(403, handshake.getResponse().statusCode());
        }
    }

    @Test
    void closesAClientThatTriesToWriteApplicationData() throws Exception {
        try (HttpClient http = HttpClient.newHttpClient();
             Client client = Client.open(http, "127.0.0.1", port, null)) {
            assertSnapshot(client.receive());
            client.socket.sendText("{}", true).get(5, SECONDS);
            assertEquals(1008, client.closed.get(5, SECONDS));
        }
        await().atMost(TIMEOUT).until(() -> sessions.activeSessions() == 0);
    }

    static String assertSnapshot(JsonNode frame) {
        assertEquals("SNAPSHOT", frame.path("type").asText());
        assertEquals(1, frame.path("sequenceNumber").asLong());
        assertWireTimestamp(frame);
        String stream = UUID.fromString(frame.path("streamId").asText()).toString();
        List<String> ids = new ArrayList<>();
        frame.at("/payload/aircraft").forEach(aircraft -> {
            ids.add(aircraft.path("aircraftId").asText());
            assertAircraft(aircraft, "LOADING");
        });
        assertEquals(IDS, ids);
        return stream;
    }

    static void assertUpdate(JsonNode frame, String stream, long sequence, String id) {
        assertEquals("AIRCRAFT_UPDATE", frame.path("type").asText());
        assertEquals(stream, frame.path("streamId").asText());
        assertEquals(sequence, frame.path("sequenceNumber").asLong());
        assertWireTimestamp(frame);
        JsonNode aircraft = frame.at("/payload/aircraft");
        assertEquals(id, aircraft.path("aircraftId").asText());
        assertAircraft(aircraft, "ACTIVE");
    }

    private static void assertWireTimestamp(JsonNode frame) {
        String timestamp = frame.path("timestamp").asText();
        assertTrue(timestamp.matches(".*\\.[0-9]{3}Z"));
        Instant.parse(timestamp);
    }

    private static void assertAircraft(JsonNode state, String status) {
        assertTrue(state.path("altitude").isTextual());
        String altitude = state.path("altitude").asText();
        assertTrue(altitude.matches("0|[1-9][0-9]{0,4}"));
        assertTrue(Integer.parseInt(altitude) <= 60_000);
        assertTrue(state.path("callsign").asText().matches("AERO0[1-6]"));
        assertTrue(state.path("x").isNumber() && state.path("x").asDouble() >= 12 && state.path("x").asDouble() <= 948);
        assertTrue(state.path("y").isNumber() && state.path("y").asDouble() >= 12 && state.path("y").asDouble() <= 628);
        assertTrue(state.path("heading").isIntegralNumber() && state.path("heading").asInt() >= 0
                && state.path("heading").asInt() <= 359);
        assertTrue(state.path("speed").isIntegralNumber() && state.path("speed").asInt() >= 0
                && state.path("speed").asInt() <= 700);
        assertEquals(status, state.path("status").asText());
        assertFalse(state.has("sequenceNumber"));
        assertFalse(state.has("timestamp"));
    }

    static final class Client implements WebSocket.Listener, AutoCloseable {
        private final BlockingQueue<String> frames = new ArrayBlockingQueue<>(64);
        private final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final StringBuilder text = new StringBuilder();
        private WebSocket socket;

        static Client open(HttpClient http, String host, int port, String origin) throws Exception {
            Client client = new Client();
            var builder = http.newWebSocketBuilder().connectTimeout(TIMEOUT);
            if (origin != null) {
                builder.header("Origin", origin);
            }
            client.socket = builder.buildAsync(new URI("ws", null, host, port, "/ws/radar", null, null), client)
                    .get(5, SECONDS);
            return client;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                frames.add(text.toString());
                text.setLength(0);
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.complete(statusCode);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            closed.completeExceptionally(error);
        }

        JsonNode receive() throws Exception {
            String frame = frames.poll(5, SECONDS);
            assertNotNull(frame, "Expected a WebSocket frame");
            return JSON.readTree(frame);
        }

        void disconnect() throws Exception {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, SECONDS);
            assertEquals(WebSocket.NORMAL_CLOSURE, closed.get(5, SECONDS));
        }

        @Override
        public void close() throws Exception {
            try {
                if (!closed.isDone()) {
                    disconnect();
                }
            } finally {
                socket.abort();
            }
        }
    }
}
