# AeroRadar

AeroRadar is a local fictional aircraft simulation and browser automation project for Question 1 of the Frugal Testing assignment. A Spring Boot server streams six moving aircraft over WebSocket to a Canvas dashboard. The Playwright test harness uses the same application to exercise network delays, pixel-driven interaction, recovery from stale coordinates, and malformed state.

## Live Demo

[![Launch Live Demo](https://img.shields.io/badge/Launch_Live_Demo-Vercel-000000?style=for-the-badge&logo=vercel&logoColor=white)](https://aeroradarfront.vercel.app)
[![Open Render Backend](https://img.shields.io/badge/Open_Render_Backend-Render-46E3B7?style=for-the-badge&logo=render&logoColor=black)](https://aeroradar.onrender.com)

| Service | URL |
| --- | --- |
| Frontend | [Vercel dashboard](https://aeroradarfront.vercel.app) |
| Backend | [Spring Boot on Render](https://aeroradar.onrender.com) |
| Health check | [Backend health](https://aeroradar.onrender.com/health) |
| Configuration API | [Radar configuration](https://aeroradar.onrender.com/api/radar/config) |

Vercel serves the static dashboard. The browser fetches configuration from the Spring Boot backend on Render over HTTPS and receives aircraft updates directly over a secure WebSocket (WSS).

After inactivity, the Render Free instance may take 50 seconds or longer to start. Open the [backend health check](https://aeroradar.onrender.com/health), then reload the dashboard once it reports `UP`.

![Six active aircraft on the Canvas radar](docs/screenshots/02-active.png)

## Architecture

```mermaid
flowchart LR
    Sim["Deterministic simulation"] --> WS["Loopback WebSocket"]
    WS --> Client["Browser WebSocket and validation"]
    WS --> Route["Test-only Playwright route"]
    Route --> FIFO["Fibonacci delay and optional altitude mutation"]
    FIFO --> Client
    Client --> Canvas["Canvas and tracking panel"]
    Canvas --> Pixels["Painted pixel detection"]
    Pixels --> Pointer["Trusted mouse input"]
    Pointer --> Canvas
    Pointer --> Recovery["Bounded recovery"]
    Recovery --> Pixels
```

Production Java is under `src/main/java`, and the Canvas dashboard lives in `src/main/resources/static`. Java test automation lives under `src/test/java`, with the test-only pixel sampler under `src/test/resources/automation`. The [architecture](docs/ARCHITECTURE.md) and [data contract](docs/DATA_CONTRACT.md) explain the boundaries.

## Setup on Windows PowerShell

Install a JDK that can compile for Java 21 and Maven 3.9.x. Set `JAVA_HOME`, add both binaries to `PATH`, and run these commands from the directory containing `pom.xml`. Dependencies and the Chromium binary must be downloaded once.

```powershell
java -version
mvn -version
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn clean test
```

Spring Boot 3.5.0, JUnit Jupiter, and Playwright Java 1.52.0 power the build and tests. The dashboard uses HTML5 Canvas, native JavaScript modules, and CSS. See the [environment guide](docs/ENVIRONMENT_SETUP.md) for browser-cache and JDK troubleshooting.

## Run the dashboard

```powershell
mvn spring-boot:run
```

Open `http://127.0.0.1:<port>/` using the dynamic port shown in Tomcat's startup log. For a fixed port, choose an available one.

```powershell
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=9090"
```

Hover over a moving marker to inspect it. Drag its label or marker to offset the annotation, then click separately to confirm tracking. The gold ring and Track details persist after the mouse leaves. You can also select an aircraft with the roster's callsign buttons. Press Ctrl+C to stop the application. The native stream endpoint is `/ws/radar`.

## Reproduce the assignment

```powershell
mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test
mvn "-Dtest=WebSocketInterceptionTest#repeatsTrustedPixelDrivenHoverDragAndSeparateConfirmation,InteractionTimingTest" test
mvn "-Dtest=RadarDashboardTest,RadarWebSocketIntegrationTest,TrackingCircuitBreakerTest,DelaySchedulingTest" test
```

- The incoming test route preserves the original WebSocket JSON and schedules each frame from its own arrival time. The delays start at 1 s, 1 s, 2 s, 3 s, 5 s and cap at 8 s. [Delay measurements](docs/FIBONACCI_DELAY.md)
- The detector associates painted gray and green marker cores by color, size and motion. It maps their centroids to viewport coordinates using actual Canvas geometry. [Pixel detector](docs/PIXEL_DETECTION.md)
- Trusted mouse input drags by +15 CSS pixels and confirms in a separate click. Chromium's monotonic clock measures the inclusive 30–100 ms window. [Mouse traces](docs/PRECISION_MOUSE_AUTOMATION.md)
- The custom breaker retires stale candidates and requires a newer paint and recalculated grid before a recovery probe. [Recovery traces](docs/CIRCUIT_BREAKER.md)
- Test-only altitude mutations travel over the actual route. The browser reports structured rejection, preserves accepted state and resumes on a valid update. [Mutation evidence](docs/MATHEMATICAL_CORRUPTION_TESTING.md)

On 8 December 2026, the clean suite passed 120 tests with no failures, errors or skips. The complete single-stream demonstration also passed. See the [final test report](docs/FINAL_TEST_REPORT.md) for measured results, the [traceability matrix](docs/REQUIREMENTS_TRACEABILITY.md) for coverage, and the [evidence index](docs/evidence/README.md) for browser screenshots. Timing varies with browser and host scheduling, and overlapping cores deliberately fail ambiguous detection. The simulation runs on loopback and its coordinates and traffic are fictional.

## Evaluator materials

- [Submission guide](docs/SUBMISSION_GUIDE.md)
- [6-minute demonstration](docs/DEMO_SCRIPT.md)
- [Interview guide](docs/INTERVIEW_GUIDE.md)
- [Test cases](docs/TEST_CASES.md)
- [Roadmap](docs/ROADMAP.md)


## Vercel and Render deployment

Vercel builds the canonical static dashboard and publishes it from `target/vercel`. The Render production profile runs the read-only simulator and serves HTTPS configuration and WSS through Render's TLS proxy. Follow the [deployment guide](docs/DEPLOYMENT_GUIDE.md) for the single-repository setup, exact platform settings, origin policy, smoke tests, and rollback.
