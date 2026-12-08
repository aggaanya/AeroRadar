# AeroRadar architecture

## Components and data flow

Spring Boot runs the simulation, serves the dashboard at `/`, and streams aircraft over `/ws/radar`. The test automation injects controlled network and input conditions through a dedicated Chromium page.

```mermaid
flowchart LR
  subgraph Server["Spring Boot on loopback"]
    Tick["Single simulation scheduler"] --> Sim["Aircraft model and simulation service"]
    Sim --> Validate["State validation and immutable snapshots"]
    Validate --> Order["Snapshot and tick ordering boundary"]
    Order --> Stream["Bounded per-session FIFO and JSON writer"]
    Config["Loopback WebSocket handler"] --> Order
  end
  subgraph Browser["Browser"]
    Client["Native WebSocket and reconnect"] --> Validation["Envelope and aircraft validation"]
    Validation --> State["Accepted aircraft and client diagnostics"]
    State --> Paint["Snapshot barrier and one animation loop"]
    Paint --> Canvas["Canvas and tracking annotation"]
    Canvas --> Interaction["Local pointer controller"]
    Interaction --> Paint
    State --> Panels["Roster, details and event log"]
  end
  subgraph Tests["Playwright Java test sources"]
    Driver["Chromium fixture and owner thread"] --> Route["Incoming pass-through or Fibonacci route"]
    Driver --> Pixel["Canvas pixel detector"]
    Pixel --> Mouse["Trusted mouse automation"]
    Mouse --> Breaker["Custom circuit breaker"]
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
| Backend | The model, fixture, validator, and simulation service provide immutable aircraft state. One scheduler drives the simulation. The WebSocket handler manages the connection lifecycle, and the session manager orders snapshot registration, ticks and publication. Each connection has its own bounded writer and transport sequence. |
| Frontend | The WebSocket client checks connection generation and reconnects on protocol errors. The state manager validates incoming messages and maintains the last accepted state. The animation frame manager schedules Canvas paints and records paint generation, sequence and geometry. The renderer draws markers and annotations. The interaction handler maintains hover, pointer capture, tracking offset and confirmation evidence. Diagnostics expose errors, readiness and frame metadata. |
| Automation | The Chromium fixture owns Playwright, the browser and test context. A dedicated route owns its page, applies Fibonacci deadlines and the optional altitude mutation, and records bounded diagnostics. The browser sampler extracts painted centroids. Playwright sends trusted input, and the breaker gates fresh recovery probes. |

## WebSocket configuration and lifecycle

The server defaults to `127.0.0.1` on an OS-assigned HTTP port. Set `server.port` to use a chosen port. Connect to `ws://localhost:<port>/ws/radar` or `ws://127.0.0.1:<port>/ws/radar`. The handshake checks that the remote address is loopback and the requested host is one of those aliases. Spring enforces same-origin for clients that send an Origin header. Standard WebSocket clients may omit it. [Spring WebSocket allowed origins](https://docs.spring.io/spring-framework/reference/web/websocket/server.html#websocket-server-allowed-origins)

The single Spring lifecycle scheduler starts at application startup and advances the shared simulation even when there are no clients. A single executor schedules the next tick after the previous tick completes, using the configured tick duration (250 ms by default). It logs a failed tick and keeps scheduling. Set `aeroradar.simulation.scheduling-enabled=false` to disable the automatic task. Deterministic tests invoke `RadarSessionManager.advanceTick()` to exercise the same publish boundary. On shutdown the scheduler stops, sessions are marked going away, and writers clean up.

## Snapshot and update sequence

```mermaid
sequenceDiagram
  participant C as Local WebSocket client
  participant H as Radar WebSocket handler
  participant O as Session manager ordering lock
  participant S as Simulation
  participant W as Per-session FIFO writer
  C->>H: Upgrade /ws/radar
  H->>O: Register session
  O->>S: Capture atomic snapshot
  O->>W: Enqueue SNAPSHOT at sequence 1
  W-->>C: Send snapshot text frame
  O->>S: Advance one tick
  S-->>O: Committed aircraft state
  O->>W: Enqueue AIRCRAFT_UPDATE at sequence 2
  W-->>C: Send update text frame
  Note over O,W: Registration and tick publication share a lock. The writer sends independently.
```

