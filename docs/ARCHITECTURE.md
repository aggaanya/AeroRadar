# AeroRadar architecture

## Components and data flow

The local Spring Boot process owns the deterministic simulation and serves static assets. The browser receives snapshots and updates over a same-origin standard WebSocket. The test harness sits on the incoming route and observes the canvas and pointer events. Implementation is planned for Phases 2–11.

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
| Backend | Model the immutable aircraft state and stream envelope. Apply bounded seeded movement in the simulation service. Validate a whole candidate before publishing. The scheduler advances one aircraft per tick. WebSocket configuration registers `/ws/radar` and limits the simulation to the local origin. The handler assigns per-session metadata, serializes JSON and manages clients. |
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

- The simulation scheduler is a single writer and publishes immutable state. Capture snapshots and subscribe for updates as one ordered operation so the first delta follows the snapshot. Use one ordered sender per socket and bound pending output. Close a slow session on overflow so it can reconnect for a snapshot. Network I/O must not hold the simulation lock.
- Install `Page.routeWebSocket` before navigation. Call `connectToServer`, register `onMessage` on the server-side route, and enqueue incoming frames for later page-bound sends. The default profile applies from the first frame on each connection. Keep the base delay and cap configurable, with defaults of 1 s and 8 s. Clamp before adding large values so the Fibonacci counter cannot overflow.
- Keep all Playwright API calls on the browser owner thread. Route callbacks copy frames and return quickly. A scheduled executor may signal that the next deadline has elapsed, but it cannot call Playwright. The owner pumps events through a bounded Playwright condition wait, then drains due frames in order. Recheck the monotonic deadline on wake, preserve receipt order when deadlines coincide or decrease, and record actual forwarding time. Cap the test FIFO at 64 frames per connection and fail explicitly on overflow. Cancel pending signals and invalidate old callbacks on teardown or reconnection. [Playwright Java WebSocketRoute](https://playwright.dev/java/docs/api/class-websocketroute) · [Playwright Java Page API](https://playwright.dev/java/docs/api/class-page)
- Validate before committing browser state. A malformed payload produces a structured rejection and preserves the last good position, altitude and accepted metadata. Protocol errors resubscribe with a new snapshot. Suppress event callbacks from retired sockets, log errors and keep gray, stale or invalid visuals explicit.
- A single animation loop reads an immutable view snapshot per paint. The application tracks the state version actually painted. Browser diagnostics can supply that version and geometry; the automation still derives the aircraft location and its visible state from pixels.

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

## Proposed directory structure

Retain the existing application and smoke tests in `com.aeroradar.AeroRadar`. Add the following paths when their implementation phase begins.

```text
src/
  main/
    java/com/aeroradar/AeroRadar/
      AeroRadarApplication.java
      config/
      model/
      simulation/
      websocket/
      validation/
      exception/
    resources/
      application.yaml
      static/
        index.html
        css/radar.css
        js/radar.js
        js/websocket.js
        js/state.js
  test/
    java/com/aeroradar/AeroRadar/
      AeroRadarApplicationTests.java
      PlaywrightSmokeTest.java
      automation/
        browser/
        websocket/
        pixel/
        interaction/
        resilience/
        mutation/
        util/
      integration/
```
