# AeroRadar WebSocket data contract

## Transport and deterministic fixture

The planned same-origin endpoint is `/ws/radar` on loopback, using standard WebSocket and one UTF-8 JSON object per text message. The server sends one atomic snapshot on connection, then complete single-aircraft updates. The client can reconnect for a fresh snapshot. A connection has no application-level write commands.

Use a 960 × 640 logical radar with marker centers clamped to a 12-unit inset. Start a deterministic clock and six fictional aircraft per simulation run. Each 250 ms tick advances one aircraft in fixed roster order, so each aircraft updates every 1.5 s. Flight paths are fixed functions of seed and tick with deterministic turns at the inset. Displayed speed and heading are synthetic state. Movement can use scenario-defined logical deltas because the canvas has no geographic scale.

| Aircraft ID | Callsign | Start (x, y) | Altitude (ft) | Heading (°) | Speed (kt) |
| --- | --- | --- | --- | --- | --- |
| AR-01 | AERO01 | (120, 120) | 35000 | 90 | 440 |
| AR-02 | AERO02 | (360, 120) | 33000 | 135 | 420 |
| AR-03 | AERO03 | (640, 120) | 31000 | 180 | 410 |
| AR-04 | AERO04 | (180, 420) | 29000 | 225 | 400 |
| AR-05 | AERO05 | (440, 420) | 27000 | 270 | 380 |
| AR-06 | AERO06 | (760, 420) | 25000 | 315 | 360 |

New connections paint a gray snapshot for at least one rendered frame before showing active updates. The server supplies `LOADING` and then `ACTIVE` for each aircraft in the connection. If updates arrive in a burst, the renderer presents the loading snapshot before painting accepted active updates.

## Field definitions

| Field | Type and valid range | Purpose and validation |
| --- | --- | --- |
| `aircraftId` | JSON string and Java `String`, `AR-01` through `AR-06` | Stable roster identity. The snapshot must contain each ID exactly once. Updates reference an existing ID. |
| `callsign` | JSON string and Java `String`, fixed `AERO01` through `AERO06` | Display label. Must match the roster entry and remain stable. |
| `x` | Finite JSON number and Java `double`, 12–948 inclusive | Horizontal logical coordinate increasing rightward. Reject strings, missing values and non-finite results. |
| `y` | Finite JSON number and Java `double`, 12–628 inclusive | Vertical logical coordinate increasing downward. Apply the same type and finite checks as for `x`. |
| `altitude` | Canonical JSON decimal string, parsed as Java `int`, 0–60000 ft inclusive | Require a full string match against `0\|[1-9][0-9]{0,4}` (the vertical bar denotes alternation), then range-check. |
| `heading` | Integral JSON number and Java `int`, 0–359° | Require an integer-valued number in range, increasing clockwise from north. |
| `speed` | Integral JSON number and Java `int`, 0–700 kt | Require an integer-valued number in range. |
| `status` | Wire string and Java enum, `LOADING` or `ACTIVE` | Require exact enum tokens. A client-local visual state can project stale or invalid data onto the last good position. |
| `sequenceNumber` | JSON integer and Java `long`, 1–9007199254740991 | Contiguous per connection. Each aircraft inherits the sequence from the envelope of its last accepted update or snapshot. |
| `timestamp` | UTC ISO-8601 instant with millisecond precision, Java `Instant` | Authoritative frame production time. Each aircraft inherits the envelope time. Timestamps are nondecreasing within a connection. |

Validate envelope and payload types before parsing or coercing field values. Reject missing values, `null`, fractional altitude, exponent notation, signed forms, whitespace and leading zeros. Reject an altitude sent as a JSON number. A decimal string within the range is converted only after validation. An update replaces accepted state atomically. An invalid field cannot partially change coordinates, altitude, status or accepted metadata. An invalid snapshot is rejected in full.

## JSON examples

### Initial snapshot

The examples use one illustrative stream ID. `streamId` is an opaque UUID generated for each connection. `type` is one of `SNAPSHOT`, `AIRCRAFT_UPDATE` or `VALIDATION_ERROR`.