## Dashboard frame sequence

```mermaid
sequenceDiagram
  participant W as WebSocket
  participant S as State store
  participant R as Animation loop
  participant C as Canvas
  W->>S: Validate and commit sequence-1 snapshot
  W->>R: Buffer later frames in bounded FIFO
  R->>C: Draw six gray markers in frame N
  Note over R,C: Keep gray through a separate rendering opportunity
  R->>S: Drain FIFO after frame N+1 in order
  R->>C: Paint latest accepted active positions
```

The browser loads dimensions, marker inset, tick duration, numeric limits and roster from the read-only `/api/radar/config` endpoint. See the [frontend guide](FRONTEND_GUIDE.md) for module boundaries, CSS and backing-store transforms, hit areas and event fields.

## Playwright pass-through route sequence

```mermaid
sequenceDiagram
  participant S as Loopback server
  participant R as Playwright incoming route
  participant B as Browser state and renderer
  participant A as Chromium integration test
  A->>R: Install route before navigation
  B->>R: Open /ws/radar
  R->>S: Connect upstream
  S-->>R: Snapshot sequence 1
  S-->>R: Active update sequence 2
  Note over R: Inspect each incoming frame and record its forwarding time
  R-->>B: Forward the original snapshot text
  B->>B: Paint gray snapshot in animation frame
  R-->>B: Forward the original update text in order
  B->>B: Validate and paint active marker
  A->>B: Read delivered message text and sample known fixture pixels
  B-->>A: Exact message text and actual gray and green colors
```

## Concurrency and failure boundaries

