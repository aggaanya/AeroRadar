# AeroRadar test plan

Phase 4 shipped with 89 passing tests. The tracking fix brought the Phase 5 baseline to 90 tests. Phase 5 adds six Chromium cases and two metadata cases. The clean suite passed 98 tests with zero failures, errors or skips. The Phase 6–11 outcomes and measurement details are linked in the [final test report](FINAL_TEST_REPORT.md).

## Environment checks

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| ENV-01 | Q1-A prerequisite | Load the Spring context | System Maven and JDK with dependencies resolved | Run `AeroRadarApplicationTests` | Application configuration loads | Surefire reports `contextLoads` with zero errors | Implemented and passed |
| ENV-02 | Q1-B prerequisite | Initialize the browser and execute JavaScript | Playwright Chromium is installed | Run `PlaywrightSmokeTest` with its inline page | Chromium renders the title and heading and executes the DOM read | Test asserts title, visible heading and JavaScript result | Implemented and passed |
| ENV-03 | Q1 automation prerequisite | Verify browser resource cleanup | ENV-02 and Playwright browser diagnostics | Run the smoke test with `DEBUG=pw:browser` and inspect the exit and cleanup messages | Chromium exits and temporary directories are cleaned up | Browser exits with code 0 and cleanup completes | Verified in Phase 0 |

## Simulation and streaming

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| SIM-01 | Q1-A | Validate deterministic six-aircraft simulation | Fixed clock, settings and roster | Compare 1,500 ticks of two runs, check wall reflections, then reset and replay the first tick | Matching state histories with bounded movement | Six unique IDs, fixed order, equal field values at equal ticks, coordinates inside the inset | Implemented and passed |
| SIM-02 | Q1-A, Q1-F | Validate backend field rules and atomic updates | Valid fixture plus invalid field values | Validate bounds, raw altitude strings, missing reference fields, invalid identities and non-finite coordinates. Submit malformed updates with changed coordinates. | Structured diagnostics preserve the rejected value and leave the accepted state intact | Canonical in-range values pass. Rejected candidates preserve the full snapshot and leave the next revision available. | Implemented and passed |
| WS-01 | Q1-A | Verify standard WebSocket connectivity and stream order | Application on random loopback port | Connect to `/ws/radar` on each supported alias, read the snapshot, step through a full roster, then reconnect | Fresh stream IDs and snapshots on distinct connections | Sequence 1 contains the six loading aircraft. Contiguous updates carry active state and reconnect resumes current positions at sequence 1. | Implemented and passed |
| WS-02 | Q1-A, Q1-E | Verify duplicate and gap handling | Browser has a valid snapshot and accepted updates | Deliver an older frame, then a frame with a forward gap | Older frame is discarded. The gap initiates resynchronization. | No rollback. A replacement snapshot commits atomically and retired frames have no effect. | Planned |
| WS-03 | Q1-B | Confirm incoming-only route behavior | Real loopback stream and Playwright route installed before navigation | Capture the upstream snapshot and a full round-robin, then compare to the browser's message event data | Browser receives actual server frames and paints gray before green | One six-aircraft snapshot at sequence 1, canonical string altitudes, contiguous updates, exact text in order once per frame, and no stream mismatch. | Implemented and passed |

Phase 2 evidence is in `AircraftStateTest`, `SimulationConfigurationTest`, `AircraftMovementCalculatorTest`, `AircraftSimulationServiceTest`, and `AircraftStateValidatorTest`. These also cover value equality, property binding, configurable loading, monotonic timestamps, concurrent snapshots and ticks, and reset.

## Phase 3 streaming verification

| ID | Requirement | Objective and setup | Steps and acceptance evidence | Status |
| --- | --- | --- | --- | --- |
| WS-04 | Q1-A | Verify JSON framing and canonical string altitude with known state | Serialize snapshot and update records. Check exact keys and type, independent transport numbering, three-digit UTC timestamps, and literal string altitudes. | Implemented and passed |
| WS-05 | Q1-A | Verify shared scheduled and manual ticks | Capture the configured fixed-delay task, inject a failure, run it again, and verify shutdown. On a random-port server, receive consecutive automatic updates. In a separate context disable scheduling and drive explicit ticks. | Implemented and passed |
| WS-06 | Q1-A | Reproduce both registration and tick races using latches | Pause after the tick commits or after snapshot capture. Start the competing operation. Verify snapshot first, an already-committed update in the snapshot, and a subsequent update delivered exactly once. | Implemented and passed |
| WS-07 | Q1-A | Check multiple sessions and reconnect | Register sessions concurrently and compare updates for staggered clients. Check distinct IDs and sequence counters, then disconnect one client and reconnect to the latest snapshot while the other continues. | Implemented and passed |
| WS-08 | Q1-A | Check server backpressure and teardown with controlled transport | Block one writer, fill a two-frame queue, and verify close 1013 while a healthy writer continues. Confirm discarded frames are not sent, writer slots remain bounded, send failures close the failed session, and shutdown releases writers. | Implemented and passed |
| WS-09 | Q1-A, Q1-F transport prerequisite | Verify structured errors preserve simulation revisions | Force a generated tick validation error, check its sequenced error payload, then commit the next valid update. Browser-side mutation remains a separate test. | Implemented and passed |
| WS-10 | Q1-A | Verify loopback endpoint origin and read-only policy | Accept a same-origin upgrade, reject a cross-origin upgrade with HTTP 403, and close a client application write with 1008. | Implemented and passed |

