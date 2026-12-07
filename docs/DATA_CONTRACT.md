# AeroRadar WebSocket data contract

## Transport and deterministic fixture

The same-origin endpoint is `/ws/radar` on loopback. Each standard WebSocket text message carries one UTF-8 JSON object. The server sends one atomic snapshot on connection, then complete single-aircraft updates from the shared scheduler. Clients can reconnect for a fresh snapshot. The endpoint is read-only and closes application writes with code 1008.

The implemented backend defaults to a 960 × 640 logical radar with a 12-unit inset. Each 250 ms tick advances one fictional aircraft in fixed roster order, so a full roster cycle takes 1.5 s at the planned cadence. The fixed roster and simulation settings provide deterministic starting inputs. The engine uses no random seed. Aircraft reflect off the inset boundaries. See the [movement and clock rules](ARCHITECTURE.md#simulation-configuration-movement-and-time).

| Aircraft ID | Callsign | Start (x, y) | Altitude (ft) | Heading (°) | Speed (kt) |
| --- | --- | --- | --- | --- | --- |
| AR-01 | AERO01 | (120, 120) | 35000 | 90 | 440 |
| AR-02 | AERO02 | (360, 120) | 33000 | 135 | 420 |
| AR-03 | AERO03 | (640, 120) | 31000 | 180 | 410 |
| AR-04 | AERO04 | (180, 420) | 29000 | 225 | 400 |
| AR-05 | AERO05 | (440, 420) | 27000 | 270 | 380 |
| AR-06 | AERO06 | (760, 420) | 25000 | 315 | 360 |

The backend initializes every aircraft to `LOADING`. With the default 250 ms loading duration, the first aircraft becomes `ACTIVE` on tick 1. Each remaining aircraft changes on its own turn. The connection snapshot contains the latest accepted position, altitude, heading and speed for all six aircraft and presents them as `LOADING` for the new client. Later updates carry the authoritative status. The browser draws the gray snapshot before it releases queued updates.

## Field definitions

| Field | Type and valid range | Purpose and validation |
| --- | --- | --- |
| `aircraftId` | JSON string and Java `String`, `AR-01` through `AR-06` | Stable roster identity. The snapshot must contain each ID exactly once. Updates reference an existing ID. |
| `callsign` | JSON string and Java `String`, fixed `AERO01` through `AERO06` | Display label. Must match the roster entry and remain stable. |
| `x` | Finite JSON number and Java `double`, 12–948 inclusive by default | Horizontal logical coordinate increasing rightward. The maximum is configured width minus 12. Reject strings, missing values and non-finite results. |
| `y` | Finite JSON number and Java `double`, 12–628 inclusive by default | Vertical logical coordinate increasing downward. The maximum is configured height minus 12. Apply the same type and finite checks as for `x`. |
| `altitude` | Canonical JSON decimal string, parsed as Java `int`, 0–60000 ft inclusive | Require a full string match against `0\|[1-9][0-9]{0,4}` (the vertical bar denotes alternation), then range-check. |
| `heading` | Integral JSON number and Java `int`, 0–359° | Require an integer-valued number in range, increasing clockwise from north. |
| `speed` | Integral JSON number and Java `int`, 0–700 kt | Require an integer-valued number in range. |
| `status` | Wire string and Java enum, `LOADING` or `ACTIVE` | The enum also names `STALE` and `ERROR` for client diagnostics. Authoritative validation rejects both. |
| `sequenceNumber` | JSON integer and Java `long`, 1–9007199254740991 | The backend record holds its last accepted simulation revision. The stream assigns a contiguous sequence per connection. Snapshot sequence is always 1. |
| `timestamp` | UTC ISO-8601 string with exactly three fractional digits | An update uses the committed aircraft state timestamp. A snapshot uses the latest accepted timestamp among its six records. Equal timestamps are allowed. A transmission timestamp is outside the wire contract. |

Validate envelope and payload types before parsing or coercing field values. Reject missing values, `null`, fractional altitude, exponent notation, signed forms, whitespace and leading zeros. Reject an altitude sent as a JSON number. A decimal string within the range is converted only after validation. An update replaces accepted state atomically. An invalid field cannot partially change coordinates, altitude, status or accepted metadata. An invalid snapshot is rejected in full.

### Implemented validation boundary

`AircraftUpdate` carries the raw altitude string. The validator parses it only after a full canonical match, checks the range, and produces an `AircraftState` with integer altitude in feet. `AircraftValidationException` exposes an error code, field, original rejected value, and human-readable message. A rejected manual update consumes no simulation revision.

| Raw altitude | Outcome |
| --- | --- |
| `"0"`, `"35000"`, `"60000"` | Accept and store integer feet. |
| `"35000.75"`, `"1e+7"`, `"-100"`, `"035000"`, `" 35000"`, `""`, `null` | Reject with the existing code `INVALID_ALTITUDE_FORMAT`. |
| `"60001"` | Reject with `ALTITUDE_OUT_OF_RANGE`. |

The wire mapper writes integer feet as a canonical JSON string. The browser checks that the JSON token is a string, verifies the entire decimal representation, then compares its value with the altitude limit. It reads configured bounds, numeric limits and the fixed roster from the read-only `/api/radar/config` endpoint.

## JSON examples

### Initial snapshot

The examples use one illustrative stream ID. `streamId` is an opaque UUID generated for each connection. `type` is one of `SNAPSHOT`, `AIRCRAFT_UPDATE` or `VALIDATION_ERROR`. See the [standalone capture](../README.md#observed-websocket-frames) for actual frames.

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
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":2,"timestamp":"2026-01-01T00:00:00.250Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":124.4,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Normal position update

Sequences 3–7 update the other five aircraft in roster order.

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":8,"timestamp":"2026-01-01T00:00:01.750Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":128.8,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Stale update

A delayed copy of sequence 2 after sequence 8 leaves the accepted position at `(128.8, 120)`.

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":2,"timestamp":"2026-01-01T00:00:00.250Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":124.4,"y":120,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Invalid mathematical state

After valid sequences 9–13, Playwright changes the altitude in sequence 14. A separate test substitutes `"1e+7"` in the same payload.

```json
{"type":"AIRCRAFT_UPDATE","streamId":"fd93a9a2-1d19-4a70-945f-8dae351fa315","sequenceNumber":14,"timestamp":"2026-01-01T00:00:03.250Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":133.2,"y":120,"altitude":"35000.75","heading":90,"speed":440,"status":"ACTIVE"}}}
```

### Structured validation error

The following example illustrates a planned browser diagnostic for a mutated frame. Its sequence and timestamp identify the rejected envelope. For a rejected simulation tick, the server currently sends this same payload shape with its own transport sequence and the latest accepted timestamp. When the validation exception cannot identify an aircraft or a prior transport sequence, those correlation fields are `null`. A server error frame advances only the transport sequence. No simulation revision or aircraft state changes.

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

The server disconnects overloaded clients with code 1013 when it can still send a close frame. A client that reconnects gets a new stream ID and sequence 1 from the current simulation. Pending frames from the retired connection are discarded. The server does not reset or replay the simulation.

The browser counts frames on receipt, including during the snapshot barrier. It reports old frames as ignored and rejects an invalid snapshot atomically. An identified invalid update projects `ERROR` onto the last accepted aircraft record. An unidentified failure is reported in the event log without marking a healthy aircraft. The structured `radar:diagnostic` event includes the code, field, rejected value, attempted sequence and action. See [client freshness and recovery](FRONTEND_GUIDE.md#rendering-and-connection-lifecycle).
