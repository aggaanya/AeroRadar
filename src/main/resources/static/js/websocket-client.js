import {backendUrl} from "./config.js";

export class RadarSocket {
    #policy;
    #handlers;
    #socket = null;
    #timer = null;
    #attempts = 0;
    #generation = 0;
    #retiring = false;
    #disposed = false;

    constructor(policy, handlers) {
        this.#policy = policy;
        this.#handlers = handlers;
    }

    connect() {
        if (this.#disposed || this.#socket || this.#timer !== null) return;
        const generation = ++this.#generation;
        this.#retiring = false;
        this.#handlers.begin();
        this.#handlers.status(this.#attempts ? "RECONNECTING" : "CONNECTING");
        this.#handlers.event("websocket-connecting", {generation});
        const endpoint = backendUrl("/ws/radar");
        endpoint.protocol = endpoint.protocol === "https:" ? "wss:" : "ws:";
        const socket = new WebSocket(endpoint);
        this.#socket = socket;
        const current = () => this.#generation === generation && this.#socket === socket;
        socket.addEventListener("open", () => {
            if (!current() || this.#retiring) return;
            this.#handlers.event("websocket-connected", {generation});
        });
        socket.addEventListener("message", event => {
            if (current() && !this.#retiring) this.#handlers.message(event.data);
        });
        socket.addEventListener("error", () => {
            if (current()) this.#handlers.event("websocket-error");
        });
        socket.addEventListener("close", event => {
            if (!current()) return;
            this.#socket = null;
            if (!this.#retiring) this.#handlers.lost();
            this.#handlers.event("websocket-disconnected", {closeCode: event.code});
            this.#schedule();
        });
    }

    synchronized() {
        this.#attempts = 0;
        this.#handlers.status("CONNECTED");
    }

    resynchronize() {
        if (!this.#socket || this.#retiring) return;
        this.#retiring = true;
        this.#handlers.lost();
        this.#handlers.status("RECONNECTING");
        this.#socket.close(4000, "Resynchronize radar");
    }

    retry() {
        if (this.#socket || this.#timer !== null) return;
        this.#attempts = 0;
        this.connect();
    }

    #schedule() {
        if (this.#disposed || this.#timer !== null) return;
        if (this.#attempts >= this.#policy.reconnectAttempts) {
            this.#handlers.status("DISCONNECTED");
            this.#handlers.event("reconnect-exhausted", {attempts: this.#attempts});
            return;
        }
        const delay = Math.min(this.#policy.reconnectStartMillis * 2 ** this.#attempts, this.#policy.reconnectMaxMillis);
        this.#attempts++;
        this.#handlers.status("RECONNECTING");
        this.#handlers.event("reconnect-scheduled", {attempt: this.#attempts, delayMillis: delay});
        this.#timer = setTimeout(() => {
            this.#timer = null;
            this.connect();
        }, delay);
    }

    dispose() {
        this.#disposed = true;
        this.#generation++;
        clearTimeout(this.#timer);
        this.#timer = null;
        this.#socket?.close(1000, "Page closed");
        this.#socket = null;
    }
}