The [standalone capture](../README.md#observed-websocket-frames) records sequence 1 with six aircraft, sequences 2 and 3 with active updates and string altitudes, normal client closure, and graceful application shutdown.

## Phase 4 Chromium verification

UI-01 through UI-10 all passed. The browser tests drive the real loopback endpoint with deterministic server ticks. The Canvas assertions sample known fixture centers and neighboring pixels. These are application rendering tests. Pixel grouping, automatic target detection and precision timing are covered by later phases.

| ID | Requirement | Test and acceptance evidence |
| --- | --- | --- |
| UI-01 | Q1-A | Load the dashboard at the root and check all panels, six unique aircraft, local requests, no page errors, background and actual core colors. Advance a server tick and verify the same frame sequence in the browser and green pixels at the updated server position. |
| UI-02 | Q1-C | Hold the first animation callback in the test while two real WebSocket updates arrive. Restore native scheduling. Sample five solid gray pixels in each of the six cores and green pixels on the later frame. Verify the two queued updates are applied in order after the barrier. |
| UI-03 | Q1-F prerequisite | Exercise validator and store in Chromium with malformed JSON, malformed and numeric altitude, invalid coordinates, identity, speed and heading, invalid status, duplicates, gaps, bad streams and invalid snapshots. Check a real red error core, immutable accepted state, and subsequent valid recovery. |
| UI-04 | Q1-D prerequisite | Use trusted Canvas hover, drag 15 CSS pixels horizontally during a live update, verify capture is released and tracking remains unconfirmed, then click separately. Verify the confirmed callsign, event-log entry, and real browser-relative timestamps. |
| UI-05 | Q1-D prerequisite | Cancel an in-flight drag and verify the offset rolls back, pointer capture is released, and no confirmation is recorded. |
| UI-06 | Q1-C, Q1-D prerequisite | Configure an 800 × 500 logical radar in the server, resize the browser at DPR 2, scroll, and verify letterboxed coordinate round-trips, sampled pixels, pointer hit testing and keyboard roster selection. |
| UI-07 | Q1-E prerequisite | Advance the browser clock beyond the freshness threshold and confirm amber Canvas pixels with accepted data intact. A genuine subsequent update paints green. |
| UI-08 | Q1-A, Q1-E prerequisite | Close the native socket and verify one automatic reconnect, a new stream and gray snapshot, old callback suppression, and timer/socket cleanup on page exit during backoff. |
| UI-09 | Q1-A prerequisite | Fill the 64-frame loading FIFO with real server messages. The next frame triggers recovery. Verify fresh sequence 1, a single managed frame callback during suspension, and the 80-entry diagnostic cap. |
| UI-10 | Q1-D prerequisite | Press an active Canvas marker, drive real WebSocket updates that move it beyond its former hit area, then release at the original pointer position. Verify the original aircraft is confirmed, another aircraft can be previewed, and the gold ring follows the confirmed aircraft through a later update after the pointer leaves. |

The standalone Maven application was also checked with live ticks. The five [browser screenshots](../README.md#dashboard) show the loading, active, tracking, annotation drag and responsive views. The sessions closed, and Spring Boot logged graceful shutdown.

## Phase 5 interception verification

All eight Phase 5 cases passed. The [interception guide](WEBSOCKET_INTERCEPTION.md#observed-pass-through-frames) contains measured results and actual frames. Chromium connects to Spring Boot over loopback, and manual server ticks produce the fixture frames through the regular stream.

| Case | Evidence |
| --- | --- |
| Pass-through `WS-03` | Compare the interceptor's seven original strings to the browser's seven message events, including order and count. Sample six gray cores before the first tick and six green cores after the round-robin. |
| Reconnect | Close the browser socket and let the dashboard reconnect. Verify connection IDs 1 and 2, independent sequences, distinct stream IDs, a new gray snapshot, and exact browser delivery across both streams. |
| Endpoint and read-only policy | An auxiliary URL with a query string receives its real snapshot outside the route. An application write on the routed socket reaches the real server and closes with code 1008. |
| Diagnostic limits and teardown | Drive more frames than the configured history size. Verify counts survive eviction, cross-thread calls are rejected, and interceptor, page, and browser-context closure release the session. |
| Metadata unit checks | Verify ordinary extraction and explicit errors for malformed JSON, trailing tokens, missing metadata and binary messages without mutating any live stream. |

## Delay and rendered pixels

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| DEL-01 | Q1-B | Calculate Fibonacci deadlines | Injectable monotonic clock and default delay settings | Run `DelaySchedulingTest` and the delayed reconnect case. | One-based terms start at 1 on both connections. | See measured evidence and focused tests in the final report. | Implemented and passed |
| DEL-02 | Q1-B | Verify the delay cap and configuration | Default and smaller test caps | Verify default cap, invalid indexes and `Long.MAX_VALUE`. | All terms at or beyond index 6 saturate at 8000 ms. | See measured evidence and focused tests in the final report. | Implemented and passed |
| DEL-03 | Q1-B | Verify FIFO and ongoing browser event delivery | Routed stream, controllable scheduler and burst input | Test tied deadlines and observe seven unscaled real frames. Verify overflow and cancellation separately. | No early dispatch and FIFO receipt for admitted frames. | See measured evidence and focused tests in the final report. | Implemented and passed |
| PIX-01 | Q1-C | Detect aircraft from rendered pixels | Known six-marker Canvas frame with distinguishable grid | Paint test components in Chromium and sample the actual dashboard. | Tolerance, centroid, active and gray colors, and merged-cluster rejection are asserted. | See measured evidence and focused tests in the final report. | Implemented and passed |
| PIX-02 | Q1-C | Detect gray-to-active transition | Snapshot followed by active updates, including a delivery burst | Observe the snapshot and wait for a real first update from the delayed route. | The same pixel-associated aircraft turns green. | See measured evidence and focused tests in the final report. | Implemented and passed |
| PIX-03 | Q1-C, Q1-D | Convert coordinates under scaling | Borderless canvas at a nonzero offset, multiple display sizes and DPR settings | Use 2x DPR, scroll, resize and compare the centroid to the independent wire position. | CSS and logical coordinates match the observed layout. Old geometry is refused. | See measured evidence and focused tests in the final report. | Implemented and passed |

## Pointer actions and recovery

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| PTR-01 | Q1-D | Hover on the detected aircraft | Fresh active pixels and known target | Hover at the pixel-derived centroid in all timed trials. | Trusted diagnostics identify the intended aircraft. | See measured evidence and focused tests in the final report. | Implemented and passed |
| PTR-02 | Q1-D | Drag the annotation +15 pixels along X | Hovered target, stationary fixture and visible handle | Press at the aircraft marker, move +15 CSS px on X, release, and click separately. | Exact observed X/Y displacement and unchanged authoritative fields. | See measured evidence and focused tests in the final report. | Implemented and passed |
| PTR-03 | Q1-D | Validate confirmation timing | Browser attempt instrumentation and fresh pixels | Run eight actual Chromium trials and independent unit boundary checks. | Only measured 30–100 ms confirmation attempts pass. | See measured evidence and focused tests in the final report. | Implemented and passed |
| RES-01 | Q1-E | Recover from a stale frame or repaint delay | Open browser, fixture can hold paint or withhold an aircraft update | Withhold a paint and resize or deliver a real movement update. | Wait is bounded and recovery uses a newer same-stream paint. | See measured evidence and focused tests in the final report. | Implemented and passed |
| RES-02 | Q1-E | Verify breaker transitions and bounded probes | Injectable breaker clock and outcomes | Exercise the state machine with configurable thresholds and probe limits. | Probes cannot overlap and exhaustion is terminal. | See measured evidence and focused tests in the final report. | Implemented and passed |
| RES-03 | Q1-E | Verify safe interruption and fault classification | An instrumented drag with fault injection | Resize/scroll, move the aircraft during the gesture, reconnect and interrupt a real pointer press. | Reasons are distinguishable, capture is released, and successful probes use recalculated coordinates. | See measured evidence and focused tests in the final report. | Implemented and passed |

## Mathematical state and teardown

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| MUT-01 | Q1-F | Reject fractional altitude | Accepted altitude `"35000"` and active marker | Mutate a delayed real update to fractional altitude. | Structured rejection and preserved accepted state. | See measured evidence and focused tests in the final report. | Implemented and passed |
| MUT-02 | Q1-F | Reject scientific notation | Same fixture as MUT-01 | Mutate a real update to scientific notation and reconnect. | Structured rejection, accepted values intact, and mutation scoped to the old stream. | See measured evidence and focused tests in the final report. | Implemented and passed |
| MUT-03 | Q1-F | Detect partial or silent corruption and prove recovery | Snapshot of all accepted aircraft fields and published frame metadata | Compare the accepted snapshot across malformed updates and valid recovery. | All accepted fields and metadata are preserved, and a following valid update succeeds. | See measured evidence and focused tests in the final report. | Implemented and passed |
| LIFE-01 | Q1-B, Q1-E | Clean up sessions, queues and pointer state | Routed browser with queued frames and an interrupted gesture | Close routed browsers, interrupt a real held press and check server sessions, then stop the standalone server. | Capture, sockets, queues and application exit within their fixture bounds. | See measured evidence and focused tests in the final report. | Implemented and passed |
