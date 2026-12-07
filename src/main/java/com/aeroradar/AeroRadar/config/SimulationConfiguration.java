package com.aeroradar.AeroRadar.config;

import com.aeroradar.AeroRadar.simulation.AircraftSimulationService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SimulationProperties.class)
public class SimulationConfiguration {

    @Bean
    Clock simulationClock() {
        return Clock.systemUTC();
    }

    @Bean
    AircraftSimulationService aircraftSimulationService(SimulationProperties properties, Clock simulationClock) {
        return new AircraftSimulationService(properties, simulationClock);
    }
}
