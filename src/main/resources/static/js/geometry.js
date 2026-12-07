export function fitRadar(width, height, logicalWidth, logicalHeight) {
    const scale = Math.min(width / logicalWidth, height / logicalHeight);
    return {scale, x: (width - logicalWidth * scale) / 2, y: (height - logicalHeight * scale) / 2};
}

export function logicalToCanvas(point, fit) {
    return {x: fit.x + point.x * fit.scale, y: fit.y + point.y * fit.scale};
}

export function canvasToLogical(point, fit) {
    return {x: (point.x - fit.x) / fit.scale, y: (point.y - fit.y) / fit.scale};
}

export function viewportToCanvas(point, rect) {
    return {x: point.x - rect.left, y: point.y - rect.top};
}

export function backingToViewport(point, rect, backingWidth, backingHeight) {
    return {
        x: rect.left + point.x * rect.width / backingWidth,
        y: rect.top + point.y * rect.height / backingHeight
    };
}
