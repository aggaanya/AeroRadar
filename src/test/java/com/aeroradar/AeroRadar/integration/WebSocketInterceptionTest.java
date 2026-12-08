package com.aeroradar.AeroRadar.integration;

import com.aeroradar.AeroRadar.automation.pixel.CanvasPixelDetector;
import com.aeroradar.AeroRadar.automation.pointer.PrecisionMouseController;
import com.aeroradar.AeroRadar.automation.recovery.TrackingCircuitBreaker;
import com.aeroradar.AeroRadar.automation.recovery.TrackingRecovery;
import com.aeroradar.AeroRadar.automation.websocket.InterceptedFrame;
import com.aeroradar.AeroRadar.automation.websocket.MathematicalStateMutator;
import com.aeroradar.AeroRadar.automation.websocket.InterceptionMode;
import com.aeroradar.AeroRadar.automation.websocket.DelayedFrame;
import com.aeroradar.AeroRadar.automation.websocket.RadarWebSocketInterceptor;
import com.aeroradar.AeroRadar.simulation.AircraftSimulationService;
import com.aeroradar.AeroRadar.websocket.RadarSessionManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "aeroradar.simulation.scheduling-enabled=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WebSocketInterceptionTest {
    private static final List<String> IDS = List.of("AR-01", "AR-02", "AR-03", "AR-04", "AR-05", "AR-06");
    private static final List<Integer> GRAY = List.of(156, 163, 175, 255);
    private static final List<Integer> GREEN = List.of(55, 229, 138, 255);

    @LocalServerPort int port;
    @Autowired AircraftSimulationService simulation;
    @Autowired RadarSessionManager sessions;
    @Autowired ObjectMapper json;

    private Playwright playwright;
    private Browser browser;

    @BeforeAll
    void launchChromium() {
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    @BeforeEach
    void resetSimulation() {
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
        simulation.reset();
    }

    @AfterAll
    void closeChromium() {
        try {
            if (browser != null) browser.close();
        } finally {
            if (playwright != null) playwright.close();
        }
    }

    @Test
    void routesAnUnmodifiedSnapshotAndCompleteRoundRobinIntoTheRealDashboard() throws Exception {
        List<InterceptedFrame> observed = new ArrayList<>();
        List<String> pageErrors = new ArrayList<>();
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = newObservedPage(context);
            page.onPageError(pageErrors::add);
            try (var interception = new RadarWebSocketInterceptor(page, dashboard(), 16, observed::add)) {
                assertEquals("about:blank", page.url());
                openDashboard(page);
                assertThat(page.locator("#loading")).hasText("6");
                assertEquals(1, interception.statistics().forwarded());
                assertEquals(1, sessions.activeSessions());
                assertEquals(List.of(GRAY, GRAY, GRAY, GRAY, GRAY, GRAY), pixelSamples(page));

                for (int index = 0; index < IDS.size(); index++) sessions.advanceTick();
                assertThat(page.locator("#active")).hasText("6");
                assertThat(page.locator("#rejected")).hasText("0");
                assertThat(page.locator("#roster tr:visible")).hasCount(6);
                List<InterceptedFrame> frames = interception.frames();
                assertEquals(frames, observed);
                assertEquals(LongStream.rangeClosed(1, 7).boxed().toList(),
                        frames.stream().map(frame -> frame.metadata().sequenceNumber()).toList());
                assertEquals(LongStream.rangeClosed(1, 7).boxed().toList(),
                        frames.stream().map(InterceptedFrame::index).toList());
                assertEquals(1, frames.stream().map(InterceptedFrame::connectionId).distinct().count());
                assertEquals(1, frames.stream().map(frame -> frame.metadata().streamId()).distinct().count());
                assertEquals(frames.stream().map(InterceptedFrame::rawJson).toList(), browserFrames(page));
                for (InterceptedFrame frame : frames) {
                    assertEquals(InterceptedFrame.ForwardingStatus.FORWARDED, frame.forwardingStatus());
                    assertTrue(frame.forwardingNanos() - frame.interceptedNanos() >= 0);
                }

                InterceptedFrame initial = frames.getFirst();
                assertEquals("SNAPSHOT", initial.metadata().messageType());
                JsonNode roster = json.readTree(initial.rawJson()).at("/payload/aircraft");
                assertEquals(IDS.size(), roster.size());
                for (int index = 0; index < IDS.size(); index++) {
                    JsonNode aircraft = roster.get(index);
                    assertEquals(IDS.get(index), aircraft.path("aircraftId").asText());
                    assertEquals("LOADING", aircraft.path("status").asText());
                    assertCanonicalAltitude(aircraft);
                    InterceptedFrame update = frames.get(index + 1);
                    JsonNode updated = json.readTree(update.rawJson()).at("/payload/aircraft");
                    assertEquals("AIRCRAFT_UPDATE", update.metadata().messageType());
                    assertEquals(IDS.get(index), update.metadata().aircraftId());
                    assertEquals("ACTIVE", updated.path("status").asText());
                    assertCanonicalAltitude(updated);
                }
                assertEquals(List.of(GREEN, GREEN, GREEN, GREEN, GREEN, GREEN), pixelSamples(page));

                var stats = interception.statistics();
                assertEquals(7, stats.intercepted());
                assertEquals(7, stats.forwarded());
                assertEquals(1, stats.snapshots());
                assertEquals(6, stats.aircraftUpdates());
                assertEquals(0, stats.parsingFailures());
                assertEquals(0, stats.duplicateOrOutdated());
                assertEquals(0, stats.missingSequences());
                assertEquals(0, stats.streamMismatches());
                assertEquals(0, stats.forwardingFailures());
                assertEquals(0, stats.closedBeforeForwarding());
                assertTrue(stats.minimumForwardingNanos() >= 0);
                assertTrue(stats.maximumForwardingNanos() >= stats.minimumForwardingNanos());
                assertTrue(pageErrors.isEmpty(), pageErrors.toString());
                System.out.println("PHASE5_SNAPSHOT=" + initial.rawJson());
                System.out.println("PHASE5_UPDATE=" + frames.get(1).rawJson());
                System.out.println("PHASE5_STATS=" + stats);
            }
            assertTrue(page.isClosed());
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void reconnectsWithANewStreamAndKeepsThePriorConnectionSeparate() {
        try (BrowserContext context = browser.newContext()) {
            Page page = newObservedPage(context);
            try (var interception = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                sessions.advanceTick();
                assertThat(page.locator("#active")).hasText("1");
                page.evaluate("window.phase5Sockets[0].close(4001, 'Controlled reconnect')");
                assertThat(page.locator("#reconnections")).hasText("1");
                assertThat(page.locator("#loading")).hasText("6");
                assertEquals(List.of(GRAY, GRAY, GRAY, GRAY, GRAY, GRAY), pixelSamples(page));
                sessions.advanceTick();
                assertThat(page.locator("#active")).hasText("1");

                var frames = interception.frames();
                assertEquals(List.of(1L, 2L, 1L, 2L), frames.stream().map(f -> f.metadata().sequenceNumber()).toList());
                assertEquals(List.of(1L, 1L, 2L, 2L), frames.stream().map(InterceptedFrame::connectionId).toList());
                assertEquals("SNAPSHOT", frames.get(2).metadata().messageType());
                assertEquals("AR-02", frames.get(3).metadata().aircraftId());
                assertEquals(frames.getFirst().metadata().streamId(), frames.get(1).metadata().streamId());
                assertEquals(frames.get(2).metadata().streamId(), frames.get(3).metadata().streamId());
                assertNotEquals(frames.getFirst().metadata().streamId(), frames.get(2).metadata().streamId());
                assertEquals(frames.stream().map(InterceptedFrame::rawJson).toList(), browserFrames(page));
                assertEquals(2, interception.statistics().connectionsOpened());
                assertEquals(1, interception.statistics().connectionsClosed());
                assertEquals(0, interception.statistics().streamMismatches());
                var retired = interception.connectionEvents().get(1);
                assertEquals(RadarWebSocketInterceptor.ConnectionEventType.CLOSED, retired.type());
                assertEquals(RadarWebSocketInterceptor.CloseOrigin.BROWSER, retired.closeOrigin());
                assertEquals(4001, retired.closeCode());
                assertEquals(frames.getFirst().metadata().streamId(), retired.streamId());
                System.out.println("PHASE5_RECONNECT=" + interception.connectionEvents());
            }
        }
    }

    @Test
    void leavesOtherUrlsUnroutedAndPreservesTheServersReadOnlyPolicy() {
        try (BrowserContext context = browser.newContext()) {
            Page page = newObservedPage(context);
            try (var interception = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                page.evaluate("""
                        () => {
                            const socket = new WebSocket(window.phase5Sockets[0].url + '?outside=route');
                            let type;
                            socket.addEventListener('message', event => {
                                type = JSON.parse(event.data).type;
                                socket.close(1000, 'Probe complete');
                            }, {once: true});
                            socket.addEventListener('close', () => { window.phase5Probe = type ?? 'closed without a frame'; },
                                {once: true});
                            socket.addEventListener('error', () => { window.phase5Probe = 'socket error'; }, {once: true});
                        }
                        """);
                page.waitForFunction("() => window.phase5Probe !== undefined");
                assertEquals("SNAPSHOT", page.evaluate("window.phase5Probe"));
                assertEquals(1, interception.statistics().connectionsOpened());
                assertEquals(1, interception.statistics().intercepted());
                // A browser write here exercises the existing read-only policy on this local server.
                page.evaluate("window.phase5Sockets[0].send('{}')");
                assertThat(page.locator("#diagnostics").getByText("Websocket disconnected · close 1008")).isVisible();
                assertThat(page.locator("#reconnections")).hasText("1");
                var closed = interception.connectionEvents().get(1);
                assertEquals(RadarWebSocketInterceptor.CloseOrigin.SERVER, closed.closeOrigin());
                assertEquals(1008, closed.closeCode());
                assertEquals(2, interception.statistics().snapshots());
                assertEquals(0, interception.statistics().aircraftUpdates());
            }
        }
    }

    @Test
    void boundsDiagnosticsAndClosesThePageAndItsUpstreamSocket() throws Exception {
        try (BrowserContext context = browser.newContext()) {
            Page page = newObservedPage(context);
            var interception = new RadarWebSocketInterceptor(page, dashboard(), 3, frame -> {});
            try (interception) {
                openDashboard(page);
                for (int index = 0; index < 8; index++) sessions.advanceTick();
                assertThat(page.locator("#sequence")).hasText("9");
                assertEquals(List.of(7L, 8L, 9L), interception.frames().stream().map(InterceptedFrame::index).toList());
                assertEquals(9, interception.statistics().intercepted());
                assertEquals(9, interception.statistics().forwarded());
                try (var background = Executors.newSingleThreadExecutor()) {
                    assertTrue(background.submit(() -> {
                        assertThrows(IllegalStateException.class, interception::statistics);
                        return true;
                    }).get(5, TimeUnit.SECONDS));
                }
            }
            interception.close();
            assertTrue(page.isClosed());
            assertEquals(1, interception.statistics().connectionsClosed());
            assertEquals(RadarWebSocketInterceptor.CloseOrigin.INTERCEPTOR,
                    interception.connectionEvents().getLast().closeOrigin());
            await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void releasesAnActiveRouteWhenThePageOrBrowserContextCloses(boolean closeContext) {
        try (BrowserContext context = browser.newContext()) {
            Page page = newObservedPage(context);
            try (var interception = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                assertEquals(1, sessions.activeSessions());
                if (closeContext) {
                    context.close();
                } else {
                    page.close();
                }
                assertTrue(page.isClosed());
                assertEquals(1, interception.statistics().connectionsClosed());
                assertEquals(RadarWebSocketInterceptor.CloseOrigin.PAGE,
                        interception.connectionEvents().getLast().closeOrigin());
            }
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void delaysSevenRealFramesAndPreservesBrowserBytesAndRendering() {
        try (BrowserContext context = browser.newContext()) {
            Page page = newObservedPage(context);
            try (var route = new RadarWebSocketInterceptor(page, dashboard(), InterceptionMode.FIBONACCI_DELAY)) {
                assertEquals(200, page.navigate(dashboard().toString()).status());
                route.await(() -> route.statistics().intercepted() == 1, Duration.ofSeconds(5));
                assertEquals(0, route.statistics().forwarded());
                for (int index = 0; index < IDS.size(); index++) sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() >= 1, Duration.ofSeconds(4));
                page.waitForFunction("() => window.phase5SnapshotPixels != null");
                assertEquals(List.of(GRAY, GRAY, GRAY, GRAY, GRAY, GRAY),
                        page.evaluate("window.phase5SnapshotPixels"));
                route.await(() -> route.statistics().forwarded() == 7, Duration.ofSeconds(12));
                assertThat(page.locator("#active")).hasText("6");
                assertEquals(List.of(GREEN, GREEN, GREEN, GREEN, GREEN, GREEN), pixelSamples(page));
                assertEquals(route.frames().stream().map(InterceptedFrame::rawJson).toList(), browserFrames(page));
                assertEquals(LongStream.rangeClosed(1, 7).boxed().toList(),
                        route.frames().stream().map(frame -> frame.metadata().sequenceNumber()).toList());
                assertEquals(List.of(1000L, 1000L, 2000L, 3000L, 5000L, 8000L, 8000L),
                        route.delayedFrames().stream().map(DelayedFrame::configuredDelayMillis).toList());
                assertEquals(7, route.delayStatistics().highWaterMark());
                for (DelayedFrame delay : route.delayedFrames()) {
                    assertTrue(delay.overshootNanos() >= 0, delay.toString());
                    System.out.printf(java.util.Locale.ROOT, "PHASE6 | %d | %d | %.3f | %.3f | %d |%n",
                            delay.connectionIndex(), delay.configuredDelayMillis(), delay.elapsedNanos() / 1e6,
                            delay.overshootNanos() / 1e6, delay.queueDepth());
                }
            }
            assertTrue(page.isClosed());
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void recordsOverflowAndCancelsOldFramesBeforeResettingFibonacciIndexOnReconnect() {
        try (BrowserContext context = browser.newContext()) {
            Page page = newObservedPage(context);
            try (var route = new RadarWebSocketInterceptor(page, dashboard(), 16, frame -> {},
                    InterceptionMode.FIBONACCI_DELAY, 2)) {
                assertEquals(200, page.navigate(dashboard().toString()).status());
                route.await(() -> route.statistics().intercepted() == 1, Duration.ofSeconds(5));
                sessions.advanceTick();
                sessions.advanceTick();
                route.await(() -> route.delayStatistics().overflows() == 1, Duration.ofSeconds(5));
                assertEquals(InterceptedFrame.ForwardingStatus.OVERFLOW, route.frames().getFirst().forwardingStatus());
                page.evaluate("window.phase5Sockets[0].close(4001, 'Cancel pending frames')");
                route.await(() -> route.statistics().connectionsClosed() == 1, Duration.ofSeconds(5));
                assertEquals(2, route.delayStatistics().cancelled());
                route.await(() -> route.statistics().forwarded() == 1, Duration.ofSeconds(8));
                assertThat(page.locator("#sequence")).hasText("1");
                var fresh = route.delayedFrames().getLast();
                assertEquals(1, fresh.connectionIndex());
                assertEquals(1000, fresh.configuredDelayMillis());
                assertNotEquals(route.frames().getFirst().connectionId(), fresh.frame().connectionId());
                assertNotEquals(route.frames().getFirst().metadata().streamId(), fresh.frame().metadata().streamId());
                assertEquals(List.of(fresh.frame().rawJson()), browserFrames(page));
            }
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void detectsTheMovingCoreFromDelayedCanvasPixelsAtDeviceScaleAndAfterScroll() {
        var viewport = new Browser.NewContextOptions().setViewportSize(1440, 960).setDeviceScaleFactor(2);
        try (BrowserContext context = browser.newContext(viewport)) {
            Page page = newObservedPage(context);
            var detector = new CanvasPixelDetector(page, 960, 640);
            try (var route = new RadarWebSocketInterceptor(page, dashboard(), InterceptionMode.FIBONACCI_DELAY)) {
                assertEquals(200, page.navigate(dashboard().toString()).status());
                page.addStyleTag(new Page.AddStyleTagOptions().setContent("body { min-height: 1800px; }"));
                page.evaluate("window.scrollTo(0, 40)");
                detector.start();
                route.await(() -> route.statistics().forwarded() == 1, Duration.ofSeconds(5));
                page.waitForFunction("() => window.phase5SnapshotPixels != null");
                sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 2, Duration.ofSeconds(5));
                var target = detector.await(Duration.ofSeconds(3));
                assertTrue(target.containsKey("validatedAt"), target.toString());
                var mark = CanvasPixelDetector.map(target.get("mark"));
                var gray = CanvasPixelDetector.map(target.get("loading"));
                var rect = CanvasPixelDetector.map(target.get("rect"));
                var paint = CanvasPixelDetector.map(target.get("paint"));
                assertEquals("green", mark.get("kind"));
                assertEquals("gray", gray.get("kind"));
                assertEquals(2, ((Number) paint.get("sequenceNumber")).intValue());
                assertEquals(2.0, ((Number) rect.get("dpr")).doubleValue());
                // Only the assertions use independently observed aircraft coordinates.
                double wireX = ((Number) page.evaluate("window.phase5Aircraft.get('AR-01').x")).doubleValue();
                assertEquals(wireX, ((Number) target.get("logicalX")).doubleValue(), 1);
                assertEquals(120, ((Number) target.get("logicalY")).doubleValue(), 1);
                assertTrue(((Number) mark.get("bx")).doubleValue() > ((Number) gray.get("bx")).doubleValue());
                page.screenshot(new Page.ScreenshotOptions().setPath(java.nio.file.Path.of("target/pixel-detection.png")));
                System.out.println("PHASE7 " + target);

                page.evaluate("window.scrollBy(0, 30)");
                var rescrolled = detector.revalidate(target, Duration.ofSeconds(10));
                assertTrue(rescrolled.containsKey("validatedAt"), rescrolled.toString());
                assertEquals(((Number) target.get("y")).doubleValue() - 30,
                        ((Number) rescrolled.get("y")).doubleValue(), 0.2);
                assertEquals("STALE_DETECTION", detector.revalidate(target, Duration.ZERO).get("failure"));

                page.setViewportSize(1120, 820);
                page.waitForFunction("previous => document.querySelector('#radar').width !== previous", rect.get("bw"));
                assertEquals("OUTDATED_GEOMETRY",
                        detector.revalidate(rescrolled, Duration.ofSeconds(10)).get("failure"));
                page.locator("#radar").evaluate("canvas => { canvas.style.display = 'none'; }");
                assertEquals("ZERO_SIZE_CANVAS", detector.revalidate(target, Duration.ofSeconds(10)).get("failure"));
                page.locator("#radar").evaluate("canvas => canvas.remove()");
                assertEquals("MISSING_CANVAS", detector.revalidate(target, Duration.ofSeconds(10)).get("failure"));
                detector.stop();
            }
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void classifiesPixelComponentsAndTimesOutWithoutARealTransition() {
        try (BrowserContext context = browser.newContext()) {
            Page page = context.newPage();
            var detector = new CanvasPixelDetector(page, 960, 640);
            try (var route = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                detector.start();
                assertEquals("NO_GRAY_TO_ACTIVE_TRANSITION", detector.await(Duration.ofMillis(250)).get("failure"));
                assertEquals(List.of(true, false, false, true, 15, 20, 2, true), page.evaluate("""
                        () => {
                            const canvas = document.createElement('canvas');
                            canvas.width = 100;
                            canvas.height = 60;
                            const ctx = canvas.getContext('2d');
                            const draw = (x, y, radius, fill) => {
                                ctx.fillStyle = fill;
                                ctx.beginPath();
                                ctx.arc(x, y, radius, 0, 2 * Math.PI);
                                ctx.fill();
                            };
                            draw(15, 20, 5, '#9CA3AF');
                            draw(36, 40, 5, '#37E58A');
                            draw(50, 20, 5, '#F5CF45');
                            draw(62, 20, 5, '#FB5C66');
                            draw(70, 20, 1, '#37E58A');
                            draw(82, 40, 5, '#37E58A');
                            draw(88, 40, 5, '#37E58A');
                            const pixels = ctx.getImageData(0, 0, 100, 60).data;
                            const {markers, ambiguous} = radarPixels.clusters(pixels, 100, 60, 1, 1);
                            const gray = markers.find(marker => marker.kind === 'gray');
                            return [
                                radarPixels.color([170, 163, 175, 255], 0, [156, 163, 175]),
                                radarPixels.color([171, 163, 175, 255], 0, [156, 163, 175]),
                                radarPixels.color([156, 163, 175, 200], 0, [156, 163, 175]),
                                !!gray, gray.bx, gray.by, markers.length, ambiguous
                            ];
                        }
                        """));
                detector.stop();
            }
        }
    }

    @Test
    void repeatsTrustedPixelDrivenHoverDragAndSeparateConfirmation() throws Exception {
        var attempts = new ArrayList<PrecisionMouseController.Attempt>();
        for (int trial = 0; trial < 8; trial++) {
            if (trial > 0) resetSimulation();
            var mode = trial == 4 ? InterceptionMode.FIBONACCI_DELAY : InterceptionMode.PASS_THROUGH;
            try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
                Page page = newObservedPage(context);
                var detector = new CanvasPixelDetector(page, 960, 640);
                var pointer = new PrecisionMouseController(page, detector);
                try (var route = new RadarWebSocketInterceptor(page, dashboard(), mode)) {
                    page.navigate(dashboard().toString());
                    if (trial % 2 == 1) page.setViewportSize(1200, 900);
                    detector.start();
                    route.await(() -> route.statistics().forwarded() == 1, Duration.ofSeconds(5));
                    page.waitForFunction("() => window.phase5SnapshotPixels != null");
                    // Ensure the detector observed the gray frame before allowing the first update.
                    page.waitForFunction("() => window.radarPixels.hasGray()");
                    sessions.advanceTick();
                    route.await(() -> route.statistics().forwarded() == 2, Duration.ofSeconds(5));
                    var target = detector.await(Duration.ofSeconds(3));
                    PrecisionMouseController.Attempt attempt;
                    if (target.containsKey("failure")) {
                        attempt = new PrecisionMouseController.Attempt(target.get("failure").toString(),
                                target, List.of(), null, null, null, null);
                    } else {
                        // Start with a neutral real pointer position before validating the attempt's target.
                        page.mouse().move(1, 1);
                        attempt = pointer.confirm(target);
                    }
                    attempts.add(attempt);
                    System.out.printf(java.util.Locale.ROOT, "PHASE8 %d %s %s dx=%s dy=%s%n",
                            trial + 1, attempt.outcome(), attempt.elapsedMillis(), attempt.dragX(), attempt.dragY());
                    if (attempt.successful() || "TIMING_VIOLATION".equals(attempt.outcome())) {
                        assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
                        assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
                        assertThat(page.locator("#diagnostics")).containsText("Tracking confirmed");
                        assertEquals("AR-01", attempt.aircraftId());
                        assertEquals(15, attempt.dragX(), 1);
                        assertEquals(0, attempt.dragY(), 1);
                        var update = json.readTree(route.frames().getLast().rawJson()).at("/payload/aircraft");
                        assertThat(page.locator("#altitude")).hasText("35,000 ft");
                        assertThat(page.locator("#heading")).hasText(String.format(java.util.Locale.ROOT, "%03d\u00B0", update.get("heading").asInt()));
                        assertThat(page.locator("#speed")).hasText(update.get("speed").asText() + " kt");
                        assertThat(page.locator("#coordinate-x")).hasText(update.get("x").asText());
                        assertThat(page.locator("#coordinate-y")).hasText("120");
                        page.mouse().move(1, 1);
                        assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
                        if (mode == InterceptionMode.FIBONACCI_DELAY) {
                            page.screenshot(new Page.ScreenshotOptions().setPath(
                                    java.nio.file.Path.of("target/precision-tracking.png")));
                            System.out.println("PHASE8_TRACE " + attempt);
                        }
                        if (trial == 1) {
                            for (int index = 0; index < IDS.size(); index++) sessions.advanceTick();
                            assertThat(page.locator("#sequence")).hasText("8");
                            assertThat(page.locator("#aircraft-sequence")).hasText("8");
                            assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
                        }
                    } else {
                        System.out.println("PHASE8_TRACE " + attempt);
                    }
                }
            }
        }
        assertEquals(8, attempts.stream().filter(PrecisionMouseController.Attempt::successful).count(), attempts.toString());
    }

    @Test
    void opensOnResizedGeometryAndRecoversWithAFreshScrolledCanvasPaint() {
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = newObservedPage(context);
            var detector = new CanvasPixelDetector(page, 960, 640);
            var pointer = new PrecisionMouseController(page, detector);
            try (var route = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                var target = detectFirstUpdate(page, detector);
                page.addStyleTag(new Page.AddStyleTagOptions().setContent("body { min-height: 1800px; }"));
                page.setViewportSize(1320, 960);
                page.evaluate("window.scrollTo(0, 35)");
                page.waitForFunction("prior => document.querySelector('#radar').width !== prior",
                        CanvasPixelDetector.map(target.get("rect")).get("bw"));

                var breaker = new TrackingCircuitBreaker(1, 2);
                var recovered = new TrackingRecovery(breaker, detector, pointer).confirm(target, Duration.ofSeconds(3));
                System.out.println("PHASE9_TRANSITIONS " + breaker.transitions());
                System.out.println("PHASE9_RECOVERY " + recovered);
                assertEquals("OUTDATED_GEOMETRY", recovered.attempts().getFirst().outcome());
                assertTrue(recovered.attempts().getFirst().events().isEmpty());
                assertNull(recovered.terminalReason());
                assertEquals(TrackingCircuitBreaker.State.CLOSED, breaker.state());
                assertTrue(recovered.attempts().getLast().successful(), recovered.toString());
                assertEquals("AR-01", recovered.attempts().getLast().aircraftId());
                assertNotEquals(target.get("rect"), recovered.attempts().getLast().target().get("rect"));
                assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
                assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
                page.screenshot(new Page.ScreenshotOptions().setPath(java.nio.file.Path.of("target/tracking-recovery.png")));
            }
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void refusesAnObsoleteCandidateAfterRealWebSocketReconnect() {
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = newObservedPage(context);
            var detector = new CanvasPixelDetector(page, 960, 640);
            var pointer = new PrecisionMouseController(page, detector);
            try (var route = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                var target = detectFirstUpdate(page, detector);
                page.evaluate("window.phase5Sockets[0].close(4001, 'Replace candidate stream')");
                route.await(() -> route.statistics().connectionsOpened() == 2, Duration.ofSeconds(5));
                assertThat(page.locator("#sequence")).hasText("1");
                assertEquals("STALE_STREAM", detector.revalidate(target, Duration.ofSeconds(5)).get("failure"));
                var breaker = new TrackingCircuitBreaker(1, 2);
                breaker.failed("RECONNECTING", true);
                var retired = new TrackingRecovery(breaker, detector, pointer).confirm(target, Duration.ofSeconds(2));
                assertEquals("STALE_STREAM", retired.terminalReason());
                assertTrue(retired.attempts().isEmpty());
                assertThat(page.locator("#track-mode")).hasText("No target");
            }
        }
    }

    @Test
    void rejectsMovementDuringTheGestureAndWaitsForANewerPaint() {
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = context.newPage();
            var detector = new CanvasPixelDetector(page, 960, 640);
            var pointer = new PrecisionMouseController(page, detector);
            try (var route = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                var target = detectFirstUpdate(page, detector);
                assertEquals("FRESH_PAINT_REQUIRED", detector.awaitRecovery(target, Duration.ofMillis(150)).get("failure"));
                page.mouse().move(1, 1);
                // Independently show that the original result cannot meet a zero-age freshness policy.
                assertEquals("STALE_DETECTION", detector.revalidate(target, Duration.ZERO).get("failure"));
                var fresh = detector.revalidate(target, Duration.ofSeconds(2));
                var deviated = pointer.confirm(fresh, () -> {
                    for (int tick = 0; tick < IDS.size(); tick++) sessions.advanceTick();
                    assertThat(page.locator("#sequence")).hasText("8");
                });
                assertEquals("TARGET_MOVED", deviated.outcome(), deviated.toString());
                assertTrue(deviated.events().stream().noneMatch(event -> "confirmation-click".equals(event.get("type"))));
                page.mouse().move(1, 1);
                var breaker = new TrackingCircuitBreaker(1, 2);
                breaker.failed(deviated.outcome(), true);
                var recovered = new TrackingRecovery(breaker, detector, pointer).confirm(target, Duration.ofSeconds(3));
                System.out.println("PHASE9_MOVEMENT " + deviated.outcome() + " " + recovered + " " + breaker.transitions());
                assertNull(recovered.terminalReason());
                assertTrue(recovered.attempts().getLast().successful(), recovered.toString());
                assertEquals("AR-01", recovered.attempts().getLast().aircraftId());
                assertTrue(PrecisionMouseController.number(recovered.attempts().getLast().target(), "x")
                        > PrecisionMouseController.number(target, "x"));
            }
        }
    }

    @Test
    void recoversExpiredPixelValidationWithoutAGeometryChange() {
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = context.newPage();
            var detector = new CanvasPixelDetector(page, 960, 640);
            var pointer = new PrecisionMouseController(page, detector);
            try (var route = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                var target = detectFirstUpdate(page, detector);
                page.waitForFunction("validatedAt => performance.now() - validatedAt > 250",
                        target.get("validatedAt"));
                var expired = pointer.confirm(target);
                assertEquals("STALE_DETECTION", expired.outcome());
                assertTrue(expired.events().isEmpty());

                var breaker = new TrackingCircuitBreaker(1, 2);
                breaker.failed(expired.outcome(), true);
                sessions.advanceTick();
                var recovered = new TrackingRecovery(breaker, detector, pointer).confirm(target, Duration.ofSeconds(3));
                var probe = recovered.attempts().getLast();
                assertTrue(probe.successful(), recovered.toString());
                assertEquals("AR-01", probe.aircraftId());
                assertEquals(target.get("rect"), probe.target().get("rect"));
                assertNotEquals(target.get("paint"), probe.target().get("paint"));
                assertEquals(TrackingCircuitBreaker.State.CLOSED, breaker.state());
            }
        }
    }

    private Map<String, Object> detectFirstUpdate(Page page, CanvasPixelDetector detector) {
        detector.start();
        page.waitForFunction("() => window.radarPixels.hasGray()");
        sessions.advanceTick();
        var target = detector.await(Duration.ofSeconds(4));
        assertTrue(target.containsKey("validatedAt"), target.toString());
        return target;
    }

    @Test
    void interruptedRealPointerPressReleasesWithoutConfirmingOrChangingTheOffset() {
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = context.newPage();
            page.addInitScript("""
                    window.cleanupEvents = [];
                    document.addEventListener('pointerup', event => window.cleanupEvents.push({
                        trusted: event.isTrusted, buttons: event.buttons, id: event.pointerId
                    }));
                    """);
            var detector = new CanvasPixelDetector(page, 960, 640);
            var pointer = new PrecisionMouseController(page, detector);
            try (var route = new RadarWebSocketInterceptor(page, dashboard())) {
                openDashboard(page);
                var target = detectFirstUpdate(page, detector);
                var failed = pointer.confirm(target, () -> {
                    throw new com.microsoft.playwright.PlaywrightException("Controlled interruption after real press");
                });
                assertEquals("INPUT_FAILED", failed.outcome());
                assertTrue(failed.events().stream().anyMatch(event -> "pointer-down".equals(event.get("type"))));
                assertTrue(failed.events().stream().noneMatch(event -> "confirmation-click".equals(event.get("type"))));
                assertEquals(0.0, failed.dragX());
                assertEquals(0.0, failed.dragY());
                assertEquals(Boolean.TRUE, page.evaluate("""
                        () => {
                            const event = cleanupEvents.at(-1);
                            return event.trusted && event.buttons === 0 &&
                                !document.querySelector('#radar').hasPointerCapture(event.id);
                        }
                        """));
                assertThat(page.locator("#track-mode")).not().hasText("Tracking confirmed");
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"fractional,35000.75", "scientific,1e+7", "leading-zero,035000"})
    void rejectsRealMathematicalMutationsAndPreservesTheAcceptedTrack(String mutationId, String invalid) throws Exception {
        var selectedStream = new java.util.concurrent.atomic.AtomicReference<String>();
        var mode = "fractional".equals(mutationId) ? InterceptionMode.FIBONACCI_DELAY : InterceptionMode.PASS_THROUGH;
        var mutator = new MathematicalStateMutator(mutationId,
                metadata -> metadata.streamId().equals(selectedStream.get()) && metadata.sequenceNumber() == 8
                        && "AR-01".equals(metadata.aircraftId()),
                com.fasterxml.jackson.databind.node.TextNode.valueOf(invalid));
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = newObservedPage(context);
            var pageErrors = new ArrayList<String>();
            page.onPageError(pageErrors::add);
            observeDiagnostics(page);
            try (var route = new RadarWebSocketInterceptor(page, dashboard(), 64, frame -> {}, mode, 64, mutator)) {
                page.navigate(dashboard().toString());
                route.await(() -> route.statistics().forwarded() == 1, Duration.ofSeconds(5));
                assertThat(page.locator("#sequence")).hasText("1");
                selectedStream.set(route.frames().getFirst().metadata().streamId());
                sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 2, Duration.ofSeconds(5));
                assertThat(page.locator("#sequence")).hasText("2");

                page.getByRole(com.microsoft.playwright.options.AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName("AERO01")).click();
                assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
                var before = trackFields(page);
                var previousAircraft = page.evaluate("window.phase5Aircraft.get('AR-01')");
                for (int index = 0; index < IDS.size(); index++) sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 8, Duration.ofSeconds(12));
                assertThat(page.locator("#sequence")).hasText("8");
                assertThat(page.locator("#aircraft-status")).hasAttribute("data-status", "ERROR");
                assertThat(page.locator("#aircraft-status")).hasAttribute("title", "INVALID_ALTITUDE_FORMAT");
                assertThat(page.locator("#rejected")).hasText("1");
                assertThat(page.locator("#active")).hasText("5");
                assertThat(page.locator("#roster tr[data-aircraft-id='AR-01']")).containsText("35,000 ft");
                assertEquals(before, trackFields(page), "Any field change is silent corruption");
                assertEquals(List.of(List.of(251, 92, 102, 255)), page.locator("#radar").evaluate(
                        "(canvas, previous) => sampleCenters(canvas, [previous])", previousAircraft));
                var error = CanvasPixelDetector.map(page.evaluate("""
                        window.mutationDiagnostics.find(event => event.type === 'aircraft-state-rejected')
                        """));
                assertEquals(invalid, error.get("receivedValue"));
                assertEquals("INVALID_ALTITUDE_FORMAT", error.get("code"));
                assertEquals("altitude", error.get("field"));
                assertEquals("AR-01", error.get("aircraftId"));
                assertEquals(8, error.get("sequenceNumber"));
                assertEquals(2, error.get("lastAcceptedSequenceNumber"));
                assertEquals(selectedStream.get(), error.get("streamId"));

                var mutation = route.mutations().getFirst();
                assertEquals(1, route.mutations().size());
                assertEquals("35000", mutation.change().originalValue().asText());
                assertEquals(invalid, mutation.change().replacementValue().asText());
                assertEquals(mutation.change().replacement(), browserFrames(page).get(7));
                var reverted = json.readTree(mutation.change().replacement());
                ((com.fasterxml.jackson.databind.node.ObjectNode) reverted.at("/payload/aircraft"))
                        .set("altitude", mutation.change().originalValue());
                assertEquals(json.readTree(mutation.frame().rawJson()), reverted);
                if (mode == InterceptionMode.FIBONACCI_DELAY) {
                    assertTrue(route.delayedFrames().getLast().elapsedNanos() >= Duration.ofSeconds(8).toNanos());
                    page.screenshot(new Page.ScreenshotOptions().setFullPage(true)
                            .setPath(java.nio.file.Path.of("target/mathematical-rejection.png")));
                }
                for (int index = 0; index < IDS.size(); index++) sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 14, Duration.ofSeconds(12));
                assertThat(page.locator("#sequence")).hasText("14");
                assertThat(page.locator("#aircraft-sequence")).hasText("14");
                assertThat(page.locator("#aircraft-status")).hasAttribute("data-status", "ACTIVE");
                assertThat(page.locator("#active")).hasText("6");
                var after = trackFields(page);
                assertEquals(before.get("altitude"), after.get("altitude"));
                assertNotEquals(before.get("coordinate-x"), after.get("coordinate-x"));
                assertTrue(pageErrors.isEmpty(), pageErrors.toString());
                System.out.println("PHASE10_ORIGINAL " + mutation.frame().rawJson());
                System.out.println("PHASE10_MUTATED " + mutation.change().replacement());
                System.out.println("PHASE10_OUTCOME " + mutationId + " rejected=" + error +
                        " before=" + before + " recovered=" + after);

                if (mode == InterceptionMode.PASS_THROUGH) {
                    page.evaluate("window.phase5Sockets[0].close(4001, 'Check mutation stream scope')");
                    assertThat(page.locator("#reconnections")).hasText("1");
                    assertThat(page.locator("#sequence")).hasText("1");
                    assertNotEquals(selectedStream.get(), route.frames().getLast().metadata().streamId());
                    for (int index = 0; index <= IDS.size(); index++) sessions.advanceTick();
                    assertThat(page.locator("#sequence")).hasText("8");
                    assertEquals(1, route.mutations().size());
                }
            }
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    private static void observeDiagnostics(Page page) {
        page.addInitScript("""
                window.mutationDiagnostics = [];
                document.addEventListener('radar:diagnostic', event => {
                    if (window.mutationDiagnostics.length === 64) window.mutationDiagnostics.shift();
                    window.mutationDiagnostics.push(event.detail);
                });
                """);
    }

    private static Map<String, Object> trackFields(Page page) {
        return CanvasPixelDetector.map(page.evaluate("""
                Object.fromEntries(['aircraft-id', 'callsign', 'altitude', 'heading', 'speed',
                    'coordinate-x', 'coordinate-y', 'aircraft-sequence', 'aircraft-time'].map(id =>
                    [id, document.getElementById(id).textContent]))
                """));
    }

    @Test
    void demonstratesCompleteAeroRadarAssignment() throws Exception {
        var mutator = new MathematicalStateMutator("demo-fractional",
                meta -> meta.sequenceNumber() == 8 && "AR-01".equals(meta.aircraftId()),
                com.fasterxml.jackson.databind.node.TextNode.valueOf("35000.75"));
        var pageErrors = new ArrayList<String>();
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1440, 960))) {
            Page page = newObservedPage(context);
            page.onPageError(pageErrors::add);
            page.onConsoleMessage(message -> {
                if ("error".equals(message.type())) pageErrors.add(message.text());
            });
            observeDiagnostics(page);
            var detector = new CanvasPixelDetector(page, 960, 640);
            var pointer = new PrecisionMouseController(page, detector);
            try (var route = new RadarWebSocketInterceptor(page, dashboard(), 64, frame -> {},
                    InterceptionMode.FIBONACCI_DELAY, 64, mutator)) {
                assertEquals(200, page.navigate(dashboard().toString()).status());
                detector.start();
                route.await(() -> route.statistics().forwarded() == 1, Duration.ofSeconds(5));
                page.waitForFunction("() => window.radarPixels.hasGray()");
                assertThat(page.locator("#loading")).hasText("6");
                evidence(page, "01-delayed-loading");
                page.mouse().move(1, 1);

                sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 2, Duration.ofSeconds(5));
                var target = detector.await(Duration.ofSeconds(3));
                assertTrue(target.containsKey("validatedAt"), target.toString());
                assertEquals("gray", CanvasPixelDetector.map(target.get("loading")).get("kind"));
                assertEquals("green", CanvasPixelDetector.map(target.get("mark")).get("kind"));
                var attempt = pointer.confirm(target);
                System.out.println("ASSIGNMENT_INPUT " + attempt);
                assertTrue(attempt.successful(), attempt.toString());
                assertEquals("AR-01", attempt.aircraftId());
                assertEquals(15.0, attempt.dragX());
                assertEquals(0.0, attempt.dragY());
                assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
                evidence(page, "02-pixel-confirmation");

                page.mouse().move(1, 1);
                page.addStyleTag(new Page.AddStyleTagOptions().setContent("body { min-height: 1800px; }"));
                page.setViewportSize(1320, 960);
                page.evaluate("window.scrollTo(0, 35)");
                page.waitForFunction("prior => document.querySelector('#radar').width !== prior",
                        CanvasPixelDetector.map(target.get("rect")).get("bw"));
                var breaker = new TrackingCircuitBreaker(1, 2);
                var recovery = new TrackingRecovery(breaker, detector, pointer).confirm(target, Duration.ofSeconds(3));
                System.out.println("ASSIGNMENT_BREAKER " + breaker.transitions() + " " + recovery);
                assertEquals("OUTDATED_GEOMETRY", recovery.attempts().getFirst().outcome());
                assertTrue(recovery.attempts().getLast().successful(), recovery.toString());
                assertEquals(TrackingCircuitBreaker.State.CLOSED, breaker.state());
                page.mouse().move(1, 1);
                assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
                evidence(page, "03-recovered-tracking");

                var before = trackFields(page);
                for (int tick = 0; tick < IDS.size(); tick++) sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 8, Duration.ofSeconds(12));
                assertThat(page.locator("#sequence")).hasText("8");
                assertThat(page.locator("#rejected")).hasText("1");
                assertThat(page.locator("#aircraft-status")).hasAttribute("title", "INVALID_ALTITUDE_FORMAT");
                assertEquals(before, trackFields(page));
                assertEquals(1, route.mutations().size());
                assertEquals(route.mutations().getFirst().change().replacement(), browserFrames(page).get(7));
                assertThat(page.locator("#diagnostics")).containsText("INVALID_ALTITUDE_FORMAT");
                evidence(page, "04-structured-rejection");
                System.out.println("ASSIGNMENT_REJECTION " + route.mutations().getFirst() + " preserved=" + before);

                for (int tick = 0; tick < IDS.size(); tick++) sessions.advanceTick();
                route.await(() -> route.statistics().forwarded() == 14, Duration.ofSeconds(12));
                assertThat(page.locator("#aircraft-sequence")).hasText("14");
                assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
                assertThat(page.locator("#aircraft-status")).hasAttribute("data-status", "ACTIVE");
                assertThat(page.locator("#active")).hasText("6");
                assertTrue(pageErrors.isEmpty(), pageErrors.toString());
                assertEquals(0, route.delayStatistics().overflows());
                evidence(page, "05-restored-track");
                System.out.println("ASSIGNMENT_RECOVERED " + trackFields(page) + " " + route.delayStatistics());
            }
            assertTrue(page.isClosed());
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    private static void evidence(Page page, String name) {
        page.screenshot(new Page.ScreenshotOptions().setFullPage(true)
                .setPath(java.nio.file.Path.of("target", "assignment-evidence", name + ".png")));
    }

    private Page newObservedPage(BrowserContext context) {
        Page page = context.newPage();
        page.setDefaultTimeout(6_000);
        // Observe events delivered to the app-facing socket, independently of Playwright route diagnostics.
        page.addInitScript("""
                (() => {
                    window.sampleCenters = (canvas, aircraft) => {
                        const {width, height} = canvas.getBoundingClientRect();
                        const scale = Math.min(width / 960, height / 640);
                        const context = canvas.getContext('2d');
                        return aircraft.map(({x, y}) => {
                            const pixelX = ((width - 960 * scale) / 2 + x * scale) * canvas.width / width;
                            const pixelY = ((height - 640 * scale) / 2 + y * scale) * canvas.height / height;
                            return Array.from(context.getImageData(Math.floor(pixelX), Math.floor(pixelY), 1, 1).data);
                        });
                    };
                    const endpoint = new URL('/ws/radar', location.href);
                    endpoint.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
                    const observed = new WeakSet();
                    const addListener = EventTarget.prototype.addEventListener;
                    window.phase5Sockets = [];
                    window.phase5Frames = [];
                    window.phase5Aircraft = new Map();
                    document.addEventListener('radar:frame', event => {
                        if (!event.detail.snapshot) return;
                        const snapshot = window.phase5Frames.map(raw => JSON.parse(raw))
                            .find(frame => frame.type === 'SNAPSHOT' && frame.streamId === event.detail.streamId);
                        if (snapshot) window.phase5SnapshotPixels = sampleCenters(
                            document.querySelector('#radar'), snapshot.payload.aircraft);
                    });
                    EventTarget.prototype.addEventListener = function(type, listener, options) {
                        if (type === 'message' && this.url === endpoint.href && !observed.has(this)) {
                            observed.add(this);
                            if (window.phase5Sockets.length === 16) window.phase5Sockets.shift();
                            window.phase5Sockets.push(this);
                            addListener.call(this, 'message', event => {
                                if (window.phase5Frames.length === 64) window.phase5Frames.shift();
                                window.phase5Frames.push(event.data);
                                const message = JSON.parse(event.data);
                                if (message.type === 'SNAPSHOT') window.phase5Aircraft.clear();
                                const data = message.type === 'SNAPSHOT' ? message.payload.aircraft : [message.payload.aircraft];
                                for (const aircraft of data) window.phase5Aircraft.set(aircraft.aircraftId, aircraft);
                            });
                        }
                        return addListener.call(this, type, listener, options);
                    };
                })();
                """);
        return page;
    }

    private void openDashboard(Page page) {
        assertEquals(200, page.navigate(dashboard().toString()).status());
        assertThat(page.locator("#loading")).hasText("6");
        assertThat(page.locator("#sequence")).hasText("1");
    }

    private URI dashboard() {
        return URI.create("http://127.0.0.1:" + port + "/");
    }

    private static List<?> browserFrames(Page page) {
        return (List<?>) page.evaluate("window.phase5Frames");
    }

    private static List<?> pixelSamples(Page page) {
        return (List<?>) page.locator("#radar").evaluate("""
                canvas => {
                    return sampleCenters(canvas, [...window.phase5Aircraft.values()]);
                }
                """);
    }

    private static void assertCanonicalAltitude(JsonNode aircraft) {
        JsonNode altitude = aircraft.path("altitude");
        assertTrue(altitude.isTextual());
        assertTrue(altitude.textValue().matches("0|[1-9][0-9]{0,4}"));
        assertTrue(Integer.parseInt(altitude.textValue()) <= 60_000);
    }
}
