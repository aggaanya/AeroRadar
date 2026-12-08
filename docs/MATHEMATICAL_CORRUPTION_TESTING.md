# Mathematical state corruption testing

A test-only mutation policy selects an actual server update by stream, sequence and aircraft. It replaces only `payload.aircraft.altitude` before the route sends the frame to Chromium. Other frames retain their original bytes. An optional Fibonacci delay still applies to the selected frame. The fixture verifies the browser received the changed wire text and restores the original field in a parsed copy to prove the rest of the message matches.

## Actual sequence-8 frames

Original:

```json
{"type":"AIRCRAFT_UPDATE","streamId":"32a6db00-0960-4d33-be19-8f5e09db8bf5","sequenceNumber":8,"timestamp":"2026-12-08T09:28:09.530Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":128.8,"y":120.0,"altitude":"35000","heading":90,"speed":440,"status":"ACTIVE"}}}
```

Delivered through the Playwright route:

```json
{"type":"AIRCRAFT_UPDATE","streamId":"32a6db00-0960-4d33-be19-8f5e09db8bf5","sequenceNumber":8,"timestamp":"2026-12-08T09:28:09.530Z","payload":{"aircraft":{"aircraftId":"AR-01","callsign":"AERO01","x":128.8,"y":120.0,"altitude":"35000.75","heading":90,"speed":440,"status":"ACTIVE"}}}
```

## Validation and state preservation

| Scenario | Mutation | Browser outcome | Accepted sequence after error | Accepted sequence after recovery |
| --- | --- | --- | ---: | ---: |
| Fractional, with Fibonacci delays | `"35000.75"` | `INVALID_ALTITUDE_FORMAT` | 2 | 14 |
| Scientific notation | `"1e+7"` | `INVALID_ALTITUDE_FORMAT` | 2 | 14 |
| Leading zero | `"035000"` | `INVALID_ALTITUDE_FORMAT` | 2 | 14 |

The real diagnostic was `aircraft-state-rejected` with action `UPDATE_REJECTED`, field `altitude`, ID `AR-01`, transport sequence 8 and last accepted sequence 2. The transport advances to 8, the marker changes to error red, and the accepted track retains the same callsign, altitude, speed, heading, X/Y coordinates, accepted revision and timestamp. In the captured fractional case, X remained 124.4 rather than the 128.8 in the rejected payload. The accepted altitude remained 35,000 ft and speed 440 kt. Valid sequence 14 advanced X to 133.2 and restored green status. The other five aircraft remained active at the rejection, and recorded page exceptions were empty.

Additional unit cases preserve the envelope while substituting overflow-length, negative, NaN, Infinity, numeric JSON, null and empty-string altitude. The pass-through cases reconnect and prove the mutation stays scoped to the original stream. The delayed case verifies at least eight seconds elapsed for the mutated dispatch.

[Chromium evidence of the structured rejection](evidence/mathematical-rejection.png)
