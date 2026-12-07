# AeroRadar

**Real-Time Air Traffic Simulation and Resilient Automation Testing Framework**

AeroRadar is a local Java project for Question 1 of the Frugal Testing AI-Native Software Engineer Intern assignment. Its objective is to automate precise browser interactions against an aircraft radar rendered from a deliberately delayed WebSocket stream. The proposed tests use rendered pixel evidence, measure click timing, recover from transient display failures, and verify that malformed altitude strings cannot corrupt accepted state.

## Current status

Phases 0–3 are complete. The backend streams six fictional aircraft over a native WebSocket. One scheduler advances the shared simulation, and each connection receives a fresh snapshot followed by ordered updates. The clean Maven suite passed 80 tests with zero failures, errors, or skips. The Canvas UI and browser automation are planned. See the [development roadmap](docs/ROADMAP.md).

## Technology

- Oracle JDK 25.0.4 for verification, targeting Java 21
- System Maven 3.9.16
- Spring Boot 3.5.0 with Spring Web and Spring WebSocket
- JUnit Jupiter 5.12.2 and Playwright Java 1.52.0 with Chromium 136.0.7103.25
- HTML5 Canvas, JavaScript and CSS for the planned browser UI

## Project structure

Under `com.aeroradar.AeroRadar`, `config` binds settings and registers the endpoint, `model` defines aircraft records and the roster, and `simulation` owns tick and movement rules. `validation` and `exception` enforce the state contract. `websocket` maps state to JSON and owns ordered, bounded session delivery. The [architecture](docs/ARCHITECTURE.md) describes the ordering lock, writer limits, and reconnection.

## Setup and tests

Configure `JAVA_HOME` and add the JDK and Maven binaries to `PATH`. In PowerShell, run the commands from the directory containing `pom.xml`.

```powershell
mvn -version
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn clean test
```

Run the streaming tests without Chromium using `mvn "-Dtest=Radar*Test,SimulationSchedulerTest,AutomaticRadarStreamingTest" test`. They use actual loopback connections on OS-assigned ports and controlled transports for backpressure. Run only browser initialization with `mvn "-Dtest=PlaywrightSmokeTest" test`. See the [environment guide](docs/ENVIRONMENT_SETUP.md) for troubleshooting.

## Connect a local WebSocket client

```powershell
mvn spring-boot:run
```

Read the port from Tomcat’s startup log. Open `ws://127.0.0.1:<port>/ws/radar` or `ws://localhost:<port>/ws/radar` in a standard WebSocket client and read frames. To choose a fixed free port, run `mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=9090"`. Press **Ctrl+C** to stop the application.

### Observed WebSocket frames

These three frames were captured using a local .NET `ClientWebSocket` against a standalone system Maven run on December 7, 2026. The scheduler had already advanced AR-01 before the connection. The snapshot reflected that position, and the next two frames showed AR-02 and AR-03 becoming active for the client. The client closed normally and Spring Boot logged graceful shutdown.

```json
{"type":"SNAPSHOT","streamId":"e411dca0-09fa-4b1c-ba59-b3294fcde9d8","sequenceNumber":1,"timestamp":"2026-12-07T13:14:48.095Z","payload":{"aircraft":[
  {"aircraftId":"AR-01","callsign":"AERO01","x":124.4,"y":120.0,"altitude":"35000","heading":90,"speed":440,"status":"LOADING"},
  {"aircraftId":"AR-02","callsign":"AERO02","x":360.0,"y":120.0,"altitude":"33000","heading":135,"speed":420,"status":"LOADING"},
  {"aircraftId":"AR-03","callsign":"AERO03","x":640.0,"y":120.0,"altitude":"31000","heading":180,"speed":410,"status":"LOADING"},
  {"aircraftId":"AR-04","callsign":"AERO04","x":180.0,"y":420.0,"altitude":"29000","heading":225,"speed":400,"status":"LOADING"},
  {"aircraftId":"AR-05","callsign":"AERO05","x":440.0,"y":420.0,"altitude":"27000","heading":270,"speed":380,"status":"LOADING"},
  {"aircraftId":"AR-06","callsign":"AERO06","x":760.0,"y":420.0,"altitude":"25000","heading":315,"speed":360,"status":"LOADING"}
]}}
```

```json
{"type":"AIRCRAFT_UPDATE","streamId":"e411dca0-09fa-4b1c-ba59-b3294fcde9d8","sequenceNumber":2,"timestamp":"2026-12-07T13:14:48.346Z","payload":{"aircraft":{"aircraftId":"AR-02","callsign":"AERO02","x":362.9698484809835,"y":122.9698484809835,"altitude":"33000","heading":135,"speed":420,"status":"ACTIVE"}}}
```

```json
{"type":"AIRCRAFT_UPDATE","streamId":"e411dca0-09fa-4b1c-ba59-b3294fcde9d8","sequenceNumber":3,"timestamp":"2026-12-07T13:14:48.598Z","payload":{"aircraft":{"aircraftId":"AR-03","callsign":"AERO03","x":640.0,"y":124.1,"altitude":"31000","heading":180,"speed":410,"status":"ACTIVE"}}}
```

## Documentation

- [Requirements and acceptance criteria](docs/REQUIREMENTS.md)
- [Architecture and proposed package structure](docs/ARCHITECTURE.md)
- [Data contract and JSON examples](docs/DATA_CONTRACT.md)
- [Test cases and implementation status](docs/TEST_CASES.md)
- [Development roadmap](docs/ROADMAP.md)
