# Fibonacci WebSocket delays

A dedicated Playwright page connects to the actual loopback server. The incoming route supports immediate pass-through and Fibonacci delay. The test harness owns both the page and its routes. Each new connection uses a one-based index beginning with the snapshot.

The FIFO calculates each deadline from that frame's Java monotonic arrival time plus the configured delay. The owner thread calls `await(condition, timeout)` to pump Playwright events and submit eligible heads while waiting for the scenario condition. Blocking on another operation pauses dispatch and can increase overshoot. Queue heads are never submitted early. Nothing sleeps, uses wall time, or calls a Playwright route from another thread.

At the default server cadence of one frame per 250 ms, eight seconds accumulate about 32 pending updates plus one snapshot. A default capacity of 64 accommodates this and leaves room for bursts. An overflow records the refused frame with status `OVERFLOW`. Closing the route reports queued frames as `CANCELLED` and releases them without moving them to another connection. Bounded histories retain original JSON, sequence, connection and stream IDs, arrival/deadline/dispatch times and queue depth. Counters retain cancellations, maximum depth and overflows even when older history is evicted.

## Measured Chromium run

`WebSocketInterceptionTest.delaysSevenRealFramesAndPreservesBrowserBytesAndRendering` on 7 December 2026. The browser independently received strings identical to the original intercepted JSON, in order. Actual Canvas samples recorded six gray cores on the snapshot paint and six green cores after all updates. Times below stop at submission by Java. Browser receipt is asserted separately.

| Frame | Configured (ms) | Elapsed to Java dispatch (ms) | Overshoot (ms) | Queue depth at admission |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 1000 | 1000.639 | 0.639 | 1 |
| 2 | 1000 | 1046.832 | 46.832 | 2 |
| 3 | 2000 | 2009.157 | 9.157 | 3 |
| 4 | 3000 | 3010.756 | 10.756 | 4 |
| 5 | 5000 | 5007.534 | 7.534 | 5 |
| 6 | 8000 | 8001.763 | 1.763 | 6 |
| 7 | 8000 | 8001.350 | 1.350 | 7 |

The Phase 6 clean suite passed 103 tests with no failures or skips.
