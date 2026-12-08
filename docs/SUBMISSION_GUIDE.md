# Submission guide

AeroRadar demonstrates Question 1 using a loopback Spring Boot simulator, real WebSocket traffic, a Canvas dashboard and Playwright Chromium. The repository contains the source, the complete Maven suite, and bounded screenshots and measured reports. The [traceability matrix](REQUIREMENTS_TRACEABILITY.md) connects each requirement to its code, test, and evidence.

## Reproduce

Use a JDK that targets Java 21, Maven 3.9.x and the Playwright Chromium binary. With `JAVA_HOME` and Maven configured, open PowerShell in the repository root.

```powershell
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn clean test
mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=9090"
```

The fixed port must be free. To use a dynamic port, omit the arguments and read Tomcat's log. The [README](../README.md) describes the manual dashboard and other test commands. See [the evidence index](evidence/README.md) and [demo script](DEMO_SCRIPT.md) for the presentation order.

## Where to inspect

- Backend simulation and ordered streaming live in `simulation`, `validation` and `websocket` under `src/main/java`.
- Rendering, the validated state store and pointer handling live in `src/main/resources/static/js`.
- The interceptor, delay policy, pixel detector, pointer controller and circuit breaker live under `src/test/java`. The browser pixel sampler lives under `src/test/resources/automation`.
- `WebSocketInterceptionTest` runs the focused browser scenarios and the assignment demonstration. `target/surefire-reports` records the execution and console traces.

Check the final Maven exit code and Surefire totals. The 30–100 ms window uses the browser event clock. FIFO overshoot uses Java dispatch timing. The two measurements use independent clocks. Timing is host-sensitive, and a crowded or obscured Canvas can prevent a valid target match. [Actual runs and limitations](FINAL_TEST_REPORT.md)

## Submission checklist

- Run the clean suite and the focused demonstration from the submitted commit.
- Review the local Git checkpoints for each phase and check the working tree.
- Send the source and documentation with the bounded evidence directory.
- Leave generated Maven output, browser caches and local environment configuration out of the submission.
