export class Diagnostics {
    #events = [];
    #capacity;
    #context;
    #total = 0;

    constructor(capacity, context = () => ({})) {
        this.#capacity = capacity;
        this.#context = context;
    }

    record(type, detail = {}) {
        const event = Object.freeze({
            type, at: performance.now(), wallTime: new Date().toISOString(),
            ...this.#context(detail.aircraftId), ...detail
        });
        this.#events.unshift(event);
        if (this.#events.length > this.#capacity) this.#events.pop();
        this.#total++;
        document.dispatchEvent(new CustomEvent("radar:diagnostic", {detail: event}));
        return event;
    }

    recent() { return this.#events.slice(); }
    get total() { return this.#total; }
}
