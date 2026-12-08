# AeroRadar final implementation and test report

## A. Executive summary

AeroRadar now demonstrates Question 1 against a real local Spring Boot application and Chromium. The final clean test run on 8 December 2026 passed 120 tests in 1 minute 42 seconds. It ran the complete assignment scenario alongside the focused regressions.

## B. Phase-wise implementation

| Phase | Deliverable | Clean test count |
| --- | --- | ---: |
| 6 | Per-connection Fibonacci deadlines, FIFO dispatch, cancellations and timing diagnostics | 103 |
| 7 | Canvas pixel grouping, gray-to-green association and geometry conversion | 105 |
| 8 | Trusted hover, +15 px annotation drag and timed separate confirmation | 107 |
| 9 | Custom breaker, bounded fresh-paint probes, interruption cleanup and fault evidence | 114 |
| 10 | Actual altitude wire mutation, structured rejection, state preservation and recovery | 119 |
| 11 | Single-stream demonstration, final reports and genuine execution evidence | 120 |

## C. Files created and modified

| Paths | Purpose |
| --- | --- |
| `src/test/java/com/aeroradar/AeroRadar/automation/websocket/` | Interceptor, immutable frame history, policy, bounded per-connection queue, timing and mutation tests |
| `src/test/java/com/aeroradar/AeroRadar/automation/pixel/CanvasPixelDetector.java`, `src/test/resources/automation/canvas-pixel-detector.js` | Chromium sampler, pixel associations, coordinate conversion and fresh sampling |
| `src/test/java/com/aeroradar/AeroRadar/automation/pointer/` | Trusted input and timing boundary checks |
| `src/test/java/com/aeroradar/AeroRadar/automation/recovery/` | Three-state breaker, recovery driver, and state tests |
| `src/test/java/com/aeroradar/AeroRadar/integration/WebSocketInterceptionTest.java` | Real-browser scenarios, timing trials and full demonstration |
| `README.md`, `docs/ARCHITECTURE.md`, `docs/ROADMAP.md`, `docs/TEST_CASES.md`, `docs/WEBSOCKET_INTERCEPTION.md` | Updated usage, system architecture and test status |
| `docs/FIBONACCI_DELAY.md`, `docs/PIXEL_DETECTION.md`, `docs/PRECISION_MOUSE_AUTOMATION.md`, `docs/CIRCUIT_BREAKER.md`, `docs/MATHEMATICAL_CORRUPTION_TESTING.md` | Individual approaches, measurements and test evidence |
| `docs/REQUIREMENTS_TRACEABILITY.md`, `docs/FINAL_TEST_REPORT.md`, `docs/SUBMISSION_GUIDE.md`, `docs/INTERVIEW_GUIDE.md`, `docs/DEMO_SCRIPT.md`, `docs/evidence/` | Evaluation package, reports and genuine Chromium screenshots |

## D. Final architecture

The scheduler sends deterministic simulated updates through Spring WebSocket. A test-only route can delay or mutate incoming traffic before Chromium receives it. The browser validates messages, preserves accepted state, and paints a Canvas. The sampler consumes real pixel data and fresh layout geometry. Trusted input interacts through Canvas hit testing. The breaker checks stream identity, retires invalid coordinates, and gates a fresh probe. [Architecture and diagrams](ARCHITECTURE.md)

## E. Assignment requirement coverage

The traceability matrix maps Q1-A through Q1-F to implementation, tests and measured evidence. The Phase 11 demonstration verifies all six in one local scenario. [Requirements traceability](REQUIREMENTS_TRACEABILITY.md)

## F. Actual Fibonacci results

These are Java dispatch times and scheduling overshoot in the final clean run. Separate browser assertions verified that all seven original frame strings arrived in order.

| Frame | Configured (ms) | Elapsed (ms) | Overshoot (ms) |
| ---: | ---: | ---: | ---: |
| 1 | 1000 | 1007.733 | 7.733 |
| 2 | 1000 | 1003.532 | 3.532 |
| 3 | 2000 | 2018.534 | 18.534 |
| 4 | 3000 | 3004.930 | 4.930 |
| 5 | 5000 | 5026.428 | 26.428 |
| 6 | 8000 | 8013.209 | 13.209 |
| 7 | 8000 | 8013.155 | 13.155 |

