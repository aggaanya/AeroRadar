package com.aeroradar.AeroRadar.automation.pixel;

import com.microsoft.playwright.Page;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

public final class CanvasPixelDetector {
    private final Page page;
    private final Map<String, Integer> logical;

    public CanvasPixelDetector(Page page, int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Logical dimensions must be positive");
        this.page = page;
        this.logical = Map.of("width", width, "height", height);
        try (var script = Objects.requireNonNull(getClass().getResourceAsStream("/automation/canvas-pixel-detector.js"))) {
            page.addInitScript(new String(script.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public Map<String, Integer> logicalDimensions() {
        return logical;
    }

    public void start() {
        page.evaluate("logical => window.radarPixels.start(logical)", logical);
    }

    public boolean ready() {
        return Boolean.TRUE.equals(page.evaluate("() => window.radarPixels.result() !== null"));
    }

    public Map<String, Object> await(Duration timeout) {
        try {
            page.waitForFunction("() => window.radarPixels.result()", null,
                    new Page.WaitForFunctionOptions().setTimeout(timeout.toMillis())).dispose();
            return result();
        } catch (com.microsoft.playwright.TimeoutError timeoutError) {
            return Map.of("failure", page.evaluate("() => window.radarPixels.status()"));
        }
    }

    public Map<String, Object> result() {
        return map(page.evaluate("() => window.radarPixels.result()"));
    }

    public Map<String, Object> revalidate(Map<String, Object> target, Duration maxAge) {
        return map(page.evaluate("({target, logical, maxAge}) => window.radarPixels.revalidate(target, logical, maxAge)",
                Map.of("target", target, "logical", logical, "maxAge", (double) maxAge.toMillis())));
    }

    public Map<String, Object> awaitRecovery(Map<String, Object> previous, Duration timeout) {
        if (page.isClosed()) return Map.of("failure", "PAGE_CLOSED");
        try {
            var candidate = page.waitForFunction("""
                    ({previous, logical}) => {
                        const candidate = window.radarPixels.recover(previous, logical);
                        return !candidate.failure || candidate.failure === "STALE_STREAM" ? candidate : false;
                    }
                    """, Map.of("previous", previous, "logical", logical),
                    new Page.WaitForFunctionOptions().setTimeout(timeout.toMillis()));
            try {
                return map(candidate.jsonValue());
            } finally {
                candidate.dispose();
            }
        } catch (com.microsoft.playwright.TimeoutError expired) {
            return map(page.evaluate("({previous, logical}) => window.radarPixels.recover(previous, logical)",
                    Map.of("previous", previous, "logical", logical)));
        } catch (com.microsoft.playwright.PlaywrightException failure) {
            if (page.isClosed()) return Map.of("failure", "PAGE_CLOSED");
            throw failure;
        }
    }

    public void stop() {
        page.evaluate("() => window.radarPixels.stop()");
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object result) {
        return (Map<String, Object>) result;
    }
}
