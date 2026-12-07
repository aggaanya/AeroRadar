import {MessageValidator, ValidationError, validateEnvelope} from "./message-validator.js";

export class AircraftStore {
    #aircraft = new Map();
    #errors = new Map();
    #validator;
    #synchronized = false;
    #connectedBefore = false;
    #streamId = null;
    #sequence = null;
    #timestamp = null;
    #received = 0;
    #rejected = 0;
    #reconnections = 0;
    #lastUpdateAt = null;

    constructor(config) {
        this.#validator = new MessageValidator(config);
    }

    beginConnection() {
        this.#synchronized = false;
        this.#streamId = null;
        this.#sequence = null;
        this.#timestamp = null;
        this.#lastUpdateAt = null;
    }

    disconnect() {
        this.#synchronized = false;
    }

    noteReceipt() {
        this.#received++;
    }

    rejectQueueOverflow() {
        return this.#reject({code: "LOADING_QUEUE_OVERFLOW", field: "frame"}, null, "RECONNECT");
    }

    apply(raw, receivedAt) {
        let envelope;
        try {
            envelope = validateEnvelope(raw);
        } catch (error) {
            if (!(error instanceof ValidationError)) throw error;
            return this.#reject(error, null, "RECONNECT");
        }
        const {type, streamId, sequenceNumber, timestamp, payload} = envelope;
        if (!this.#synchronized) {
            if (type !== "SNAPSHOT" || sequenceNumber !== 1) {
                return this.#reject({code: "SNAPSHOT_REQUIRED", field: "sequenceNumber"}, envelope, "RECONNECT");
            }
            try {
                const states = this.#validator.snapshot(payload);
                const next = new Map(states.map(state => [state.aircraftId, this.#entry(state, envelope, receivedAt)]));
                this.#aircraft = next;
                this.#errors.clear();
                this.#synchronized = true;
                this.#streamId = streamId;
                this.#sequence = sequenceNumber;
                this.#timestamp = timestamp;
                if (this.#connectedBefore) this.#reconnections++;
                this.#connectedBefore = true;
                return {action: "SNAPSHOT", streamId, sequenceNumber};
            } catch (error) {
                if (!(error instanceof ValidationError)) throw error;
                return this.#reject(error, envelope, "RECONNECT");
            }
        }
        if (streamId !== this.#streamId) {
            return this.#reject({code: "STREAM_ID_MISMATCH", field: "streamId", receivedValue: streamId}, envelope, "RECONNECT");
        }
        if (sequenceNumber <= this.#sequence) {
            return this.#reject({code: "OUTDATED_SEQUENCE", field: "sequenceNumber"}, envelope, "IGNORE");
        }
        if (type === "SNAPSHOT" || sequenceNumber !== this.#sequence + 1 || timestamp < this.#timestamp) {
            const code = type === "SNAPSHOT" ? "UNEXPECTED_SNAPSHOT"
                : sequenceNumber !== this.#sequence + 1 ? "SEQUENCE_MISMATCH" : "TIMESTAMP_REGRESSION";
            return this.#reject({code, field: code === "TIMESTAMP_REGRESSION" ? "timestamp" : "sequenceNumber"},
                envelope, "RECONNECT");
        }

        // From this point the envelope is consumed, even if its aircraft payload fails validation.
        this.#sequence = sequenceNumber;
        this.#timestamp = timestamp;
        if (type === "AIRCRAFT_UPDATE") this.#lastUpdateAt = receivedAt;
        try {
            if (type === "VALIDATION_ERROR") {
                return this.#reject(this.#validator.diagnostic(payload), envelope, "SERVER_ERROR");
            }
            const state = this.#validator.aircraft(payload?.aircraft);
            if (this.#aircraft.get(state.aircraftId).state.status === "ACTIVE" && state.status === "LOADING") {
                throw new ValidationError("INVALID_STATUS_TRANSITION", "status", state.status, state.aircraftId);
            }
            this.#aircraft.set(state.aircraftId, this.#entry(state, envelope, receivedAt));
            this.#errors.delete(state.aircraftId);
            return {action: "UPDATE", streamId, sequenceNumber, aircraftId: state.aircraftId};
        } catch (error) {
            if (!(error instanceof ValidationError)) throw error;
            return this.#reject(error, envelope, "UPDATE_REJECTED");
        }
    }

    #entry(state, envelope, receivedAt) {
        return Object.freeze({state, acceptedSequence: envelope.sequenceNumber, timestamp: envelope.timestamp, receivedAt});
    }

    #reject(error, envelope, action) {
        this.#rejected++;
        const aircraftId = error.aircraftId ?? null;
        if ((action === "SERVER_ERROR" || action === "UPDATE_REJECTED") && aircraftId) {
            this.#errors.set(aircraftId, error.code);
        }
        return {
            action, code: error.code, field: error.field, aircraftId, receivedValue: error.receivedValue ?? null,
            streamId: envelope?.streamId ?? this.#streamId, sequenceNumber: envelope?.sequenceNumber ?? null,
            lastAcceptedSequenceNumber: this.#aircraft.get(aircraftId)?.acceptedSequence ?? null
        };
    }

    aircraftById(id) {
        return this.#aircraft.get(id);
    }

    view(now, staleMillis) {
        return Array.from(this.#aircraft.values(), entry => {
            const error = this.#errors.get(entry.state.aircraftId) ?? null;
            const stale = !this.#synchronized || now - entry.receivedAt >= staleMillis;
            return {...entry, status: error ? "ERROR" : stale ? "STALE" : entry.state.status, error};
        });
    }

    stats() {
        return {
            streamId: this.#streamId, sequence: this.#sequence, received: this.#received,
            rejected: this.#rejected, reconnections: this.#reconnections, lastUpdateAt: this.#lastUpdateAt
        };
    }
}
