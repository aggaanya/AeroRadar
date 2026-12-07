# AeroRadar frontend guide

The Spring Boot root page serves the local dashboard and its ES modules. The page obtains its roster and simulation bounds from `GET /api/radar/config`, then opens a same-origin WebSocket at `/ws/radar`. All aircraft and positions come from the fictional backend simulation.

## Modules

| Module | Responsibility |
| --- | --- |
| `app.js`, `config.js` | Bootstrap, public simulation settings, frontend policy, frame lifecycle, loading barrier, and teardown. |
| `websocket-client.js` | Native socket, connection generations, status, and a single reconnect timer. |
| `message-validator.js`, `state-store.js` | Envelope, payload and roster validation, transport sequencing, immutable accepted records, and diagnostic projections. |
| `geometry.js`, `radar-renderer.js` | Isotropic logical coordinates, high-DPI Canvas setup, emitted frames, and hit testing of the current scene. |
| `interaction-controller.js` | Hover, pointer capture, annotation offset, local tracking selection, and cancellation. |
| `dashboard.js`, `diagnostics.js` | Accessible panels, roster, runtime counters, and a bounded event history. |

## Canvas marker contract

| Area | Hex | RGB |
| --- | --- | --- |
| Loading core | `#9CA3AF` | 156, 163, 175 |
| Active core | `#37E58A` | 55, 229, 138 |
| Stale core | `#F5CF45` | 245, 207, 69 |
| Error core | `#FB5C66` | 251, 92, 102 |
| Background | `#101821` | 16, 24, 33 |
| Grid | `#283848` | 40, 56, 72 |
| Range rings | `#304E42` | 48, 78, 66 |

Each marker has a solid filled circle with a 5 CSS-pixel radius. Its outer edge can be antialiased, while its interior is opaque. The heading line spans 6–14 CSS pixels from the center. Hover draws a thin teal ring at a 10 CSS-pixel radius. A confirmed track has a gold `#FFDC78` ring with a 12 CSS-pixel radius and a 3 CSS-pixel stroke. The renderer paints annotations before marker cores, leaving the cores visible. The marker's hit radius is 12 CSS pixels. The callsign and altitude annotation is a separate hit target with a 30 CSS-pixel height and content-based width. Its preferred top-left position is marker position plus `(14, -29)` and the local user offset. The visible label stays inside the Canvas.

## Coordinate conversion

The simulation has logical width `LW` and height `LH`, X rightward and Y downward. Measure the borderless Canvas rectangle `r = canvas.getBoundingClientRect()` in viewport CSS pixels.

- Fit scale `s = min(r.width / LW, r.height / LH)`. Letterbox offsets are `ox = (r.width - LW × s) / 2` and `oy = (r.height - LH × s) / 2`.
- A logical point maps to Canvas CSS point `(ox + x × s, oy + y × s)`. Invert by subtracting each offset and dividing by `s`.
- Backing dimensions are rounded CSS dimensions times device pixel ratio. The renderer transforms CSS drawing coordinates using the actual ratios `canvas.width / r.width` and `canvas.height / r.height`, including rounding.
- A pixel centroid in the backing store maps to a viewport pointer at `(r.left + bx × r.width / canvas.width, r.top + by × r.height / canvas.height)`. Measure a fresh rectangle after resizing or scrolling. Subtract the rectangle's viewport origin to obtain a local pointer position.

The renderer redraws the latest accepted positions without interpolation. Layout changes are observed with `ResizeObserver`. The frame loop also checks for device pixel ratio changes.

## Rendering and connection lifecycle

The browser validates and commits all six snapshot entries together. One managed animation loop draws the gray snapshot in frame N. Frame N+1 provides a separate rendering opportunity before the FIFO drains in order. Updated colors are painted in a subsequent frame. This is a browser frame boundary rather than confirmation from a physical display. Chromium tests sample Canvas backing pixels during actual draws. The pending FIFO holds up to 64 messages and is cleared on a fresh connection if it overflows. A background tab may suspend painting. [HTML rendering algorithm](https://html.spec.whatwg.org/multipage/webappapis.html#update-the-rendering)

Reconnection uses delays of 250 ms, 500 ms, 1 s, 2 s, then up to 4 s for at most eight consecutive retries. A successful snapshot resets the retry budget. One socket generation and one timer prevent obsolete callbacks or duplicate attempts. The last accepted positions remain available until a valid replacement snapshot arrives. The page cancels the timer, rendering callback, resize observer, pointer capture, and socket on `pagehide`. Back-forward cache restoration starts a fresh page.

Freshness is measured from per-aircraft browser receipt time using `performance.now()`. The threshold is the larger of 12 seconds and twice the configured full-roster update interval. The default is well above the normal 1.5-second aircraft cadence and the planned 8-second interception cap. A disconnected view is immediately stale, and a known validation error takes color priority until a valid update or replacement snapshot. The accepted data stays immutable.

## Interaction contract

1. **Hover** over the marker or its annotation to highlight it and inspect its current data. The hover does not replace a confirmed tracking selection.
2. **Drag** from the marker or annotation with the primary pointer. Movement of at least 3 CSS pixels starts a drag. The offset is measured from the down event in viewport CSS pixels. The marker keeps following backend updates while the pointer is captured to its original aircraft. Release commits the annotation offset. Cancellation or lost capture rolls back the in-flight offset, and a replacement snapshot clears prior interaction state.
3. **Confirm** with a separate primary click on the marker or annotation. The pointer-down hit supplies the aircraft ID for a completed click, so a repaint during the gesture can move the aircraft without losing or changing the target. Drag release produces no confirmation. The gold ring and the **Tracking confirmed** badge with the callsign persist when the pointer leaves, when hovering another aircraft, and through normal stream updates. The details can show a hover preview while retaining the confirmed callsign in the badge. The event log records **Tracking confirmed** for the `confirmation-click` diagnostic. The roster provides a keyboard-accessible selection path. All interactions stay in the browser.

## Diagnostics and future automation

The visible event log retains 80 recent records. Each `radar:diagnostic` document event has a type, browser-relative `at` from `performance.now()`, UTC wall time, stream ID, and accepted sequence when known. Pointer events also include aircraft ID, viewport `pointerX` and `pointerY`, annotation offsets, and `trusted`. Rejection records add the code, field, rejected value, consumed sequence and action. The event log inserts diagnostic text via `textContent`.

The document also emits `radar:frame` after an actual Canvas draw with a frame number, stream ID, consumed sequence and snapshot flag. Frame metadata can synchronize a test. Aircraft detection in later phases must sample the Canvas, and the future timing harness must compare its own pixel-validation timestamp to the trusted confirmation event's `at`. This phase provides browser interaction timestamps and verifies application behavior. The 30–100 ms automation check is planned.

Labels are kept within the Canvas and may overlap at small sizes or when aircraft pass close together. The marker cores are drawn above labels. The six-aircraft roster remains available for human inspection.
