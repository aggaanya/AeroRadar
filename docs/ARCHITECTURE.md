# AeroRadar architecture

## Components and data flow

Spring Boot wires the in-memory aircraft simulator. The diagram shows how the planned scheduler, same-origin WebSocket, Canvas client, and test harness will connect to it in later phases.

```mermaid
flowchart LR
  subgraph Server["Spring Boot on loopback"]
    Tick["Single simulation scheduler"] --> Sim["Aircraft model and simulation service"]
    Sim --> Validate["State validation and immutable snapshots"]
    Validate --> Stream["WebSocket handler and JSON serialization"]
    Config["WebSocket configuration"] --> Stream
  end
  subgraph Browser["Browser"]
    Client["WebSocket client"] --> State["State manager and diagnostics"]
    State --> Paint["Animation frame manager and radar renderer"]
    Paint --> Canvas["Canvas and tracking annotation"]
  end
  subgraph Tests["Playwright Java test sources"]
    Driver["Browser manager and event loop"] --> Route["Incoming route, mutation and delay"]
    Driver --> Pixel["Pixel detection and coordinate conversion"]
    Pixel --> Mouse["Mouse controller and timing"]
    Mouse --> Breaker["Circuit breaker"]
    Breaker --> Pixel
    Route --> Report["Test report"]
    Breaker --> Report
  end
  Stream -->|Normal browser| Client
  Stream -->|Routed test browser| Route
  Route --> Client
  Canvas -->|Pixel samples and viewport metrics| Pixel
  Mouse -->|Pointer events| Canvas
```

| Layer | Component responsibilities |
| --- | --- |
| Backend | The implemented model, fixture, validator, and simulation service provide immutable aircraft states and one bounded movement step per explicit tick. In Phase 3, the scheduler will drive ticks and the WebSocket handler will register `/ws/radar`, assign per-session metadata, serialize JSON, and manage clients. |
| Frontend | The WebSocket client checks connection generation and reconnects on protocol errors. The state manager validates incoming messages and maintains the last accepted state. The animation frame manager schedules Canvas paints and records paint generation, sequence and geometry. The renderer draws markers and annotations. The interaction handler maintains hover, pointer capture, tracking offset and confirmation evidence. Diagnostics expose errors, readiness and frame metadata. |
| Automation | The browser manager owns Playwright, browser, context and page. The incoming route applies test-only mutations and schedules Fibonacci delivery. Pixel and coordinate utilities derive interaction points. The mouse controller records outcomes through browser timing instrumentation. A circuit breaker yields recovery decisions. Reports correlate frame, aircraft, attempt, delay and timing records. |

## WebSocket sequence

```mermaid
sequenceDiagram
  participant S as Loopback server
  participant R as Playwright incoming route
  participant B as Browser state and renderer
  participant A as Pixel and pointer automation
  A->>R: Install route before navigation
  B->>R: Open /ws/radar
  R->>S: Connect upstream
  S-->>R: Snapshot sequence 1
  S-->>R: Active update sequence 2
  Note over R: Enqueue each incoming frame with its own due time
  R-->>B: Deliver snapshot from FIFO head
  B->>B: Paint gray snapshot in animation frame
  R-->>B: Deliver active update in order
  B->>B: Validate and paint active marker
  A->>B: Sample pixels on a fresh animation frame
  B-->>A: Return centroid, paint metadata, and validation time
  A->>B: Hover, drag +15 CSS px, confirm
  B-->>A: Return trusted event timestamps and offsets
```

## Concurrency and failure boundaries