The FIFO high-water mark was seven in this burst. A separate bounded-capacity scenario observed overflow, cancellation, and index reset on a fresh stream. [Scheduling details](FIBONACCI_DELAY.md)

## G. Pixel detection results

At DPR 2, Chromium observed gray RGB (156, 163, 175) at backing centroid (254.50, 254.43) and green RGB (55, 229, 138) at (263.75, 254.51). A 2036 × 1357 backing store mapped to a 1018 × 678.66 CSS-pixel rectangle at viewport origin (33, 240). The green point mapped to viewport (164.88, 367.28) and logical (124.36, 120.03). The independently received position was (124.40, 120.00). The browser also tested scroll, DPR, resize, timeout, and ambiguity rejection. [Pixel evidence](PIXEL_DETECTION.md)

## H. Precision mouse results

| Trial set | Attempts | Passed | Failed | Timing violations | Minimum (ms) | Median (ms) | Maximum (ms) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| First focused strict run | 8 | 7 | 1 | 1 | 33.4 | 38.75 | 121.2 |
| Phase 10 clean run before the native drag change | 8 | 7 | 1 | 1 | 38.8 | 44.6 | 157.6 |
| Final clean run | 8 | 8 | 0 | 0 | 38.0 | 43.6 | 46.8 |
| Final focused repeat | 8 | 8 | 0 | 0 | 39.9 | 44.4 | 99.0 |

The final focused repeat measured 45.7, 46.6, 60.4, 39.9, 99.0, 43.1, 42.0 and 42.5 ms. Final clean trial measurements were 40.2, 44.7, 46.8, 38.0, 39.6, 45.4, 43.1 and 44.1 ms. Each successful trial recorded +15.0 CSS px on X, 0.0 on Y, a trusted hover, a trusted drag and its release, and a separate trusted confirmation. The complete demonstration independently measured initial and recovery clicks at 60.6 and 53.7 ms in the clean run, and 95.0 and 51.4 ms in the focused run. [Event traces and interim runs](PRECISION_MOUSE_AUTOMATION.md)

## I. Circuit breaker results

A real resize and scroll produced `OUTDATED_GEOMETRY`, followed by CLOSED → OPEN → HALF_OPEN → CLOSED. The viewport center changed from (164.83, 407.18) to (149.44, 357.28). The focused resize test in the final suite measured 58.53 ms for the recovery call and 37.8 ms browser time for the probe. With real aircraft motion during a press, `TARGET_MOVED` stopped the candidate and the probe confirmed at x=169.56 CSS px in 81.8 ms. The reconnect case retired the old stream. The interrupted-pointer case verified actual capture release without confirmation. State tests cover failed probes, thresholds and exhaustion. [Recovery flow and traces](CIRCUIT_BREAKER.md)

## J. Mathematical corruption results

Chromium received the substituted altitude strings `"35000.75"`, `"1e+7"` and `"035000"` in place of `"35000"`. All produced `INVALID_ALTITUDE_FORMAT` and consumed transport sequence 8. AR-01 retained sequence 2, altitude 35,000 ft and X=124.4 while the rejected frame proposed X=128.8. The red error projection was verified separately from the accepted fields. Sequence 14 moved the aircraft to X=133.2 and restored green. Five unaffected aircraft remained active. [Wire JSON and comparisons](MATHEMATICAL_CORRUPTION_TESTING.md)

## K. Final automated test results

Windows 11 amd64, Oracle JDK 25.0.4 targeting Java 21, Apache Maven 3.9.16, Spring Boot 3.5.0, Playwright Java 1.52.0 and Chromium 136.0.7103.25. The Phase 5 baseline was 98 tests. Phases 6–11 added 22. Surefire reported 120 total, 120 passed, 0 failed, 0 errors and 0 skipped. Maven completed in 1 minute 42 seconds.

