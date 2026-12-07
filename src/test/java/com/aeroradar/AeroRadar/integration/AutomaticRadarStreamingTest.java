package com.aeroradar.AeroRadar.integration;

import com.aeroradar.AeroRadar.simulation.SimulationScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.http.HttpClient;

import static com.aeroradar.AeroRadar.integration.RadarWebSocketIntegrationTest.assertSnapshot;
import static com.aeroradar.AeroRadar.integration.RadarWebSocketIntegrationTest.assertUpdate;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {
        "aeroradar.simulation.tick-duration=100ms", "aeroradar.simulation.initial-loading-duration=100ms"
})
class AutomaticRadarStreamingTest {
    @LocalServerPort
    private int port;
    @Autowired
    private SimulationScheduler scheduler;

    @Test
    void automaticallyStreamsConsecutiveUpdatesWithoutManualTicks() throws Exception {
        assertTrue(scheduler.isRunning());
        try (HttpClient http = HttpClient.newHttpClient();
             var client = RadarWebSocketIntegrationTest.Client.open(http, "127.0.0.1", port, null)) {
            String stream = assertSnapshot(client.receive());
            var first = client.receive();
            var second = client.receive();
            String id = first.at("/payload/aircraft/aircraftId").asText();
            int rosterIndex = Integer.parseInt(id.substring(3));
            assertUpdate(first, stream, 2, id);
            assertUpdate(second, stream, 3, "AR-0" + (rosterIndex % 6 + 1));
        }
    }
}
