const TYPES = new Set(["SNAPSHOT", "AIRCRAFT_UPDATE", "VALIDATION_ERROR"]);
const UUID = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i;
const ISO_MILLIS = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/;
const ALTITUDE = /^(?:0|[1-9][0-9]*)(?![\s\S])/;

const record = value => value !== null && typeof value === "object" && !Array.isArray(value);
export const isSequence = value => Number.isSafeInteger(value) && value > 0;

export function diagnosticValue(value) {
    if (typeof value === "string") return value.slice(0, 128);
    return Number.isFinite(value) || typeof value === "boolean" ? value : null;
}

export class ValidationError extends Error {
    constructor(code, field, value, aircraftId = null) {
        super(code);
        this.code = code;
        this.field = field;
        this.receivedValue = diagnosticValue(value);
        this.aircraftId = aircraftId;
    }
}

export function validateEnvelope(raw) {
    if (typeof raw !== "string") {
        throw new ValidationError("INVALID_ENVELOPE", "frame", raw);
    }
    let message;
    try {
        message = JSON.parse(raw);
    } catch {
        throw new ValidationError("INVALID_JSON", "frame", null);
    }
    if (!record(message)) throw new ValidationError("INVALID_ENVELOPE", "frame", null);
    if (!TYPES.has(message.type)) throw new ValidationError("INVALID_TYPE", "type", message.type);
    if (typeof message.streamId !== "string" || message.streamId.length !== 36 || !UUID.test(message.streamId)) {
        throw new ValidationError("INVALID_STREAM_ID", "streamId", message.streamId);
    }
    if (!isSequence(message.sequenceNumber)) {
        throw new ValidationError("INVALID_SEQUENCE_NUMBER", "sequenceNumber", message.sequenceNumber);
    }
    const time = typeof message.timestamp === "string" ? Date.parse(message.timestamp) : NaN;
    if (!Number.isFinite(time) || !ISO_MILLIS.test(message.timestamp)
            || new Date(time).toISOString() !== message.timestamp) {
        throw new ValidationError("INVALID_TIMESTAMP", "timestamp", message.timestamp);
    }
    return message;
}

export class MessageValidator {
    #config;
    #roster;

    constructor(config) {
        this.#config = config;
        this.#roster = new Map(config.roster.map(({aircraftId, callsign}) => [aircraftId, callsign]));
    }

    knownId(value) {
        return this.#roster.has(value) ? value : null;
    }

    snapshot(payload) {
        const aircraft = payload?.aircraft;
        if (!Array.isArray(aircraft) || aircraft.length !== this.#roster.size) {
            throw new ValidationError("INVALID_SNAPSHOT", "aircraft", null);
        }
        const validated = aircraft.map(state => this.aircraft(state, true));
        if (new Set(validated.map(state => state.aircraftId)).size !== this.#roster.size) {
            throw new ValidationError("DUPLICATE_AIRCRAFT", "aircraftId", null);
        }
        return validated;
    }

    aircraft(state, loadingOnly = false) {
        if (!record(state)) throw new ValidationError("INVALID_STATE", "aircraft", null);
        const {aircraftId, callsign, x, y, altitude, heading, speed, status} = state;
        const config = this.#config;
        if (!this.knownId(aircraftId)) {
            throw new ValidationError("INVALID_AIRCRAFT_ID", "aircraftId", aircraftId);
        }
        if (this.#roster.get(aircraftId) !== callsign) {
            throw new ValidationError("INVALID_CALLSIGN", "callsign", callsign, aircraftId);
        }
        for (const [field, value, edge] of [["x", x, config.width], ["y", y, config.height]]) {
            if (!Number.isFinite(value) || value < config.inset || value > edge - config.inset) {
                throw new ValidationError("INVALID_COORDINATE", field, value, aircraftId);
            }
        }
        if (typeof altitude !== "string" || altitude.length > String(config.maxAltitude).length
                || !ALTITUDE.test(altitude)) {
            throw new ValidationError("INVALID_ALTITUDE_FORMAT", "altitude", altitude, aircraftId);
        }
        if (Number(altitude) > config.maxAltitude) {
            throw new ValidationError("ALTITUDE_OUT_OF_RANGE", "altitude", altitude, aircraftId);
        }
        if (!Number.isInteger(heading) || heading < 0 || heading > config.maxHeading) {
            throw new ValidationError("INVALID_HEADING", "heading", heading, aircraftId);
        }
        if (!Number.isInteger(speed) || speed < 0 || speed > config.maxSpeed) {
            throw new ValidationError("INVALID_SPEED", "speed", speed, aircraftId);
        }
        if (status !== "LOADING" && (loadingOnly || status !== "ACTIVE")) {
            throw new ValidationError("INVALID_STATUS", "status", status, aircraftId);
        }
        return Object.freeze({aircraftId, callsign, x, y, altitude, heading, speed, status});
    }

    diagnostic(payload) {
        if (!record(payload) || typeof payload.code !== "string" || !/^[A-Z][A-Z_0-9]{0,79}$/.test(payload.code)
                || typeof payload.field !== "string" || payload.field.length > 80
                || (payload.aircraftId !== null && !this.knownId(payload.aircraftId))
                || (payload.lastAcceptedSequenceNumber !== null && !isSequence(payload.lastAcceptedSequenceNumber))
                || !Object.hasOwn(payload, "receivedValue")
                || (payload.receivedValue !== null && diagnosticValue(payload.receivedValue) === null)) {
            throw new ValidationError("INVALID_ERROR_PAYLOAD", "payload", null);
        }
        return {
            code: payload.code, field: payload.field, aircraftId: payload.aircraftId,
            receivedValue: diagnosticValue(payload.receivedValue),
            lastAcceptedSequenceNumber: payload.lastAcceptedSequenceNumber
        };
    }
}
