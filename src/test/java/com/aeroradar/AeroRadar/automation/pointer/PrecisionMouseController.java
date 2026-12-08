package com.aeroradar.AeroRadar.automation.pointer;

import com.aeroradar.AeroRadar.automation.pixel.CanvasPixelDetector;
import com.google.gson.JsonObject;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class PrecisionMouseController {
    public static final double DRAG_X = 15;
    private static final double COORDINATE_TOLERANCE = 1;
    private static final Duration MAX_TARGET_AGE = Duration.ofMillis(250);

    private final Page page;
    private final CDPSession input;
    private final CanvasPixelDetector detector;

    public record Attempt(String outcome, Map<String, Object> target, List<Map<String, Object>> events,
                          Double elapsedMillis, String aircraftId, Double dragX, Double dragY) {
        public boolean successful() {
            return "CONFIRMED".equals(outcome);
        }
    }

    public PrecisionMouseController(Page page, CanvasPixelDetector detector) {
        this.page = page;
        // This session follows the dedicated page's lifetime. Native Canvas drags do not use HTML drag-and-drop.
        this.input = page.context().newCDPSession(page);
        this.detector = detector;
        page.addInitScript("""
                (() => {
                    const events = [];
                    document.addEventListener("radar:diagnostic", event => {
                        if (events.length === 256) events.shift();
                        events.push(event.detail);
                    });
                    window.radarPointerTrace = events;
                })();
                """);
    }

    public Attempt confirm(Map<String, Object> detection) {
        return confirm(detection, () -> {});
    }

    public Attempt confirm(Map<String, Object> detection, Runnable afterPress) {
        if (page.isClosed()) return result("PAGE_CLOSED", detection, List.of());
        Map<String, Object> target = detector.revalidate(detection, MAX_TARGET_AGE);
        if (target.containsKey("failure")) return result(target.get("failure").toString(), detection, List.of());

        double x = number(target, "x");
        double y = number(target, "y");
        double validatedAt = number(target, "validatedAt");
        var mouse = page.mouse();
        boolean pressed = false;
        String failure = null;
        try {
            mouse.move(x, y);
            pressed = true;
            dispatch("mousePressed", x, y, 1);
            afterPress.run();
            dispatch("mouseMoved", x + DRAG_X, y, 1);
            dispatch("mouseReleased", x + DRAG_X, y, 0);
            pressed = false;

            // Wait against the original browser timestamp. The second sample only checks freshness.
            var preClick = CanvasPixelDetector.map(page.evaluate("""
                    async ({target, logical}) => {
                        const deadline = target.validatedAt + 30;
                        while (performance.now() < deadline) {
                            await new Promise(requestAnimationFrame);
                        }
                        return window.radarPixels.revalidate(target, logical);
                    }
                    """, Map.of("target", target, "logical", detector.logicalDimensions())));
            failure = clickRejection(target, preClick);
            if (failure == null) mouse.click(x, y);
        } catch (PlaywrightException inputFailure) {
            failure = page.isClosed() ? "PAGE_CLOSED" : "INPUT_FAILED";
        } finally {
            if (pressed && !page.isClosed()) {
                try {
                    // Retire the gesture as a drag at its original offset so releasing cannot select it.
                    dispatch("mouseMoved", x + DRAG_X, y, 1);
                    dispatch("mouseMoved", x, y, 1);
                } catch (PlaywrightException interrupted) {
                    failure = "INPUT_CLEANUP_FAILED";
                } finally {
                    if (!page.isClosed()) {
                        try {
                            dispatch("mouseReleased", x, y, 0);
                        } catch (PlaywrightException interrupted) {
                            failure = "INPUT_CLEANUP_FAILED";
                        }
                    }
                }
            }
        }
        return result(failure, target, page.isClosed() ? List.of() : trace(validatedAt));
    }

    private void dispatch(String type, double x, double y, int buttons) {
        var event = new JsonObject();
        event.addProperty("type", type);
        event.addProperty("x", x);
        event.addProperty("y", y);
        event.addProperty("button", "left");
        event.addProperty("buttons", buttons);
        if (!"mouseMoved".equals(type)) event.addProperty("clickCount", 1);
        input.send("Input.dispatchMouseEvent", event);
    }

    private static String clickRejection(Map<String, Object> target, Map<String, Object> current) {
        if (current.containsKey("failure")) return current.get("failure").toString();
        if (!Objects.equals(target.get("rect"), current.get("rect"))) return "GEOMETRY_CHANGED";
        if (Math.hypot(number(target, "x") - number(current, "x"),
                number(target, "y") - number(current, "y")) > COORDINATE_TOLERANCE) return "TARGET_MOVED";
        return null;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> trace(double start) {
        return (List<Map<String, Object>>) page.evaluate("""
                start => window.radarPointerTrace.filter(event => event.at >= start)
                """, start);
    }

    private static Attempt result(String failure, Map<String, Object> target, List<Map<String, Object>> events) {
        var hover = event(events, "pointer-entered-aircraft");
        var down = event(events, "pointer-down");
        var drag = event(events, "annotation-dragged");
        var up = event(events, "pointer-up");
        var click = event(events, "confirmation-click");
        var id = (String) down.get("aircraftId");
        Double elapsed = click.isEmpty() ? null : number(click, "at") - number(target, "validatedAt");
        Double dx = drag.isEmpty() || down.isEmpty() ? null : number(drag, "annotationX") - number(down, "annotationX");
        Double dy = drag.isEmpty() || down.isEmpty() ? null : number(drag, "annotationY") - number(down, "annotationY");
        if (failure == null) {
            if (!forAircraft(hover, id)) failure = "HOVER_FAILED";
            else if (!forAircraft(drag, id) || !forAircraft(up, id) || dx == null ||
                    Math.abs(dx - DRAG_X) > COORDINATE_TOLERANCE || Math.abs(dy) > COORDINATE_TOLERANCE ||
                    number(down, "at") > number(up, "at")) failure = "DRAG_FAILED";
            else if (!forAircraft(click, id) || number(click, "at") <= number(drag, "at") ||
                    events.stream().filter(e -> "pointer-down".equals(e.get("type"))).count() != 2) {
                failure = "CONFIRMATION_FAILED";
            } else if (!inTimingWindow(elapsed)) failure = "TIMING_VIOLATION";
            else failure = "CONFIRMED";
        }
        return new Attempt(failure, target, events, elapsed, id, dx, dy);
    }

    public static boolean inTimingWindow(double milliseconds) {
        return milliseconds >= 30 && milliseconds <= 100;
    }

    private static boolean forAircraft(Map<String, Object> event, String aircraft) {
        return aircraft != null && aircraft.equals(event.get("aircraftId")) && Boolean.TRUE.equals(event.get("trusted"));
    }

    private static Map<String, Object> event(List<Map<String, Object>> events, String type) {
        return events.stream().filter(event -> type.equals(event.get("type"))).findFirst().orElseGet(Map::of);
    }

    public static double number(Map<String, Object> value, String key) {
        return ((Number) value.get(key)).doubleValue();
    }
}
