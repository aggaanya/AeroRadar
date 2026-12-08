(() => {
    const radius = 5;
    const tolerance = 14;
    const colors = {gray: [156, 163, 175], green: [55, 229, 138]};
    const maxMove = 22;
    let lastPaint = null;
    let paintedGeometry = null;
    let previous = null;
    let result = null;
    let lastFailure = "NO_GRAY_TO_ACTIVE_TRANSITION";
    let running = false;

    function color(data, offset, rgb) {
        return data[offset + 3] >= 240 && rgb.every((value, channel) =>
            Math.abs(data[offset + channel] - value) <= tolerance);
    }

    function clusters(data, width, height, sx, sy) {
        const marks = new Uint8Array(width * height);
        const gray = colors.gray;
        const green = colors.green;
        for (let i = 0; i < marks.length; i++) {
            const offset = i * 4;
            // The two marker red channels are disjoint. Avoid color work for background pixels.
            if (Math.abs(data[offset] - gray[0]) <= tolerance && color(data, offset, gray)) marks[i] = 1;
            if (Math.abs(data[offset] - green[0]) <= tolerance && color(data, offset, green)) marks[i] = 2;
        }
        const markers = [];
        let ambiguous = false;
        for (let i = 0; i < marks.length; i++) {
            const kind = marks[i];
            if (!kind) continue;
            const stack = [i];
            marks[i] = 0;
            let count = 0, xSum = 0, ySum = 0;
            let left = width, right = 0, top = height, bottom = 0;
            function visit(index) {
                if (marks[index] === kind) {
                    marks[index] = 0;
                    stack.push(index);
                }
            }
            while (stack.length) {
                const index = stack.pop();
                const x = index % width;
                const y = Math.floor(index / width);
                count++;
                xSum += x + 0.5;
                ySum += y + 0.5;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                if (x > 0) visit(index - 1);
                if (x + 1 < width) visit(index + 1);
                if (y > 0) visit(index - width);
                if (y + 1 < height) visit(index + width);
            }
            const area = count / (sx * sy);
            const diameterX = (right - left + 1) / sx;
            const diameterY = (bottom - top + 1) / sy;
            if (area < 0.54 * Math.PI * radius ** 2) continue;
            if (diameterX > 2 * radius + 1 || diameterY > 2 * radius + 1 || area > 1.15 * Math.PI * radius ** 2) {
                ambiguous = true;
                continue;
            }
            if (diameterX >= radius * 1.5 && diameterY >= radius * 1.5) {
                markers.push({kind: kind === 1 ? "gray" : "green", bx: xSum / count, by: ySum / count, area});
            }
        }
        return {markers, ambiguous};
    }

    function geometry() {
        const canvas = document.querySelector("#radar");
        if (!canvas?.isConnected) return {failure: "MISSING_CANVAS"};
        const {left, top, width, height} = canvas.getBoundingClientRect();
        if (!width || !height || !canvas.width || !canvas.height) return {failure: "ZERO_SIZE_CANVAS"};
        return {canvas, left, top, width, height, bw: canvas.width, bh: canvas.height, dpr: devicePixelRatio};
    }

    function sameBacking(a, b) {
        return a.width === b.width && a.height === b.height && a.bw === b.bw && a.bh === b.bh && a.dpr === b.dpr;
    }

    function sample(g, region = {x: 0, y: 0, w: g.bw, h: g.bh}) {
        const {canvas, ...rect} = g;
        try {
            const context = canvas.getContext("2d");
            const {x, y, w, h} = region;
            const image = context.getImageData(x, y, w, h);
            if (image.data.length !== w * h * 4) return {failure: "INVALID_PIXEL_DATA"};
            const {markers, ambiguous} = clusters(image.data, w, h, g.bw / g.width, g.bh / g.height);
            return {rect, ambiguous, markers: markers.map(mark => ({
                ...mark, bx: mark.bx + x, by: mark.by + y,
                cx: (mark.bx + x) * g.width / g.bw,
                cy: (mark.by + y) * g.height / g.bh
            }))};
        } catch {
            return {failure: "INVALID_PIXEL_DATA"};
        }
    }

    function target(mark, rect, loading, paint, logical) {
        const x = rect.left + mark.cx;
        const y = rect.top + mark.cy;
        if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight ||
                document.elementFromPoint(x, y) !== document.querySelector("#radar")) {
            return {failure: "TARGET_OUTSIDE_VISIBLE_CANVAS"};
        }
        const scale = Math.min(rect.width / logical.width, rect.height / logical.height);
        const logicalX = (mark.cx - (rect.width - logical.width * scale) / 2) / scale;
        const logicalY = (mark.cy - (rect.height - logical.height * scale) / 2) / scale;
        if (logicalX < 0 || logicalY < 0 || logicalX > logical.width || logicalY > logical.height) {
            return {failure: "TARGET_OUTSIDE_RADAR_GRID"};
        }
        return {x, y, logicalX, logicalY, mark, loading, rect, paint, grid: {scale, x: (rect.width - logical.width * scale) / 2, y: (rect.height - logical.height * scale) / 2}, validatedAt: performance.now()};
    }

    const near = (a, b, limit = maxMove) => Math.hypot(a.cx - b.cx, a.cy - b.cy) <= limit;
    function transition(before, after, paint, logical) {
        if (!before || before.paint.streamId !== paint.streamId) return null;
        if (!sameBacking(before.rect, after.rect)) return {failure: "OUTDATED_GEOMETRY"};
        if (before.ambiguous || after.ambiguous) return {failure: "AMBIGUOUS_CLUSTER"};
        const retained = before.markers.filter(mark => mark.kind === "gray" &&
            after.markers.some(current => current.kind === "gray" && near(mark, current, 2)));
        const vanished = before.markers.filter(mark => mark.kind === "gray" && !retained.includes(mark));
        const candidates = after.markers.filter(mark => mark.kind === "green" &&
            !before.markers.some(prior => prior.kind === "green" && near(mark, prior)));
        const matches = [];
        for (const active of candidates) {
            const gray = vanished.filter(mark => near(active, mark));
            if (gray.length > 1) return {failure: "AMBIGUOUS_CLUSTER"};
            if (gray.length === 1) matches.push({active, gray: gray[0]});
        }
        if (matches.length > 1) return {failure: "AMBIGUOUS_CLUSTER"};
        const match = matches[0];
        return match && target(match.active, after.rect, match.gray, paint, logical);
    }

    document.addEventListener("radar:frame", event => {
        lastPaint = event.detail;
        paintedGeometry = geometry();
    });
    function start(logical) {
        if (running) throw Error("Pixel observation is already running");
        running = true;
        let sampledPaint = null;
        function frame() {
            if (!running || result) return;
            requestAnimationFrame(frame);
            const g = geometry();
            if (g.failure) {
                lastFailure = g.failure;
                return;
            }
            if (!lastPaint?.streamId || sampledPaint === lastPaint) return;
            sampledPaint = lastPaint;
            const current = sample(g);
            if (current.failure) {
                lastFailure = current.failure;
                return;
            }
            const detected = transition(previous, current, sampledPaint, logical);
            if (detected?.failure) lastFailure = detected.failure;
            else if (detected) result = detected;
            previous = {...current, paint: sampledPaint};
        }
        requestAnimationFrame(frame);
    }

    function revalidate(prior, logical, maxAgeMs = 250) {
        const g = geometry();
        if (g.failure) return g;
        if (lastPaint?.streamId !== prior.paint.streamId) return {failure: "STALE_STREAM"};
        if (!sameBacking(g, prior.rect)) return {failure: "OUTDATED_GEOMETRY"};
        if (performance.now() - prior.validatedAt > maxAgeMs) return {failure: "STALE_DETECTION"};
        if (!paintedGeometry || !sameBacking(g, paintedGeometry)) return {failure: "FRESH_PAINT_REQUIRED"};
        const sx = g.bw / g.width;
        const sy = g.bh / g.height;
        const padding = maxMove + radius + 2;
        const x = Math.max(0, Math.floor((prior.mark.cx - padding) * sx));
        const y = Math.max(0, Math.floor((prior.mark.cy - padding) * sy));
        const right = Math.min(g.bw, Math.ceil((prior.mark.cx + padding) * sx));
        const bottom = Math.min(g.bh, Math.ceil((prior.mark.cy + padding) * sy));
        const local = sample(g, {x, y, w: right - x, h: bottom - y});
        if (local.failure) return local;
        const green = local.markers.filter(mark => mark.kind === "green" && near(mark, prior.mark));
        if (green.length > 1 || local.ambiguous) return {failure: "AMBIGUOUS_CLUSTER"};
        return green.length === 0 ? {failure: "ACTIVE_CLUSTER_MISSING"}
            : target(green[0], local.rect, prior.loading, lastPaint, logical);
    }


    function recover(prior, logical) {
        const g = geometry();
        if (g.failure) return g;
        if (lastPaint?.streamId !== prior.paint.streamId) return {failure: "STALE_STREAM"};
        if (lastPaint.frame <= prior.paint.frame || !paintedGeometry ||
                !sameBacking(g, paintedGeometry)) return {failure: "FRESH_PAINT_REQUIRED"};
        const live = sample(g);
        if (live.failure) return live;
        if (live.ambiguous) return {failure: "AMBIGUOUS_CLUSTER"};
        const scale = Math.min(g.width / logical.width, g.height / logical.height);
        const fitX = (g.width - logical.width * scale) / 2;
        const fitY = (g.height - logical.height * scale) / 2;
        // A pixel-derived logical hint restricts association. The actual center comes from the fresh bitmap.
        const hint = {cx: fitX + prior.logicalX * scale, cy: fitY + prior.logicalY * scale};
        const green = live.markers.filter(mark => mark.kind === "green" && near(mark, hint));
        if (green.length > 1) return {failure: "AMBIGUOUS_CLUSTER"};
        return green.length === 0 ? {failure: "ACTIVE_CLUSTER_MISSING"} :
            target(green[0], live.rect, prior.loading, lastPaint, logical);
    }
    window.radarPixels = Object.freeze({
        start, revalidate, recover, stop: () => { running = false; },
        result: () => result, hasGray: () => previous?.markers.some(mark => mark.kind === "gray"), status: () => lastFailure,
        color, clusters
    });
})();