- The service synchronizes lookup, snapshot, tick, manual update, and reset on one monitor. It validates the complete candidate before replacing one state. A snapshot copies the six entries in roster order and returns an immutable list of immutable records. Reset replaces the entire roster together with its tick cursor, elapsed time and initial revision.
- The session manager serializes snapshot capture, snapshot enqueue and registration under the same lock that covers simulation commit and publishing updates. If a tick wins the lock, its result is already in the fresh snapshot. If registration wins, the update is enqueued after the snapshot. Use this boundary for streaming writes. The writers perform network I/O on separate threads, with neither the simulation lock nor the ordering lock held by the writer.
- Each connection has one writer and defaults to a FIFO of 64 pending messages plus one possible in-flight send. The server defaults to 16 writer slots, including writers that are closing. Settings are `aeroradar.websocket.queue-capacity`, `max-sessions`, and `send-timeout` under the same prefix. Tomcat’s blocking send and peer-close wait default to 2 seconds in this app. The writer owns all application sends and socket closes for its connection. [Tomcat WebSocket timeout settings](https://tomcat.apache.org/tomcat-10.1-doc/web-socket-howto.html)
- A full queue retires the connection and clears its pending frames. The writer then closes with code 1013, subject to the in-flight send completing or timing out. If the transport has already failed, the peer can see an abnormal close. Other writers and the scheduler keep running. A normal close or a transport failure also discards pending work. A new connection receives a fresh snapshot and its own sequence. That reset applies to the transport, while global simulation state continues.
- Backpressure here means the server cannot send to a transport fast enough. The Playwright route receives frames promptly and can hold them in its own queue without producing server-side network backpressure.
- Phase 5 installs `Page.routeWebSocket` before navigation, calls `connectToServer`, and registers `onMessage` on the server-side route. Callbacks inspect the original text. Pass-through submits it unchanged in callback order, and the optional delay and mutation policies handle their own timing and payload diagnostics. Diagnostics are bounded and each connection tracks its own sequence. [Interception guide](WEBSOCKET_INTERCEPTION.md)
- Keep Playwright API calls on the browser owner thread. The owner-thread wait pumps Playwright and dispatches eligible FIFO heads. Its delay queue is bounded and cancelled on teardown or reconnection. [Playwright Java threading model](https://playwright.dev/java/docs/multithreading)
- Validate before committing browser state. A malformed payload produces a structured rejection and preserves the last good position, altitude and accepted metadata. Protocol errors resubscribe with a new snapshot. Suppress event callbacks from retired sockets, log errors and keep gray, stale or invalid visuals explicit.
- One animation loop redraws when state, pointer state, dimensions or freshness changes. An actual gray Canvas frame precedes FIFO release on a later frame. The inbound buffer holds at most 64 frames. Overflow closes the old stream and requests a fresh snapshot through the ordinary reconnect policy.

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

The injected clock provides production timestamps, truncated to whole milliseconds. The service retains the prior timestamp when the clock moves backward within a run. Equal timestamps are ordered by revision. A reset samples a new initial clock value, so repeating a run with the same settings and clock inputs reproduces the same records. Spring supplies `Clock.systemUTC()`. The streaming scheduler calls the same explicit tick operation.

## Directory structure

The application, backend packages, and their tests use the existing root package.

```text
src/
  main/
    java/com/aeroradar/AeroRadar/
      AeroRadarApplication.java
      config/          Simulation and WebSocket configuration and properties
      model/           AircraftState, AircraftStatus, AircraftUpdate and AircraftFixture
      simulation/      AircraftSimulationService, AircraftMovementCalculator and SimulationScheduler
      validation/      AircraftStateValidator
      exception/       AircraftValidationException
      websocket/       Radar handler, session manager, writer and message records
      web/             Read-only browser configuration
    resources/
      application.yaml
      static/
        index.html
        css/radar.css
        js/           Application, validation, state, socket, Canvas, interaction and dashboard modules
  test/
    java/com/aeroradar/AeroRadar/
      AeroRadarApplicationTests.java
      PlaywrightSmokeTest.java
      config/
      model/
      simulation/
      validation/
      websocket/
      automation/
        websocket/    Interception, delays and mathematical mutations
        pixel/        Browser pixel detector adapter
        pointer/      Trusted gestures and browser timing
        recovery/     Circuit breaker and probe driver
      integration/    Loopback WebSocket and Chromium dashboard tests
```


## Automation and full assignment workflow

```mermaid
sequenceDiagram
    participant S as Simulator and session FIFO
    participant R as Playwright owner thread
    participant B as Browser WebSocket and state store
    participant C as Canvas draw and pixel observer
    participant M as Mouse controller and breaker
    S->>R: Snapshot and ongoing aircraft updates
    R->>R: Assign independent deadline in connection FIFO
    R->>B: Send eligible frames in FIFO order
    B->>C: Paint gray snapshot before active updates
    C->>M: Read RGBA clusters and map green centroid to viewport
    M->>C: Trusted hover, press, move 15 px, release and separate click
    M->>M: Measure click using browser monotonic clock
    M->>C: Resize fault, require a new paint before probe
    C->>M: Recalculate grid mapping and return fresh green centroid
    M->>C: Retry and confirm
    S->>R: Real altitude update with a valid envelope
    R->>B: Dispatch selected altitude substitution
    B->>C: Structured error and preserved accepted aircraft state
    S->>R: Next valid update for the aircraft
    R->>B: Forward normally
    B->>C: Restore active rendering
```

| Boundary | Design |
| --- | --- |
| Fibonacci scheduling | Each connection starts with index 1. Delay is capped at 8 seconds. The owner thread pumps the route and checks independent Java monotonic deadlines before dispatch. |
| Pixel detection | The last paint is sampled through `requestAnimationFrame` and `getImageData`. Color bands and four-connected components identify cores. The same-stream gray-to-green transition excludes nearby prior green cores and rejects ambiguous matches. |
| Geometry | The sampler maps each backing centroid to CSS pixels from measured Canvas dimensions. It adds the current rectangle origin for viewport coordinates and removes the letterbox offset to recover logical coordinates. |
| Input | The Playwright mouse hovers and clicks. The held Canvas drag uses Chromium input via Playwright with HTML drag-and-drop overhead removed. The native events provide one monotonic timing trace and trusted pointer evidence. |
| Recovery | The custom breaker retires invalid candidates, waits for a new real paint, and allows limited half-open probes before reporting exhaustion. See [the state diagram](CIRCUIT_BREAKER.md). |
| Corruption | The route changes one field on selected actual updates. It preserves envelope identity and the original message in diagnostics. The frontend reports structured rejection, retains the previous entry, and accepts subsequent valid data. |
