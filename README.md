# AeroRadar

**Real-Time Air Traffic Simulation and Resilient Automation Testing Framework**

AeroRadar is a local Java project for Question 1 of the Frugal Testing AI-Native Software Engineer Intern assignment. Its objective is to automate precise browser interactions against an aircraft radar rendered from a deliberately delayed WebSocket stream. The proposed tests use rendered pixel evidence, measure click timing, recover from transient display failures, and verify that malformed altitude strings cannot corrupt accepted state.

## Current status

Phase 0 environment verification and Phase 1 design are complete. The executable project consists of the Spring Boot starter and two smoke tests. The simulation, WebSocket endpoint, Canvas UI, and automation features are planned. See the [development roadmap](docs/ROADMAP.md).

## Technology

- Oracle JDK 25.0.4 for verification, targeting Java 21
- System Maven 3.9.16
- Spring Boot 3.5.0 with Spring Web and Spring WebSocket
- JUnit Jupiter 5.12.2 and Playwright Java 1.52.0 with Chromium 136.0.7103.25
- HTML5 Canvas, JavaScript and CSS for the planned browser UI

## Proposed architecture

Spring Boot will stream state for six fictional aircraft to a same-origin Canvas client. The client will validate and paint state on animation frames. Playwright tests will intercept incoming messages, delay or mutate them, sample Canvas pixels, automate pointer input, and record timing and recovery outcomes. The [architecture](docs/ARCHITECTURE.md) shows the data flow and component boundaries.

## Setup and tests

Configure `JAVA_HOME` and add the JDK and Maven binaries to `PATH`. In PowerShell, run the commands from the directory containing `pom.xml`.

```powershell
mvn -version
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn clean test
```

Run only browser initialization with `mvn "-Dtest=PlaywrightSmokeTest" test`. Run the Spring Boot starter with `mvn spring-boot:run` and stop it with **Ctrl+C**. See the [environment guide](docs/ENVIRONMENT_SETUP.md) for configuration and troubleshooting.

## Documentation

- [Requirements and acceptance criteria](docs/REQUIREMENTS.md)
- [Architecture and proposed package structure](docs/ARCHITECTURE.md)
- [Data contract and JSON examples](docs/DATA_CONTRACT.md)
- [Test cases and implementation status](docs/TEST_CASES.md)
- [Development roadmap](docs/ROADMAP.md)
