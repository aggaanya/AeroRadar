# AeroRadar Q1 requirements

## Overview and problem

AeroRadar is the local testbed for Question 1 of the Frugal Testing AI-Native Software Engineer Intern assignment. It models a browser display whose backing state can arrive late, be rejected, or change while an automation action is in progress. The test suite must establish what was actually painted, act on the observed target, and retain evidence of timing and recovery.

## Scope and acceptance

| ID | Assignment requirement | Acceptance evidence |
| --- | --- | --- |
| Q1-A | Stream simulated aircraft into an HTML5 Canvas radar over standard WebSocket. | The local client displays six fictional aircraft, renders their initial states, and reflects continuous updates from a repeatable simulation. |
| Q1-B | Intercept incoming WebSocket messages with Playwright Java and apply configurable Fibonacci delays asynchronously. | A controlled clock yields 1000, 1000, 2000, 3000, 5000, 8000 and then 8000 ms. Delivery evidence correlates received and forwarded sequences and preserves order during bursts. Browser events continue while frames are queued. |
| Q1-C | Identify aircraft from actual Canvas pixels and detect the gray-to-colored transition. | A fresh animation frame supplies RGBA data. RGB grouping and centroid calculation locate each marker. Tests demonstrate that counts and state come from pixels and that coordinate conversion works under scaling. |
| Q1-D | Hover, drag the tracking annotation 15 px along X, and confirm within 30–100 ms of validating the pixels. | Pointer and annotation evidence shows hover, a +15 CSS-pixel X displacement and unchanged Y, and one trusted confirmation click. Browser-clock evidence measures the inclusive window. Early, late, or missing clicks fail the attempt. |
| Q1-E | Recover from stale frames, coordinate deviations, repaint delays, movement, failed pixel validation and timing violations using a custom circuit breaker. | Injected cases exercise CLOSED, OPEN and HALF_OPEN. Recovery samples a newer paint, recalculates the centroid and offsets, and releases any held button before retrying. Retry exhaustion produces an explicit failure. |
| Q1-F | Mutate mathematical state strings in intercepted messages and catch silent corruption. | Valid altitude `"35000"` is accepted. Fractional `"35000.75"` and exponent `"1e+7"` are rejected at a structured validation boundary, with the previous accepted state preserved. A following valid update succeeds. |

## Non-functional requirements

- Run the simulation and automation on loopback with fictional data. Downloads for tool installation are separate from runtime.
- Use deterministic scenarios, bounded queues and event-driven synchronization. Tests should control clocks and ticks where practical.
- Report frame and attempt identifiers, requested and observed delays, rejection codes, circuit state transitions and actual pointer timing. A recovered attempt retains the record of earlier failures.
- Separate simulation code and browser resources from test-only interception, mutation and resilience code.
- Release WebSocket sessions, browser resources, scheduled work and held mouse buttons on close or failure.

## Assumptions and design decisions

- Positive X means a rightward move in viewport CSS pixels. Device-pixel scaling applies to sampling, while the mouse and drag distance use CSS pixels.
- The timing origin is the in-page timestamp immediately after the qualifying pixel validation. The endpoint is the in-page timestamp recorded by the trusted confirmation click handler. Bounds are inclusive. The assignment brief gives a window but does not specify the clock or browser coordinate space.
- The default delay profile applies per incoming frame, including the snapshot, starting again on reconnection. A delay is a minimum from interception, with FIFO ordering taking priority over a later frame's independent due time.
- The numerical contract, fictional roster, tick interval, palette, stale threshold and breaker policy are proposed design choices. See the [data contract](DATA_CONTRACT.md) and [architecture](ARCHITECTURE.md).

## Out of scope

Q2 authentication and replay testing, Q3 Shadow DOM testing, real aviation data, external APIs, operational air traffic control, databases, Docker, Redis, Kafka and a frontend framework are outside Q1.

Phase 1 covers the design and environment baseline. The [test plan](TEST_CASES.md) distinguishes executable checks from planned acceptance tests.