- The service synchronizes lookup, snapshot, tick, manual update, and reset on one monitor. It validates the complete candidate before replacing one state. A snapshot copies the six entries in roster order and returns an immutable list of immutable records. Reset replaces the entire roster together with its tick cursor, elapsed time and initial revision.
- In Phase 3, capture the snapshot and subscribe for updates as one ordered operation so the first delta follows the snapshot. Use one ordered sender per socket and bound pending output. Close slow sessions on overflow so they can reconnect for a snapshot. Perform network I/O outside the simulation lock.
- Install `Page.routeWebSocket` before navigation. Call `connectToServer`, register `onMessage` on the server-side route, and enqueue incoming frames for later page-bound sends. The default profile applies from the first frame on each connection. Keep the base delay and cap configurable, with defaults of 1 s and 8 s. Clamp before adding large values so the Fibonacci counter cannot overflow.
- Keep all Playwright API calls on the browser owner thread. Route callbacks copy frames and return quickly. A scheduled executor may signal that the next deadline has elapsed, but it cannot call Playwright. The owner pumps events through a bounded Playwright condition wait, then drains due frames in order. Recheck the monotonic deadline on wake, preserve receipt order when deadlines coincide or decrease, and record actual forwarding time. Cap the test FIFO at 64 frames per connection and fail explicitly on overflow. Cancel pending signals and invalidate old callbacks on teardown or reconnection. [Playwright Java WebSocketRoute](https://playwright.dev/java/docs/api/class-websocketroute) · [Playwright Java Page API](https://playwright.dev/java/docs/api/class-page)
- Validate before committing browser state. A malformed payload produces a structured rejection and preserves the last good position, altitude and accepted metadata. Protocol errors resubscribe with a new snapshot. Suppress event callbacks from retired sockets, log errors and keep gray, stale or invalid visuals explicit.
- A single animation loop reads an immutable view snapshot per paint. The application tracks the state version actually painted. Browser diagnostics can supply that version and geometry; the automation still derives the aircraft location and its visible state from pixels.

## Simulation configuration, movement and time

Bind settings under `aeroradar.simulation` through Spring Boot configuration properties. The service also accepts the settings and a `Clock` directly for tests.

| Setting | Default | Validation and effect |
| --- | --- | --- |
| `width` | 960 | Integer greater than 24. Defines the right edge before the 12-unit inset. |
| `height` | 640 | Integer greater than 24. Defines the bottom edge before the 12-unit inset. |
| `tick-duration` | `250ms` | Positive duration in whole milliseconds. Sets the logical time and movement of one explicit tick. |
| `movement-scale` | `0.04` | Finite positive logical units per knot-second. The maximum movement at 700 kt must be strictly shorter than either inset axis span. |
| `initial-loading-duration` | `250ms` | Nonnegative duration in whole milliseconds. Each aircraft switches from `LOADING` to `ACTIVE` on its first update at or after this logical age. |

The default bounds are X 12–948 and Y 12–628. X increases rightward and Y increases downward. Resized configurations scale fixture positions in proportion to the usable span. Heading increases clockwise from north, with east at 90°. Let `θ` be the heading in radians and `d = speedKt × tickSeconds × movementScale`. The next coordinates add `d × sin(θ)` to X and subtract `d × cos(θ)` from Y. AR-01 at `(120, 120)` heading east at 440 kt travels `440 × 0.25 × 0.04 = 4.4` logical units to `(124.4, 120)` on the first tick.

When a step reaches an inset wall, reflect the overshoot and flip the matching direction component. A corner reflects both components. The configuration limit ensures at most one reflection per axis in one step. Zero speed preserves the current position and heading.

Each call to `advanceTick()` advances global logical time by one configured tick and visits the next roster entry. At default cadence each aircraft moves once every six calls, with the distance of one 250 ms step per visit. Manual updates consume an internal revision without moving the cursor or advancing logical time. Every initial record starts at revision 1, and each committed update increments the global revision once. Reset restarts the revision and logical time.

The injected clock provides production timestamps, truncated to whole milliseconds. The service retains the prior timestamp when the clock moves backward within a run. Equal timestamps are ordered by revision. A reset samples a new initial clock value, so repeating a run with the same settings and clock inputs reproduces the same records. Spring supplies `Clock.systemUTC()`. Continuous scheduling is a Phase 3 responsibility.

## Pixel and mouse automation

1. Wait for a fresh `requestAnimationFrame` after a relevant paint and sample `getImageData()` from the backing buffer. Classify opaque pixels within 12 per RGB channel of a marker color in the [data contract](DATA_CONTRACT.md). Use a dark background `#101821`, a grid of `#283848` and light labels `#D8E3EF` so they fall outside the marker ranges. Group adjacent pixels, filter by expected marker area at the current scale, and calculate component centroids. Use isolated fixture positions or associate groups across frames for target identity.
2. Convert a backing-buffer centroid to viewport CSS pixels using the contemporaneous canvas content rectangle. For a borderless canvas with no rotation or skew, use `left + pixelX / canvas.width * rect.width` and `top + pixelY / canvas.height * rect.height`. Keep border and padding on the wrapper. Invalidate the sample if scrolling, layout, or scaling changes before action. The canvas element reference supplies its geometry and pixels. Aircraft detection uses the sampled color components.
3. Record `performance.now()` immediately after pixel validation in the browser and correlate it to an attempt ID. Keep the annotation anchored to its aircraft and record its drag offset independently of aircraft motion. Move the mouse to the detected point, verify hover, drag the revealed handle rightward by 15 viewport CSS pixels, and release. Use a distinct confirmation target on the annotation and verify that pointer release during a drag does not confirm it.
4. If the action finishes early, use a browser-clock deadline or frame signal before issuing the separate click. Record the trusted click handler's `performance.now()` against the same attempt ID and verify **30 ≤ click − validation ≤ 100 ms**. Capture move, down, up, and click events with coordinates for diagnosis. A late or missing click is a failure even when the drag itself succeeded. Do not reset the origin during an attempt.

## Circuit breaker

The breaker belongs to the automation controller. Each operation records the failure reason and restores pointer safety before retry. Start with the proposed limits below, using injectable clocks and thresholds for unit tests.

| State | Conditions and behavior |
| --- | --- |
| CLOSED | Permit interactions. Reset the consecutive-failure count on success. Two consecutive recoverable failures open the breaker. A first failure can get one retry from freshly sampled pixels. |
| OPEN | Reject interaction attempts. Release any held button, clear the old attempt and arm a 250 ms cooldown. After cooldown, wait for a newer compatible painted frame than the failed attempt before admitting a probe. Bound the fresh-frame wait and report exhaustion. |
| HALF_OPEN | Admit one probe. Recompute centroid, canvas rectangle, scale and annotation grid offsets. Success closes the breaker and resets counters. Failure reopens it. |

Stale frames, coordinate deviations, repaint delays, aircraft movement, pixel failures and timing failures all use the same transition policy. Before committing a gesture, compare the latest paint metadata and pointer target to the validated sample. If the paint has advanced, check the target pixels again. A repaint alone is safe when the target is still active, the geometry is unchanged, and the centroid has moved at most 1 CSS pixel, the proposed tolerance. The extra check does not reset the timing origin. Use a bounded fresh-paint wait, initially 250 ms, and discard samples when the geometry changes. If a move interrupts the gesture, release the button in a `finally` path and ignore drag-release clicks. Default to at most three gesture attempts per interaction, including probes. A fresh attempt gets its own validation timestamp. If pointer release cannot be verified, close the browser context and fail the attempt.

## Directory structure

The application, backend packages, and their tests use the existing root package. Paths marked planned describe later phases.

```text
src/
  main/
    java/com/aeroradar/AeroRadar/
      AeroRadarApplication.java
      config/          SimulationConfiguration and SimulationProperties
      model/           AircraftState, AircraftStatus, AircraftUpdate and AircraftFixture
      simulation/      AircraftSimulationService and AircraftMovementCalculator
      validation/      AircraftStateValidator
      exception/       AircraftValidationException
      websocket/      (planned)
    resources/
      application.yaml
      static/         (planned)
        index.html
        css/radar.css
        js/radar.js
        js/websocket.js
        js/state.js
  test/
    java/com/aeroradar/AeroRadar/
      AeroRadarApplicationTests.java
      PlaywrightSmokeTest.java
      config/
      model/
      simulation/
      validation/
      automation/     (planned)
        browser/
        websocket/
        pixel/
        interaction/
        resilience/
        mutation/
        util/
      integration/    (planned)
```
