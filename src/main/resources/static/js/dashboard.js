const byId = id => document.getElementById(id);
const number = new Intl.NumberFormat("en-US");
const point = new Intl.NumberFormat("en-US", {maximumFractionDigits: 2});
const utcTime = value => value.slice(11, 23) + "Z";
const label = value => value[0].toUpperCase() + value.slice(1).toLowerCase();

function text(id, value) {
    setText(byId(id), value);
}

function setText(node, value) {
    const next = String(value);
    if (node.textContent !== next) node.textContent = next;
}

export class Dashboard {
    #rows = new Map();
    #eventsRendered = 0;

    constructor(config, select, signal) {
        text("dimensions", config.width + " × " + config.height + " logical units");
        for (const {aircraftId, callsign} of config.roster) {
            const row = byId("roster").insertRow();
            row.dataset.aircraftId = aircraftId;
            row.hidden = true;
            const button = document.createElement("button");
            button.type = "button";
            button.textContent = callsign;
            button.setAttribute("aria-pressed", "false");
            button.addEventListener("click", event => select(aircraftId, event), {signal});
            row.insertCell().append(button);
            this.#rows.set(aircraftId, {row, button, altitude: row.insertCell(), status: row.insertCell()});
        }
    }

    connection(state) {
        const output = byId("connection");
        output.dataset.state = state;
        text("connection", label(state));
        byId("reconnect").hidden = state !== "DISCONNECTED";
    }

    render(view, stats, interaction, connection, painted) {
        const counts = {ACTIVE: 0, LOADING: 0, STALE: 0, ERROR: 0};
        for (const entry of view) {
            counts[entry.status]++;
            const {state, status, error} = entry;
            const row = this.#rows.get(state.aircraftId);
            if (row.row.hidden) row.row.hidden = false;
            const selected = String(state.aircraftId === interaction.selected);
            if (row.button.getAttribute("aria-pressed") !== selected) row.button.setAttribute("aria-pressed", selected);
            setText(row.altitude, number.format(state.altitude) + " ft");
            setText(row.status, label(status));
            if (row.status.dataset.status !== status) row.status.dataset.status = status;
            if (row.status.title !== (error ?? "")) row.status.title = error ?? "";
        }
        text("total", view.length);
        text("active", counts.ACTIVE);
        text("loading", counts.LOADING);
        text("stale", counts.STALE);
        text("errors", counts.ERROR);
        text("sequence", stats.sequence ?? "—");
        text("received", stats.received);
        text("rejected", stats.rejected);
        text("reconnections", stats.reconnections);
        text("updated", stats.lastUpdateAt === null ? "—"
            : utcTime(new Date(performance.timeOrigin + stats.lastUpdateAt).toISOString()));
        byId("scope-status").hidden = connection === "CONNECTED" && painted && view.length > 0;
        text("scope-status", view.length ? "Stream interrupted · showing last accepted positions" : "Waiting for aircraft snapshot");
        const tracked = view.find(entry => entry.state.aircraftId === interaction.selected);
        const hovered = view.find(entry => entry.state.aircraftId === interaction.hovered);
        this.#details(hovered ?? tracked, tracked);
    }

    #details(entry, tracked) {
        byId("track-status").dataset.confirmed = String(Boolean(tracked));
        text("track-mode", tracked ? "Tracking confirmed" : entry ? "Hovered" : "No target");
        byId("tracked-callsign").hidden = !tracked;
        text("tracked-callsign", tracked?.state.callsign ?? "");
        byId("details").hidden = !entry;
        byId("empty-details").hidden = Boolean(entry);
        if (!entry) return;
        const {state, status, error, acceptedSequence, timestamp} = entry;
        text("callsign", state.callsign);
        text("aircraft-id", tracked && tracked !== entry ? state.aircraftId + " · Hover preview" : state.aircraftId);
        text("altitude", number.format(state.altitude) + " ft");
        text("speed", state.speed + " kt");
        text("heading", String(state.heading).padStart(3, "0") + "°");
        text("coordinate-x", point.format(state.x));
        text("coordinate-y", point.format(state.y));
        text("aircraft-status", label(status));
        byId("aircraft-status").dataset.status = status;
        byId("aircraft-status").title = error ?? "";
        text("aircraft-sequence", acceptedSequence);
        text("aircraft-time", utcTime(timestamp));
        byId("aircraft-time").title = timestamp;
    }

    diagnostics(recent, total) {
        const list = byId("diagnostics");
        const count = total - this.#eventsRendered;
        list.prepend(...recent.slice(0, count).map(event => {
            const item = document.createElement("li");
            const time = document.createElement("time");
            time.dateTime = event.wallTime;
            time.textContent = utcTime(event.wallTime);
            const description = document.createElement("span");
            const details = [
                event.aircraftId, event.code, event.field,
                event.receivedValue == null ? "" : String(event.receivedValue),
                event.sequenceNumber == null ? "" : "seq " + event.sequenceNumber,
                event.type === "annotation-dragged" ? "offset " + event.annotationX + ", " + event.annotationY + " px" : "",
                event.delayMillis == null ? "" : event.delayMillis + " ms",
                event.queuedCount == null ? "" : event.queuedCount + " queued",
                event.closeCode == null ? "" : "close " + event.closeCode
            ].filter(Boolean);
            const title = event.type === "confirmation-click" ? "Tracking confirmed" : label(event.type.replaceAll("-", " "));
            description.textContent = title + (details.length ? " · " + details.join(" · ") : "");
            item.append(time, description);
            return item;
        }));
        while (list.children.length > recent.length) list.lastElementChild.remove();
        this.#eventsRendered = total;
        text("diagnostic-count", total + (total === 1 ? " event" : " events"));
    }
}
