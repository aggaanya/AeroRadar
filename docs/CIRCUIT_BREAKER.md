# Circuit breaker and coordinate recovery

A configurable consecutive-failure threshold governs normal attempts. The deterministic browser fixtures use a threshold of one to test a single fault. Each open episode permits at most two probes in those fixtures. Every probe requires a newer paint in the current stream, recalculated backing-store and grid geometry, and an unambiguous green core. A pixel-derived logical coordinate delimits the search, and the new bitmap determines the interaction center.

```mermaid
stateDiagram-v2
    [*] --> CLOSED
    CLOSED --> OPEN: Failure threshold or terminal fault
    OPEN --> HALF_OPEN: New valid paint and budget
    HALF_OPEN --> CLOSED: Timed tracking succeeds
    HALF_OPEN --> OPEN: Probe fails
```

```mermaid
flowchart TD
    A["Retire failed candidate and finish pointer gesture"] --> B["Wait for newer paint"]
    B --> C{"Same stream and unique green core?"}
    C -->|Yes| D["Recalculate viewport center and permit one probe"]
    C -->|Timeout or retired stream| E["Report terminal outcome"]
    D -->|Confirmed| F["Return to normal attempts"]
    D -->|Failure| B
```

An obsolete stream, closed page or failed input cleanup is terminal for the current candidate. Geometry changes, stale detections, missing active pixels, movement, and missed timing can trigger recovery. A timed-out sample or exhausted probe budget produces an explicit terminal result. The driver retains old and new samples for diagnostics. A separate real route test verifies delayed-queue overflow, cancellation and reconnect, and the breaker unit test verifies an overflow signal can open the breaker.

## Chromium outcomes

- Resize and scroll caused `OUTDATED_GEOMETRY`. The recorded viewport center moved from (164.83, 407.18) to (149.44, 357.28), and the grid scale changed from 1.0604 to 0.9354. One probe confirmed AR-01 in 48.9 ms browser time. The recovery call took 72.2 ms Java monotonic time.
- A real aircraft update during the held gesture produced `TARGET_MOVED` and withheld the separate click. A newer paint gave x=169.56 CSS pixels. The probe confirmed in 71.4 ms, and the recovery call took 105.0 ms.
- A withheld repaint returned `FRESH_PAINT_REQUIRED`. Reconnection rejected the old stream's sample with `STALE_STREAM`. An interrupted real press released pointer capture and preserved the original annotation offset without confirmation.
- All seven focused breaker tests and all 114 clean-suite tests passed.

[Chromium screenshot after successful resize recovery](evidence/tracking-recovery.png)
