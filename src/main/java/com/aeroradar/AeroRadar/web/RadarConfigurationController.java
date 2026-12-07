package com.aeroradar.AeroRadar.web;

import com.aeroradar.AeroRadar.config.SimulationProperties;
import com.aeroradar.AeroRadar.model.AircraftFixture;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.aeroradar.AeroRadar.config.SimulationProperties.INSET;
import static com.aeroradar.AeroRadar.model.AircraftState.MAX_SPEED_KNOTS;
import static com.aeroradar.AeroRadar.validation.AircraftStateValidator.MAX_ALTITUDE_FEET;
import static com.aeroradar.AeroRadar.validation.AircraftStateValidator.MAX_HEADING;

@RestController
public class RadarConfigurationController {
    private final SimulationProperties simulation;

    public RadarConfigurationController(SimulationProperties simulation) {
        this.simulation = simulation;
    }

    @GetMapping("/api/radar/config")
    RadarConfiguration configuration() {
        return new RadarConfiguration(simulation.width(), simulation.height(), INSET,
                simulation.tickDuration().toMillis(), MAX_ALTITUDE_FEET, MAX_HEADING, MAX_SPEED_KNOTS,
                AircraftFixture.ROSTER.stream().map(aircraft -> new RosterEntry(aircraft.aircraftId(), aircraft.callsign()))
                        .toList());
    }

    record RadarConfiguration(int width, int height, int inset, long tickMillis, int maxAltitude,
                              int maxHeading, int maxSpeed, List<RosterEntry> roster) {}

    record RosterEntry(String aircraftId, String callsign) {}
}
