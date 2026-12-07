const ORIGIN = Object.freeze({x: 0, y: 0});
const DRAG_THRESHOLD = 3;

export class RadarInteraction {
    #canvas;
    #hit;
    #record;
    #dirty;
    #offsets = new Map();
    #drag = null;
    #clickCandidate = null;
    #hovered = null;
    #selected = null;

    constructor(canvas, hit, record, dirty, signal) {
        this.#canvas = canvas;
        this.#hit = hit;
        this.#record = record;
        this.#dirty = dirty;
        canvas.addEventListener("pointermove", event => this.#move(event), {signal});
        canvas.addEventListener("pointerleave", () => {
            if (!this.#drag) this.#hover(null);
        }, {signal});
        canvas.addEventListener("pointerdown", event => this.#down(event), {signal});
        canvas.addEventListener("pointerup", event => this.#up(event), {signal});
        canvas.addEventListener("pointercancel", event => this.#cancelPointer(event), {signal});
        canvas.addEventListener("lostpointercapture", event => this.#cancelPointer(event), {signal});
        canvas.addEventListener("click", event => {
            if (!event.isTrusted || event.button !== 0) return;
            const id = this.#clickCandidate;
            this.#clickCandidate = null;
            // The pointer-down hit belongs to this gesture. The next frame may move the aircraft.
            if (id) this.select(id, event);
        }, {signal});
    }

    get hovered() { return this.#hovered; }
    get selected() { return this.#selected; }
    offset(id) { return this.#offsets.get(id) ?? ORIGIN; }

    select(id, event) {
        this.#selected = id;
        this.#emit("confirmation-click", id, event);
        this.#dirty();
    }

    reset() {
        this.cancel();
        this.#offsets.clear();
        this.#selected = null;
        this.#hover(null);
        this.#dirty();
    }

    cancel(event) {
        const drag = this.#drag;
        this.#drag = null;
        this.#clickCandidate = null;
        if (drag) {
            this.#offsets.set(drag.id, drag.origin);
            this.#emit("pointer-cancelled", drag.id, event);
            this.#release(drag.pointerId);
            this.#dirty();
        }
        this.#hover(null);
    }

    #target(event) {
        return this.#hit({x: event.clientX, y: event.clientY});
    }

    #hover(id, event) {
        if (this.#hovered !== id) {
            this.#hovered = id;
            if (id) this.#emit("pointer-entered-aircraft", id, event);
            this.#dirty();
        }
        this.#canvas.style.cursor = this.#drag ? "grabbing" : id ? "pointer" : "default";
    }

    #down(event) {
        if (this.#drag || !event.isPrimary || event.button !== 0) return;
        this.#clickCandidate = null;
        const id = this.#target(event);
        if (!id) return;
        this.#drag = {id, pointerId: event.pointerId, x: event.clientX, y: event.clientY,
            origin: this.offset(id), moved: false};
        this.#canvas.setPointerCapture(event.pointerId);
        this.#hover(id, event);
        this.#emit("pointer-down", id, event);
    }

    #move(event) {
        if (!this.#drag) {
            this.#hover(this.#target(event), event);
        } else if (event.pointerId === this.#drag.pointerId) {
            this.#displace(event);
        }
    }

    #displace(event) {
        const drag = this.#drag;
        const dx = event.clientX - drag.x;
        const dy = event.clientY - drag.y;
        if (!drag.moved && Math.hypot(dx, dy) < DRAG_THRESHOLD) return;
        const started = !drag.moved;
        drag.moved = true;
        this.#offsets.set(drag.id, Object.freeze({x: drag.origin.x + dx, y: drag.origin.y + dy}));
        if (started) this.#emit("drag-started", drag.id, event);
        this.#emit("pointer-moved", drag.id, event);
        this.#dirty();
    }

    #up(event) {
        const drag = this.#drag;
        if (!drag || drag.pointerId !== event.pointerId) return;
        this.#displace(event);
        this.#drag = null;
        this.#emit("pointer-up", drag.id, event);
        if (drag.moved) {
            this.#emit("annotation-dragged", drag.id, event);
        } else if (event.button === 0) {
            this.#clickCandidate = drag.id;
        }
        this.#release(drag.pointerId);
        this.#hover(this.#target(event), event);
    }

    #cancelPointer(event) {
        if (this.#drag?.pointerId === event.pointerId) this.cancel(event);
    }

    #release(pointerId) {
        if (this.#canvas.hasPointerCapture(pointerId)) this.#canvas.releasePointerCapture(pointerId);
    }

    #emit(type, id, event) {
        const offset = this.offset(id);
        this.#record(type, {
            aircraftId: id, pointerX: event?.clientX ?? null, pointerY: event?.clientY ?? null,
            annotationX: offset.x, annotationY: offset.y, trusted: event?.isTrusted ?? null
        });
    }
}
