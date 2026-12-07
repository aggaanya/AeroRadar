# Playwright WebSocket interception

Phase 5 instruments the local AeroRadar stream in tests. `RadarWebSocketInterceptor` owns a dedicated page and installs its route before dashboard navigation. The match uses the complete loopback WebSocket URL derived from the dashboard URI, including scheme, host, port and exact path `/ws/radar`. Other paths and URLs with query strings fall outside the route.

```mermaid
flowchart LR
    A["Spring Boot /ws/radar"] -->|Actual incoming text frame| B["Playwright server-side route"]
    B --> C["Inspect original text and track sequence"]
    C --> D["Playwright page-side route"]
    D -->|Send original text once| E["Browser WebSocket listener"]
    E --> F["Frontend validation and Canvas rendering"]
    C --> G["Bounded frame and connection history"]
    E -.->|Existing upstream forwarding| A
```

## Routing and ordering

The test installs `Page.routeWebSocket` with a URL predicate. Its callback calls `WebSocketRoute.connectToServer()` and registers `onMessage` on the returned server-side route. Each incoming message is inspected using Jackson, then forwarded through the page-side `send` with the original text. Extraction failures are recorded and the original payload still follows the same forwarding path. The binary fallback passes the original bytes and records that JSON metadata is unavailable. Traffic from the browser uses Playwright's default upstream forwarding, so the backend enforces its existing read-only protocol. [Playwright Java WebSocketRoute](https://playwright.dev/java/docs/api/class-websocketroute)

Frames are processed on the Playwright owner thread in callback order. No executor or delay queue is used. Each connection tracks its own first stream ID and most recent forward-moving sequence. Counters flag stream mismatches, duplicate or outdated sequence observations, and missing sequence values. Diagnostics never use simulation revisions. Integration tests also read the actual browser `message` event data and compare the ordered list with the captured original strings, including their length and frame count.

## Frame metadata and diagnostic limits

| Field | Meaning |
| --- | --- |
| Index and connection ID | Monotonic capture index across the test and a separate ID for the routed connection |
| Stream ID, type, sequence and aircraft ID | Transport fields parsed from the frame when available |
| Original JSON and metadata error | Unchanged text plus a parse or inspection error code when metadata is missing or invalid |
| Interception and forwarding timestamps | `System.nanoTime()` at entry and immediately before dispatch, on the same JVM clock |
| Forwarding status | Send submitted, synchronous send failed, or delivery skipped because the connection was being retired |

The latency range measures the time from callback entry to dispatch submission within Java. Browser receipt is verified separately. It is not a network latency measurement. Frame and lifecycle histories each retain the newest 64 entries by default, with a configurable limit. Cumulative counters retain totals after old records are evicted. A read-only observer can receive completed immutable records for additional test diagnostics. Tests print representative frames and a statistics summary.

## Lifecycle and thread confinement

A reconnect creates a new routed connection with fresh sequence tracking. A browser-initiated close requests upstream closure. A server close retires that route and closes its page-side leg with the observed code. The interceptor closes active routes before disposing its dedicated page. Finished callbacks are replaced by inert handlers until Playwright disposes the route with the page. Tests also close the page and its context directly with active connections.

Install, read diagnostics and close from the same thread that owns the Playwright page. The tests use browser events, locator assertions and bounded condition waits to dispatch Playwright callbacks. [Playwright Java threading model](https://playwright.dev/java/docs/multithreading)

## Test commands

```powershell
mvn "-Dtest=WebSocketInterceptionTest,InterceptedFrameTest" test
mvn clean test
```

The integration fixture disables automatic simulation ticks and uses a random loopback port. Manual test ticks still go through the real server and browser. Tests sample Canvas pixels at known fixture positions to check the loading and active visuals. The final clean suite passed 98 tests, including 90 baseline tests and eight Phase 5 cases.

## Observed pass-through frames

The final clean run on December 7, 2026, captured this snapshot and first update in Chromium. Whitespace below is formatted for display. The test compared the original strings before formatting.

```json
{"type":"SNAPSHOT","streamId":"db6052fb-22a2-43b9-9481-5821591d4ac7","sequenceNumber":1,"timestamp":"2026-12-07T14:22:10.121Z","payload":{"aircraft":[
  {"aircraftId":"AR-01","callsign":"AERO01","x":120.0,"y":120.0,"altitude":"35000","heading":90,"speed":440,"status":"LOADING"},
  {"aircraftId":"AR-02","callsign":"AERO02","x":360.0,"y":120.0,"altitude":"33000","heading":135,"speed":420,"status":"LOADING"},
  {"aircraftId":"AR-03","callsign":"AERO03","x":640.0,"y":120.0,"altitude":"31000","heading":180,"speed":410,"status":"LOADING"},
  {"aircraftId":"AR-04","callsign":"AERO04","x":180.0,"y":420.0,"altitude":"29000","heading":225,"speed":400,"status":"LOADING"},
  {"aircraftId":"AR-05","callsign":"AERO05","x":440.0,"y":420.0,"altitude":"27000","heading":270,"speed":380,"status":"LOADING"},
  {"aircraftId":"AR-06","callsign":"AERO06","x":760.0,"y":420.0,"altitude":"25000","heading":315,"speed":360,"status":"LOADING"}
]}}
```

```json
{"type":"AIRCRAFT_UPDATE","streamId":"db6052fb-22a2-43b9-9481-5821591d4ac7","sequenceNumber":2,"timestamp":"2026-12-07T14:22:10.407Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":124.4,"y":120.0,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

Sequences 1–7 comprised one snapshot and six updates. The interceptor captured and submitted all seven frames, and the browser received the seven original strings in that order. Parsing failures, duplicate or outdated sequences, missing sequences, stream mismatches, and forwarding failures were all zero. The observed Java dispatch preparation range was 0.061–0.819 ms in that run. The reconnect case recorded a browser close with code 4001, then a second connection whose new stream restarted at sequence 1.

## Phase 6 boundary

Keep incoming capture and diagnostics on the owner thread. Phase 6 can insert a bounded per-connection FIFO between inspection and dispatch, storing monotonic deadlines and cancelling pending work on retirement. Preserve ordering when configured deadlines differ and retain the original payload through to dispatch. Use the immediate pass-through behavior as the regression reference.
