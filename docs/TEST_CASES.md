# AeroRadar test plan

Phase 4 shipped with 89 passing tests. The tracking fix brought the Phase 5 baseline to 90 tests. Phase 5 adds six Chromium cases and two metadata cases. The clean suite passed 98 tests with zero failures, errors or skips. Fibonacci delays, pixel grouping, precision timing, circuit breaker and intercepted mutation cases remain planned.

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
| DEL-01 | Q1-B | Calculate Fibonacci deadlines | Injectable monotonic clock and default delay settings | Request the first six delays, then repeat after reconnection | Initial sequence repeats on a fresh connection | Values are exactly 1000, 1000, 2000, 3000, 5000 and 8000 ms in both runs | Planned |
| DEL-02 | Q1-B | Verify the delay cap and configuration | Default and smaller test caps | Advance through many entries and validate configured boundaries | Delay saturates without overflow | All default terms after the sixth equal 8000 ms. The configured cap holds and invalid inputs are rejected. | Planned |
| DEL-03 | Q1-B | Verify FIFO and ongoing browser event delivery | Routed stream, controllable scheduler and burst input | Queue frames with equal and reversed due times, observe an unrelated browser frame event, then advance the clock | Browser events continue while later frames wait for the head | No early sends, drops or reordering. Report each requested delay and actual forward time. | Planned |
| PIX-01 | Q1-C | Detect aircraft from rendered pixels | Known six-marker Canvas frame with distinguishable grid | Capture RGBA after paint, cluster matching RGB pixels and compare centroids with the fixture | Grid and labels are excluded and markers are located | Six expected groups and centroids within the proposed 1 backing-pixel tolerance on the controlled fixture. A grid-only frame yields zero. | Planned |
| PIX-02 | Q1-C | Detect gray-to-active transition | Snapshot followed by active updates, including a delivery burst | Await the gray paint, sample pixels, then await and sample a newer active paint | One rendered loading frame precedes green | Color and centroid evidence comes from `getImageData()` on both frames and applies to the same aircraft | Planned |
| PIX-03 | Q1-C, Q1-D | Convert coordinates under scaling | Borderless canvas at a nonzero offset, multiple display sizes and DPR settings | Sample a centroid and compare its converted coordinates with captured pointer events | Coordinates track canvas geometry | Pointer lands within 1 CSS pixel of the controlled fixture's expected point. Scroll or resize triggers recalculation. | Planned |

## Pointer actions and recovery

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| PTR-01 | Q1-D | Hover on the detected aircraft | Fresh active pixels and known target | Move the mouse to the converted centroid and read hover evidence | Tracking annotation appears for that aircraft | Target ID matches the fixture and a nearby background point does not select it | Planned |
| PTR-02 | Q1-D | Drag the annotation +15 pixels along X | Hovered target, stationary fixture and visible handle | Press on the annotation handle, move +15 CSS px horizontally, release | Annotation offset changes on X only | Recorded `dx = 15` and `dy = 0`. The button is released and the release produces no confirmation. | Planned |
| PTR-03 | Q1-D | Validate confirmation timing | Browser attempt instrumentation and fresh pixels | Execute the full gesture. Separately drive controlled early, boundary, late and missing click cases. | Outcome uses the same attempt's real validation and trusted click timestamps | Nominal browser attempt meets 30–100 ms inclusive. Controlled checks accept 30 and 100, reject earlier and later values, and fail when the click is missing. | Planned |
| RES-01 | Q1-E | Recover from a stale frame or repaint delay | Open browser, fixture can hold paint or withhold an aircraft update | Fault the next frame, release fresh data, then retry | Old candidate is discarded, new paint and geometry are sampled | Attempt history identifies the stale or delayed paint. A newer paint ID and recomputed coordinates precede the successful retry. | Planned |
| RES-02 | Q1-E | Verify breaker transitions and bounded probes | Injectable breaker clock and outcomes | Cause two consecutive failures, attempt while OPEN, advance clock and provide a new frame, then drive probe failure and success | Breaker follows CLOSED → OPEN → HALF_OPEN with one probe | Open attempts send no pointer events. Failed probe reopens, successful probe closes, and exhaustion reports failure. | Planned |
| RES-03 | Q1-E | Verify safe interruption and fault classification | An instrumented drag with fault injection | Move the aircraft, change grid geometry, fail a pixel sample, and force a late confirmation in separate scenarios | Faults are distinguishable and recovery recalculates geometry | No stuck button or duplicate confirmation. Failures are recorded, and stale coordinates are discarded before any retry. | Planned |

## Mathematical state and teardown

| ID | Requirement | Objective | Preconditions | Steps | Expected result | Acceptance criteria | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| MUT-01 | Q1-F | Reject fractional altitude | Accepted altitude `"35000"` and active marker | Replace one incoming altitude string with `"35000.75"`, keeping its envelope | Rejection crosses the structured error boundary | `INVALID_ALTITUDE_FORMAT`, field and sequence recorded. Last accepted aircraft state is identical. | Planned |
| MUT-02 | Q1-F | Reject scientific notation | Same fixture as MUT-01 | Replace the altitude with `"1e+7"` | Rejection occurs before conversion | Structured error records the original string. No accepted numeric state or metadata changes. | Planned |
| MUT-03 | Q1-F | Detect partial or silent corruption and prove recovery | Snapshot of all accepted aircraft fields and published frame metadata | Inject malformed altitude alongside legitimate movement, compare full before/after state, then deliver a valid frame | Invalid frame produces an error with an atomic rejection. Next valid frame clears the error. | State comparison catches mutation of any field or accepted sequence. The next valid update commits and paints normally. | Planned |
| LIFE-01 | Q1-B, Q1-E | Clean up sessions, queues and pointer state | Routed browser with queued frames and an interrupted gesture | Close the route, browser context and application while work is pending | No post-close sends, retained sessions or held pointer | Tasks are canceled, resources exit, and cleanup checks pass within bounded fixture time | Planned |
