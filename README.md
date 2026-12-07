# AeroRadar

**Real-Time Air Traffic Simulation and Resilient Automation Testing Framework**

AeroRadar is a local Java project for Question 1 of the Frugal Testing AI-Native Software Engineer Intern assignment. It combines a deterministic aircraft simulation, native WebSocket streaming, and a Canvas dashboard. The dashboard displays six fictional aircraft and supports local hover, annotation drag, and confirmed tracking.

## Current status

Phases 0–5 are complete. The Canvas dashboard receives a gray snapshot before painting active updates. It shows live counts, a keyboard-accessible roster, track details and a bounded event log. The browser preserves the last accepted positions and reconnects after stream failures. The test-only interceptor records incoming messages and forwards them unchanged. The clean suite passed 98 tests. Fibonacci delays and precision automation remain planned. See the [development roadmap](docs/ROADMAP.md).

## Dashboard

![Active six-aircraft Canvas dashboard](docs/screenshots/02-active.png)

Live Chromium captures from the standalone application show the [initial loading frame](docs/screenshots/01-loading.png), [confirmed track](docs/screenshots/03-tracking.png), [dragged annotation](docs/screenshots/04-annotation-drag.png), and [responsive layout](docs/screenshots/05-responsive.png).

## Technology

- Oracle JDK 25.0.4 for verification, targeting Java 21
- System Maven 3.9.16
- Spring Boot 3.5.0 with Spring Web and Spring WebSocket
- JUnit Jupiter 5.12.2 and Playwright Java 1.52.0 with Chromium 136.0.7103.25
- HTML5 Canvas, native JavaScript modules, and CSS

## Project structure

Under `com.aeroradar.AeroRadar`, `config` binds settings and registers the endpoint, `model` defines aircraft records and the roster, and `simulation` owns tick and movement rules. `validation` and `exception` enforce the state contract. `websocket` maps state to JSON and owns ordered, bounded session delivery. The [architecture](docs/ARCHITECTURE.md) describes the ordering lock, writer limits, and reconnection.

`src/main/resources/static` contains the dashboard HTML, CSS and browser modules. The `web` package exposes read-only simulation settings for the client. See the [frontend guide](docs/FRONTEND_GUIDE.md) for rendering, geometry, interactions and diagnostics.

## Setup and tests

Configure `JAVA_HOME` and add the JDK and Maven binaries to `PATH`. In PowerShell, run the commands from the directory containing `pom.xml`.

```powershell
mvn -version
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn clean test
```

Run the dashboard browser tests with `mvn "-Dtest=RadarDashboardTest" test`. Run the streaming tests without Chromium using `mvn "-Dtest=RadarWebSocketIntegrationTest,RadarSessionManagerTest,RadarMessageSerializationTest,SimulationSchedulerTest,AutomaticRadarStreamingTest" test`. See the [environment guide](docs/ENVIRONMENT_SETUP.md) for troubleshooting.

Run the WebSocket pass-through and metadata tests with `mvn "-Dtest=WebSocketInterceptionTest,InterceptedFrameTest" test`. The [interception guide](docs/WEBSOCKET_INTERCEPTION.md) includes captured messages and browser verification.

## Open the dashboard

```powershell
mvn spring-boot:run
```

Read the port from Tomcat’s startup log and open `http://127.0.0.1:<port>/`. Hover over a marker to inspect it. Drag the marker or its label to move only the annotation. Click the marker or label separately to confirm tracking. A gold ring follows the tracked aircraft, and Track details shows **Tracking confirmed** with its callsign. Use the callsign buttons to select aircraft by keyboard. Press **Ctrl+C** to stop the application.

For raw frames, connect a standard WebSocket client to `ws://127.0.0.1:<port>/ws/radar`. To choose a fixed free port, run `mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=9090"`.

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
- [Frontend guide](docs/FRONTEND_GUIDE.md)
- [WebSocket interception](docs/WEBSOCKET_INTERCEPTION.md)
- [Data contract and JSON examples](docs/DATA_CONTRACT.md)
- [Test cases and implementation status](docs/TEST_CASES.md)
- [Development roadmap](docs/ROADMAP.md)
