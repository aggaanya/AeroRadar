# Interview guide

## 30-second introduction

AeroRadar streams six fictional aircraft from a Java simulator into a browser Canvas. I wrote browser tests that route the real WebSocket frames, add Fibonacci delays, find moving targets from the painted pixels, and confirm tracking with real mouse input. The tests recover from outdated coordinates and prove that corrupt altitude text cannot silently overwrite accepted aircraft state.

## Two-minute explanation

Spring Boot runs a deterministic simulation and exposes a read-only WebSocket. Registering a session emits a snapshot at sequence 1, and each tick emits a single aircraft update. The browser validates the envelope and the payload separately, paints an actual gray frame, and displays the most recently accepted state. Tracking and annotation offsets are interaction state.

The Playwright route sits between the real server and Chromium only in the automated test. One owner thread pumps Playwright and dispatches frames from per-connection FIFOs. A browser animation-frame observer groups matching pixels, follows a gray-to-green transition, and converts the centroid to viewport coordinates. The browser's own event clock measures a trusted drag and confirmation. A breaker retires bad coordinates and allows bounded probes using newer paints. Finally, the suite replaces altitude text in a selected update and compares the entire accepted track before and after the error. The next valid update restores the normal display.

## Questions and answers

1. **What problem does the project demonstrate?** End-to-end tests can verify real streamed and painted behavior when the application uses a Canvas instead of selectable marker elements.
2. **Why Spring Boot?** It provides lifecycle, configuration, static serving, WebSocket integration and embedded-server tests in one Java application.
3. **Why WebSocket?** An open connection lets the server continuously push ordered updates with low protocol overhead.
4. **Why Canvas?** One raster surface can draw and redraw a radar grid and many moving markers while keeping the dashboard layout independent.
5. **Why Playwright?** It can route the actual WebSocket and drive real Chromium mouse input while Java owns the test harness.
6. **Does this stream actual aircraft?** The six states come from a deterministic fictional roster on loopback.
7. **Why is the snapshot numbered 1?** A new connection owns a fresh transport sequence and starts with a complete reference state.
8. **Why use separate per-session queues?** A slow transport should not block the shared simulator or other clients.
9. **Why manually step tests?** Tests can create controlled message batches while exercising the real production publishing path.
10. **What is the delay sequence?** The snapshot counts first and the sequence is 1, 1, 2, 3, 5, 8 seconds, then 8 seconds for later frames.
11. **Why independent deadlines?** Each deadline is relative to that frame's arrival, so a burst does not accumulate all earlier delays.
12. **Why use monotonic clocks?** Time intervals remain valid if wall-clock time changes. Java and Chromium have different clock origins.
13. **Why confine Playwright to one thread?** The Java client owns its driver and callback processing on the calling thread. Route calls and event pumping stay there.
14. **What does scheduling overshoot measure?** It measures time from the eligible Java deadline to actual Java dispatch. A browser listener separately verifies receipt and bytes.
15. **How is queue capacity chosen?** The standard 250 ms cadence yields about 32 frames across the maximum delay, and 64 leaves burst capacity.
16. **What happens on overflow?** The route records the refused frame explicitly. Pending frames are cancelled when the connection closes.
17. **How are targets detected without DOM markers?** Read Canvas RGBA pixels after a paint, match colors, group adjacent pixels, and calculate core centroids.
18. **How does the detector avoid wrong matches?** It checks shape, rejects ambiguity and requires a disappearing gray core close to a new green core in the same stream.
19. **How do coordinates convert?** Divide backing coordinates by the measured pixel ratios and add the viewport rectangle. Subtract the fitted grid offsets and divide by scale for logical coordinates.
20. **What is revalidated before a click?** The detector checks fresh green pixels, stream identity, geometry and displacement against the confirmed candidate.
21. **How is 30–100 ms measured?** Subtract the browser timestamp of the latest pre-hover validation from the browser timestamp of the trusted confirmation diagnostic.
22. **What does the +15 px drag move?** It changes an annotation offset. The authoritative aircraft position, altitude, speed and heading remain driven by accepted stream updates.
23. **How is release separated from click?** A drag consumes the original pointer gesture. The test then performs a distinct trusted click with its own press and release.
24. **How does the circuit breaker recover?** It opens after configured failures, samples a newer paint, recalculates positions, and gives one half-open probe at a time until success or exhaustion.
25. **How does a stale stream affect an attempt?** The candidate belongs to the old stream and is retired. A new tracking intent needs fresh detection.
26. **What happens after `"1e+7"` arrives as altitude?** The validator emits `INVALID_ALTITUDE_FORMAT`, advances the transport sequence, and preserves the prior accepted aircraft.
27. **How do you detect silent corruption?** Assert the structured event and transport sequence, then compare all visible accepted fields and metadata against the pre-mutation track.
28. **What were the main trade-offs?** Tight timing is sensitive to input and rendering scheduling. Conservative pixel association limits false targets but refuses overlaps. The driver must continue pumping while delayed frames are queued.
29. **What would you improve?** Add benchmarks across more operating systems and DPRs, and evaluate pixel association under denser traffic using fixtures with independently verified truth.