```json
{
  "type": "SNAPSHOT",
  "streamId": "fd93a9a2-1d19-4a70-945f-8dae351fa315",
  "sequenceNumber": 1,
  "timestamp": "2026-01-01T00:00:00.000Z",
  "payload": {
    "aircraft": [
      {"aircraftId":"AR-01","callsign":"AERO01","x":120,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"LOADING"},
      {"aircraftId":"AR-02","callsign":"AERO02","x":360,"y":120,"altitude":"33000","heading":135,"speed":420,"status":"LOADING"},
      {"aircraftId":"AR-03","callsign":"AERO03","x":640,"y":120,"altitude":"31000","heading":180,"speed":410,"status":"LOADING"},
      {"aircraftId":"AR-04","callsign":"AERO04","x":180,"y":420,"altitude":"29000","heading":225,"speed":400,"status":"LOADING"},
      {"aircraftId":"AR-05","callsign":"AERO05","x":440,"y":420,"altitude":"27000","heading":270,"speed":380,"status":"LOADING"},
      {"aircraftId":"AR-06","callsign":"AERO06","x":760,"y":420,"altitude":"25000","heading":315,"speed":360,"status":"LOADING"}
    ]
  }
}
```

### Loading-to-active transition

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":2,"timestamp":"2026-01-01T00:00:00.250Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":124,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Normal position update

Sequences 3–7 update the other five aircraft in roster order.

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":8,"timestamp":"2026-01-01T00:00:01.750Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":128,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Stale update

A delayed copy of sequence 2 after sequence 8 leaves the accepted position at `(128, 120)`.

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":2,"timestamp":"2026-01-01T00:00:00.250Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":124,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Invalid mathematical state

After valid sequences 9–13, Playwright changes the altitude in sequence 14. A separate test substitutes `"1e+7"` in the same payload.

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":14,"timestamp":"2026-01-01T00:00:03.250Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":132,"y":120,"altitude":"35000.75","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Structured validation error

The browser emits this diagnostic locally for the rejected frame. Its sequence and timestamp identify the rejected envelope. The server can send the same error shape as a sequenced `VALIDATION_ERROR` frame for an invalid generated candidate, using the error envelope's own sequence and timestamp. The browser records that diagnostic without applying any aircraft state.

```json
{"type":"VALIDATION_ERROR","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":14,"timestamp":"2026-01-01T00:00:03.250Z","payload":{"code":"INVALID_ALTITUDE_FORMAT","aircraftId":"AR-01","field":"altitude","receivedValue":"35000.75","lastAcceptedSequenceNumber":8}}
```

Malformed frames whose identity cannot be read produce local diagnostics with unknown correlation fields set to `null` and trigger a reconnect. An out-of-range canonical altitude can use `ALTITUDE_OUT_OF_RANGE`. Keep diagnostic values bounded and treat them as text.

## Ordering, timestamps and visual states

1. Accept a valid snapshot with sequence 1 for a new connection. Reset stream ordering and local freshness only after validation, and discard callbacks from a retired connection.
2. Discard duplicates and older sequences. A gap or decreasing timestamp is a protocol error and triggers reconnection. Keep the last accepted state until the replacement snapshot validates.
3. Consume the expected envelope sequence after validating its identity, type, sequence and timestamp. A rejected aircraft payload leaves its own accepted sequence and state unchanged. A following valid frame can apply without a false gap. An invalid envelope triggers recovery instead.
4. The server timestamp records production time. Use browser `performance.now()` for elapsed receipt, paint and pointer measurements. Use monotonic Java time for interception scheduling. Cross-process wall clock deltas are diagnostic only.
5. Use gray `#9CA3AF` for loading, green `#37E58A` for active, yellow `#F5CF45` after 12 s without an accepted update to that aircraft, and red `#FB5C66` for a rejected aircraft update. The stale timeout is a proposed default, above the delay cap plus normal simulation cadence. A disconnected stream can be marked stale immediately. A valid update clears stale or invalid status. When both apply, show red until valid state returns or a replacement snapshot commits.

Each intercepted incoming frame receives a due time based on monotonic receipt time and its assigned delay. Drain eligible frames from the head of a per-connection FIFO, preserving arrival order on ties or unequal schedules. Held frames retain their original due times. Record actual forwarding time separately from the configured delay.
