package com.aeroradar.AeroRadar.config;

import com.aeroradar.AeroRadar.model.AircraftStatus;
import com.aeroradar.AeroRadar.simulation.AircraftSimulationService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationConfigurationTest {
    @Test
    void bindsSettingsAndAppliesThemToTheSimulation() {
        new ApplicationContextRunner().withUserConfiguration(SimulationConfiguration.class)
                .withPropertyValues("aeroradar.simulation.width=492", "aeroradar.simulation.height=332",
                        "aeroradar.simulation.tick-duration=500ms", "aeroradar.simulation.movement-scale=0.02",
                        "aeroradar.simulation.initial-loading-duration=1s")
                .run(context -> {
                    AircraftSimulationService service = context.getBean(AircraftSimulationService.class);
                    assertEquals(66.0, service.snapshot().getFirst().x());
                    assertEquals(66.0, service.snapshot().getFirst().y());
                    var firstTick = service.advanceTick();
                    assertEquals(70.4, firstTick.x(), 1e-9);
                    assertEquals(AircraftStatus.LOADING, firstTick.status());
                    assertEquals(AircraftStatus.ACTIVE, service.advanceTick().status());
                });
    }

    @Test
    void rejectsConfigurationThatCannotKeepMovementWithinOneReflection() {
        Duration tick = Duration.ofMillis(250);
        assertThrows(IllegalArgumentException.class, () -> new SimulationProperties(24, 640, tick, 0.04, tick));
        assertThrows(IllegalArgumentException.class, () -> new SimulationProperties(960, 640, Duration.ZERO, 0.04, tick));
        assertThrows(IllegalArgumentException.class, () -> new SimulationProperties(960, 640, tick, Double.NaN, tick));
        assertThrows(IllegalArgumentException.class, () -> new SimulationProperties(960, 640, tick, 0, tick));
        assertThrows(IllegalArgumentException.class, () -> new SimulationProperties(960, 640, tick, 10, tick));
        assertThrows(IllegalArgumentException.class, () -> new SimulationProperties(960, 640, tick, 0.04, tick.negated()));
        assertTrue(new SimulationProperties(960, 640, tick, 0.04, Duration.ZERO).initialLoadingDuration().isZero());
    }
}
