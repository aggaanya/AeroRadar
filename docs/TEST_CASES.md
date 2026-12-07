# AeroRadar test plan

The Phase 2 clean run passed 66 tests with zero failures, errors or skips, including both existing environment smoke tests. SIM-01 and SIM-02 are implemented and passed. Streaming, rendered-pixel, pointer, resilience and WebSocket mutation cases remain planned. Tests use local fixtures and isolate their scenarios.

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
| WS-01 | Q1-A | Verify standard WebSocket connectivity and stream order | Application on random loopback port | Connect to `/ws/radar`, read the snapshot and wait for updates, then reconnect | Fresh stream IDs and snapshots on distinct connections | Snapshot sequence 1 has six aircraft. Following sequences are contiguous and the new connection restarts at 1. | Planned |
| WS-02 | Q1-A, Q1-E | Verify duplicate and gap handling | Browser has a valid snapshot and accepted updates | Deliver an older frame, then a frame with a forward gap | Older frame is discarded. The gap initiates resynchronization. | No rollback. A replacement snapshot commits atomically and retired frames have no effect. | Planned |
| WS-03 | Q1-B | Confirm incoming-only route behavior | Loopback stream and Playwright route installed before navigation | Connect upstream through the route and compare captured and forwarded frames with mutation off | Browser receives actual server frames | Correlate stream IDs and sequence numbers. Incoming frames pass through the test hook exactly once. | Planned |

Phase 2 evidence is in `AircraftStateTest`, `SimulationConfigurationTest`, `AircraftMovementCalculatorTest`, `AircraftSimulationServiceTest`, and `AircraftStateValidatorTest`. These also cover value equality, property binding, configurable loading, monotonic timestamps, concurrent snapshots and ticks, and reset. JSON token coercion and envelope checks are part of the planned streaming boundary.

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
