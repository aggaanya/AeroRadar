import {CLIENT_POLICY, loadConfiguration} from "./config.js";
import {AircraftStore} from "./state-store.js";
import {RadarSocket} from "./websocket-client.js";
import {RadarRenderer} from "./radar-renderer.js";
import {RadarInteraction} from "./interaction-controller.js";
import {Dashboard} from "./dashboard.js";
import {Diagnostics} from "./diagnostics.js";

const lifetime = new AbortController();
window.addEventListener("pagehide", () => lifetime.abort(), {once: true});
window.addEventListener("pageshow", event => {
    if (event.persisted) location.reload();
});

try {
    const config = await loadConfiguration(lifetime.signal);
    if (!lifetime.signal.aborted) startRadar(config, lifetime.signal);
} catch (error) {
    if (!lifetime.signal.aborted) {
        const connection = document.getElementById("connection");
        connection.dataset.state = "DISCONNECTED";
        connection.textContent = "Configuration unavailable";
        document.getElementById("scope-status").textContent = "Radar configuration could not be loaded.";
        const reconnect = document.getElementById("reconnect");
        reconnect.hidden = false;
        reconnect.addEventListener("click", () => location.reload(), {signal: lifetime.signal});
        console.error("Radar initialization failed", error);
    }
}

function startRadar(config, signal) {
    const canvas = document.getElementById("radar");
    const store = new AircraftStore(config);
    const renderer = new RadarRenderer(canvas, config);
    const staleMillis = Math.max(CLIENT_POLICY.staleMillis, 2 * config.roster.length * config.tickMillis);
    let connection = "CONNECTING";
    let dirty = true;
    let needsResize = true;
    let diagnosticDirty = false;
    let nextExpiry = Infinity;
    let lastDpr = window.devicePixelRatio;
    let frame = 0;
    let rafId;
    let barrier = null;
    let painted = false;

    const diagnostics = new Diagnostics(CLIENT_POLICY.diagnosticCapacity, aircraftId => ({
        streamId: store.stats().streamId,
        lastAcceptedSequenceNumber: store.aircraftById(aircraftId)?.acceptedSequence ?? null
    }));
    const invalidate = () => { dirty = true; };
    const record = (type, detail) => {
        diagnosticDirty = true;
        return diagnostics.record(type, detail);
    };
    const interaction = new RadarInteraction(canvas, point => renderer.hit(point), record, invalidate, signal);
    const dashboard = new Dashboard(config, (id, event) => interaction.select(id, event), signal);

    const socket = new RadarSocket(CLIENT_POLICY, {
        begin() {
            store.beginConnection();
            invalidate();
        },
        status(state) {
            connection = state;
            dashboard.connection(state);
            invalidate();
        },
        lost() {
            barrier = null;
            store.disconnect();
            interaction.cancel();
            invalidate();
        },
        event: record,
        message(raw) {
            store.noteReceipt();
            const receivedAt = performance.now();
            invalidate();
            if (barrier === null) {
                applyMessage(raw, receivedAt);
            } else if (barrier.pending.length === CLIENT_POLICY.loadingQueueCapacity) {
                recover(store.rejectQueueOverflow());
            } else {
                barrier.pending.push({raw, receivedAt});
                record("loading-frame-queued", {queuedCount: barrier.pending.length});
            }
        }
    });

    function recover(result) {
        record("stream-rejected", result);
        socket.resynchronize();
    }

    function applyMessage(raw, receivedAt) {
        const result = store.apply(raw, receivedAt);
        invalidate();
        if (result.action === "SNAPSHOT") {
            interaction.reset();
            barrier = {drawnOn: null, pending: []};
            painted = false;
            socket.synchronized();
            record("snapshot-received", result);
        } else if (result.action === "RECONNECT") {
            recover(result);
        } else if (result.action !== "UPDATE") {
            record(result.action === "IGNORE" ? "frame-ignored" : "aircraft-state-rejected", result);
        }
        return result.action;
    }

    function renderFrame() {
        if (signal.aborted) return;
        rafId = requestAnimationFrame(renderFrame);
        const now = performance.now();
        frame++;
        if (needsResize || lastDpr !== window.devicePixelRatio) {
            lastDpr = window.devicePixelRatio;
            needsResize = false;
            dirty = renderer.resize() || dirty;
        }
        if (dirty || now >= nextExpiry) {
            const view = store.view(now, staleMillis);
            // The snapshot is presented in its wire colors even if rendering was suspended while hidden.
            if (barrier && barrier.drawnOn === null) view.forEach(entry => { entry.status = "LOADING"; });
            const didDraw = renderer.draw(view, interaction);
            if (didDraw && barrier && barrier.drawnOn === null && !document.hidden) {
                barrier.drawnOn = frame;
                painted = true;
                record("snapshot-rendered", {sequenceNumber: 1});
            }
            dashboard.render(view, store.stats(), interaction, connection, painted);
            nextExpiry = Infinity;
            for (const entry of view) {
                if (entry.status === "ACTIVE" || entry.status === "LOADING") {
                    nextExpiry = Math.min(nextExpiry, entry.receivedAt + staleMillis);
                }
            }
            dirty = !didDraw && barrier !== null;

            if (didDraw) {
                document.dispatchEvent(new CustomEvent("radar:frame", {detail: Object.freeze({
                    frame, streamId: store.stats().streamId, sequenceNumber: store.stats().sequence,
                    snapshot: barrier?.drawnOn === frame
                })}));
            }
        }
        if (diagnosticDirty) {
            dashboard.diagnostics(diagnostics.recent(), diagnostics.total);
            diagnosticDirty = false;
        }
        if (barrier?.drawnOn != null && barrier.drawnOn < frame && !document.hidden) {
            const pending = barrier.pending;
            barrier = null;
            record("snapshot-ready", {queuedCount: pending.length});
            for (const {raw, receivedAt} of pending) {
                if (applyMessage(raw, receivedAt) === "RECONNECT") break;
            }
            invalidate();
        }
    }

    const observer = new ResizeObserver(() => { needsResize = true; });
    observer.observe(canvas);
    document.addEventListener("visibilitychange", invalidate, {signal});
    document.getElementById("reconnect").addEventListener("click", () => socket.retry(), {signal});
    signal.addEventListener("abort", () => {
        socket.dispose();
        interaction.cancel();
        observer.disconnect();
        cancelAnimationFrame(rafId);
        barrier = null;
    }, {once: true});
    rafId = requestAnimationFrame(renderFrame);
    socket.connect();
}
