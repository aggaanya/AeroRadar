import {PALETTE} from "./config.js";
import {fitRadar, logicalToCanvas, viewportToCanvas} from "./geometry.js";

const MARKER_RADIUS = 5;
const HIT_RADIUS = 12;
const LABEL_HEIGHT = 30;
const clamp = (value, low, high) => Math.max(low, Math.min(value, high));

export class RadarRenderer {
    #canvas;
    #ctx;
    #config;
    #width = 0;
    #height = 0;
    #dpr = 0;
    #markerHits = [];
    #labelHits = [];

    constructor(canvas, config) {
        this.#canvas = canvas;
        this.#ctx = canvas.getContext("2d", {alpha: false});
        this.#config = config;
    }

    resize() {
        const {width, height} = this.#canvas.getBoundingClientRect();
        const dpr = window.devicePixelRatio || 1;
        if (width <= 0 || height <= 0 || (width === this.#width && height === this.#height && dpr === this.#dpr)) {
            return false;
        }
        this.#width = width;
        this.#height = height;
        this.#dpr = dpr;
        this.#canvas.width = Math.max(1, Math.round(width * dpr));
        this.#canvas.height = Math.max(1, Math.round(height * dpr));
        return true;
    }

    draw(view, interaction) {
        const {width, height} = this.#canvas.getBoundingClientRect();
        if (!this.#width || !this.#height || !width || !height) return false;
        const ctx = this.#ctx;
        const fit = fitRadar(this.#width, this.#height, this.#config.width, this.#config.height);
        ctx.setTransform(this.#canvas.width / this.#width, 0, 0, this.#canvas.height / this.#height, 0, 0);
        ctx.fillStyle = PALETTE.background;
        ctx.fillRect(0, 0, this.#width, this.#height);
        this.#grid(fit);

        const plots = view.map(entry => ({
            ...logicalToCanvas(entry.state, fit), entry, id: entry.state.aircraftId
        }));
        this.#markerHits = plots;
        this.#labelHits = [];
        for (const plot of plots) this.#annotation(plot, interaction);
        for (const plot of plots) this.#marker(plot, interaction);
        return true;
    }

    #grid(fit) {
        const ctx = this.#ctx;
        const width = this.#config.width * fit.scale;
        const height = this.#config.height * fit.scale;
        const centerX = fit.x + width / 2;
        const centerY = fit.y + height / 2;
        ctx.save();
        ctx.beginPath();
        ctx.rect(fit.x, fit.y, width, height);
        ctx.clip();
        ctx.strokeStyle = PALETTE.grid;
        ctx.lineWidth = 1;
        ctx.beginPath();
        for (let i = 0; i <= 16; i++) {
            const x = fit.x + width * i / 16;
            ctx.moveTo(x, fit.y);
            ctx.lineTo(x, fit.y + height);
        }
        for (let i = 0; i <= 12; i++) {
            const y = fit.y + height * i / 12;
            ctx.moveTo(fit.x, y);
            ctx.lineTo(fit.x + width, y);
        }
        ctx.stroke();

        ctx.strokeStyle = PALETTE.rings;
        ctx.beginPath();
        for (const fraction of [0.14, 0.26, 0.37, 0.46]) {
            const radius = Math.min(width, height) * fraction;
            ctx.moveTo(centerX + radius, centerY);
            ctx.arc(centerX, centerY, radius, 0, 2 * Math.PI);
        }
        ctx.moveTo(fit.x, centerY);
        ctx.lineTo(fit.x + width, centerY);
        ctx.moveTo(centerX, fit.y);
        ctx.lineTo(centerX, fit.y + height);
        ctx.stroke();
        ctx.fillStyle = "#8BA9A3";
        ctx.font = "11px monospace";
        ctx.textAlign = "center";
        ctx.textBaseline = "middle";
        ctx.fillText("N", centerX, fit.y + 15);
        ctx.fillText("S", centerX, fit.y + height - 15);
        ctx.fillText("W", fit.x + 14, centerY);
        ctx.fillText("E", fit.x + width - 14, centerY);
        ctx.restore();
    }

    #annotation(plot, interaction) {
        const ctx = this.#ctx;
        const {x, y, id, entry: {state, status}} = plot;
        const offset = interaction.offset(id);
        const highlighted = id === interaction.hovered || id === interaction.selected;
        ctx.textAlign = "left";
        ctx.textBaseline = "alphabetic";
        ctx.font = "11px monospace";
        const altitude = state.altitude + " FT";
        const width = Math.ceil(Math.max(ctx.measureText(altitude).width, ctx.measureText(state.callsign).width)) + 12;
        const left = clamp(x + 14 + offset.x, 2, this.#width - width - 2);
        const top = clamp(y - 29 + offset.y, 2, this.#height - LABEL_HEIGHT - 2);
        this.#labelHits.push({id, x: left, y: top, width, height: LABEL_HEIGHT});

        ctx.strokeStyle = highlighted ? "#83BBAB" : "#537A70";
        ctx.beginPath();
        ctx.moveTo(x, y);
        ctx.lineTo(clamp(x, left, left + width), clamp(y, top, top + LABEL_HEIGHT));
        ctx.stroke();
        ctx.fillStyle = highlighted ? "#203B36" : "#14252B";
        ctx.fillRect(left, top, width, LABEL_HEIGHT);
        ctx.strokeStyle = highlighted ? "#689F91" : "#2B4949";
        ctx.strokeRect(left + 0.5, top + 0.5, width - 1, LABEL_HEIGHT - 1);
        ctx.fillStyle = PALETTE.labels;
        ctx.fillText(state.callsign, left + 6, top + 12);
        ctx.fillStyle = status === "ERROR" ? "#FFC3C5" : "#A4B8C2";
        ctx.fillText(altitude, left + 6, top + 25);
    }

    #marker({x, y, id, entry}, interaction) {
        const ctx = this.#ctx;
        const heading = entry.state.heading * Math.PI / 180;
        ctx.strokeStyle = "#77A99A";
        ctx.beginPath();
        ctx.moveTo(x + 6 * Math.sin(heading), y - 6 * Math.cos(heading));
        ctx.lineTo(x + 14 * Math.sin(heading), y - 14 * Math.cos(heading));
        ctx.stroke();
        if (id === interaction.hovered || id === interaction.selected) {
            const confirmed = id === interaction.selected;
            ctx.save();
            ctx.beginPath();
            ctx.arc(x, y, confirmed ? 12 : 10, 0, 2 * Math.PI);
            ctx.strokeStyle = confirmed ? "#FFDC78" : "#88C6AF";
            ctx.lineWidth = confirmed ? 3 : 1;
            ctx.stroke();
            ctx.restore();
        }
        ctx.beginPath();
        ctx.arc(x, y, MARKER_RADIUS, 0, 2 * Math.PI);
        ctx.fillStyle = PALETTE[entry.status];
        ctx.fill();
    }

    hit(point) {
        const bounds = this.#canvas.getBoundingClientRect();
        if (!bounds.width || !bounds.height) return null;
        const local = viewportToCanvas(point, bounds);
        const x = local.x * this.#width / bounds.width;
        const y = local.y * this.#height / bounds.height;
        let nearest = null;
        let distance = HIT_RADIUS;
        for (const marker of this.#markerHits) {
            const delta = Math.hypot(x - marker.x, y - marker.y);
            if (delta <= distance) {
                nearest = marker.id;
                distance = delta;
            }
        }
        if (nearest) return nearest;
        return this.#labelHits.findLast(box => x >= box.x && x <= box.x + box.width
            && y >= box.y && y <= box.y + box.height)?.id ?? null;
    }
}
