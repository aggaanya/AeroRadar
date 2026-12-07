# AeroRadar

**Real-Time Air Traffic Simulation and Resilient Automation Testing Framework**

AeroRadar is a local Java project for Question 1 of the Frugal Testing AI-Native Software Engineer Intern assignment. Its objective is to automate precise browser interactions against an aircraft radar rendered from a deliberately delayed WebSocket stream. The proposed tests use rendered pixel evidence, measure click timing, recover from transient display failures, and verify that malformed altitude strings cannot corrupt accepted state.

## Current status

Phases 0–2 are complete. The in-memory backend initializes six fictional aircraft and exposes immutable snapshots, lookup, manual ticks, validated updates, and reset. The clean suite passed 66 tests, including the Spring Boot and Playwright smoke tests. Phase 3 will add continuous scheduling and WebSocket streaming. The Canvas UI and browser automation are planned. See the [development roadmap](docs/ROADMAP.md).

## Technology

- Oracle JDK 25.0.4 for verification, targeting Java 21
- System Maven 3.9.16
- Spring Boot 3.5.0 with Spring Web and Spring WebSocket
- JUnit Jupiter 5.12.2 and Playwright Java 1.52.0 with Chromium 136.0.7103.25
- HTML5 Canvas, JavaScript and CSS for the planned browser UI

## Project structure

Under `com.aeroradar.AeroRadar`, `config` binds settings and the UTC clock, `model` defines aircraft records and the fictional roster, `simulation` owns tick and movement rules, and `validation` and `exception` enforce the state contract. Backend tests in `src/test/java` mirror those packages. See the [architecture](docs/ARCHITECTURE.md) for movement, concurrency, and future streaming.

## Setup and tests

Configure `JAVA_HOME` and add the JDK and Maven binaries to `PATH`. In PowerShell, run the commands from the directory containing `pom.xml`.

```powershell
mvn -version
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn clean test
```

Run the backend tests without launching Chromium using `mvn "-Dtest=Aircraft*Test,SimulationConfigurationTest" test`. Run only browser initialization with `mvn "-Dtest=PlaywrightSmokeTest" test`. Start the Spring Boot application with `mvn spring-boot:run` and stop it with **Ctrl+C**. See the [environment guide](docs/ENVIRONMENT_SETUP.md) for tool setup and troubleshooting.

## Documentation

- [Requirements and acceptance criteria](docs/REQUIREMENTS.md)
- [Architecture and proposed package structure](docs/ARCHITECTURE.md)
- [Data contract and JSON examples](docs/DATA_CONTRACT.md)
- [Test cases and implementation status](docs/TEST_CASES.md)
- [Development roadmap](docs/ROADMAP.md)