| Category | Tests passed |
| --- | ---: |
| Simulation, model and configuration | 24 |
| Backend state validation | 42 |
| Backend WebSocket, protocol and automatic streaming | 12 |
| Application startup and browser smoke | 2 |
| Canvas dashboard interactions | 10 |
| Real routed Chromium integration and full demonstration | 19 |
| Typed metadata, FIFO, timing, breaker and mutation unit tests | 11 |

## L. Issues discovered and resolved

Gray-to-green evidence initially raced Java-side sampling. The Phase 6 test captured the actual snapshot paint, and Phase 7 used an animation-frame pixel observer. Browser argument serialization required a Java double for a forwarded millisecond value. Phase 8 corrected dashboard heading formatting in its state oracle and a Windows source-encoding issue. Two real late attempts exposed input scheduling. The final Playwright Chromium drag uses native input without the generic HTML drag-and-drop protocol overhead and still verifies trusted browser events.

## M. Remaining limitations

The strict timing window is sensitive to host load. The historical misses are reported above and neither the window nor the eight-trial guard was relaxed. Recovery refuses ambiguous overlaps and retires old-stream candidates. Real queue overflow and breaker overflow handling are covered independently. Java deadline measurements end at dispatch; browser receipt is verified separately. JDK 25 emitted Mockito and Byte Buddy dynamic-agent warnings. The demonstrations used fictional traffic and one host environment.

## N. Commands executed

- `mvn clean test` passed the final 120-case suite.
- `mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test` passed in 33.562 seconds.
- Focused mouse timing, circuit breaker and mathematical mutation runs passed after the fixes described above. The final repeated timing command took 18.016 seconds and passed all eight trials and the timing unit test. The clean suite reports were preserved under `target/final-clean-reports` before this focused run.
- `mvn -o dependency:tree` passed. It places Playwright in test scope.
- `mvn spring-boot:run` bound to loopback on dynamic port 61696. Real Chromium showed hover and confirmed tracking after drag, pointer exit and a live update, with no browser errors. The app logged graceful shutdown, zero remaining sessions and exit code 0. The process and listener were verified closed.
- `git diff --check`, `git status` and `git log --oneline` checked the local checkpoint. Local documentation links and JSON examples parsed. The compiled application class reported Java 21 bytecode major version 65.

## O. Git history

| Phase | Local checkpoint |
| --- | --- |
| 6 | `980cd6f feat: implement Fibonacci-based WebSocket network delays` |
| 7 | `96ff591 feat: implement requestAnimationFrame Canvas pixel detection` |
| 8 | `9d10c58 feat: implement precision Canvas mouse automation and timing validation` |
| 9 | `75f2e1f feat: implement custom circuit breaker and coordinate recovery` |
| 10 | `c413847 feat: implement WebSocket mathematical state corruption testing` |
| 11 | `chore: finalize AeroRadar assignment implementation and documentation` |

The Phase 11 report is tracked within its own checkpoint. Use `git log -1 --format="%h %s"` on the delivery branch to read its hash.

## P. How to run the project

Configure `JAVA_HOME` (Java 21 or later) and Maven 3.9.x, then run from the directory containing `pom.xml`.

```powershell
mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
mvn spring-boot:run
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=9090"
mvn clean test
mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test
mvn "-Dtest=WebSocketInterceptionTest#repeatsTrustedPixelDrivenHoverDragAndSeparateConfirmation,InteractionTimingTest" test
mvn "-Dtest=DelaySchedulingTest,TrackingCircuitBreakerTest,MathematicalStateMutatorTest,RadarDashboardTest" test
```

The default startup uses a dynamic port shown in Tomcat's log. The fixed port must be free. [Environment setup](ENVIRONMENT_SETUP.md)

## Q. Submission readiness

**READY WITH DOCUMENTED LIMITATIONS.** The complete demonstration and default suite passed. The source, local checkpoints, traceability and real browser evidence support submission, with the timing sensitivity and pixel association bounds described above. [Evidence index](evidence/README.md)
