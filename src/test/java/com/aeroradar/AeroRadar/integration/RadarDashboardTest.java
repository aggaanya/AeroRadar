package com.aeroradar.AeroRadar.integration;

import com.aeroradar.AeroRadar.model.AircraftState;
import com.aeroradar.AeroRadar.simulation.AircraftSimulationService;
import com.aeroradar.AeroRadar.websocket.RadarSessionManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {
        "aeroradar.simulation.scheduling-enabled=false", "aeroradar.simulation.width=800",
        "aeroradar.simulation.height=500"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RadarDashboardTest {
    private static final List<Integer> GRAY = List.of(156, 163, 175, 255);
    private static final List<Integer> GREEN = List.of(55, 229, 138, 255);
    private static final List<Integer> AMBER = List.of(245, 207, 69, 255);
    private static final List<Integer> BACKGROUND = List.of(16, 24, 33, 255);
    private static final int WIDTH = 800;
    private static final int HEIGHT = 500;

    @LocalServerPort int port;
    @Autowired AircraftSimulationService simulation;
    @Autowired RadarSessionManager sessions;
    @Autowired ObjectMapper json;

    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page page;
    private final List<String> errors = new ArrayList<>();
    private final List<URI> requests = new ArrayList<>();
    private final List<String> writtenFrames = new ArrayList<>();

    @BeforeAll
    void startChromium() {
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    @BeforeEach
    void reset() {
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
        simulation.reset();
        errors.clear();
        requests.clear();
        writtenFrames.clear();
    }

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
            context = null;
        }
    }

    @AfterAll
    void closeBrowser() {
        try {
            if (browser != null) browser.close();
        } finally {
            if (playwright != null) playwright.close();
        }
    }

    @Test
    void rendersDashboardAndAcceptsRealLoopbackUpdates() throws Exception {
        open(1440, 960, 1, false, false);
        ready();
        assertEquals("AeroRadar | Real-Time Air Traffic Simulation", page.title());
        for (String panel : List.of("Airspace overview", "Radar scope", "Track details", "Aircraft roster",
                "Stream status", "Event log")) {
            assertThat(page.getByRole(com.microsoft.playwright.options.AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName(panel).setExact(true))).isVisible();
        }
        assertThat(page.locator("#radar")).isVisible();
        assertThat(page.locator("#connection")).hasText("Connected");
        assertThat(page.locator("#roster tr:visible")).hasCount(6);
        assertThat(page.locator("#loading")).hasText("6");
        assertThat(page.locator("#sequence")).hasText("1");
        assertTrue((Boolean) page.evaluate("new Set(Array.from(document.querySelectorAll('#roster tr'), r => r.dataset.aircraftId)).size === 6"));
        for (AircraftState state : simulation.snapshot()) {
            assertEquals(GRAY, pixel(state));
        }
        assertEquals(BACKGROUND, page.locator("#radar").evaluate("c => Array.from(c.getContext('2d').getImageData(3, 3, 1, 1).data)"));

        AircraftState latest = sessions.advanceTick();
        painted(2);
        assertEquals(GREEN, pixel(latest));
        assertThat(page.locator("#active")).hasText("1");
        assertThat(page.locator("#received")).hasText("2");
        assertThat(page.locator("#updated")).containsText("Z");
        assertTrue(requests.stream().allMatch(uri -> List.of("http", "ws").contains(uri.getScheme())
                && uri.getPort() == port && "127.0.0.1".equals(uri.getHost())), requests.toString());
        assertEquals(List.of(), errors);
        assertEquals(List.of(), writtenFrames);
    }

    @Test
    void paintsSixSolidGrayCoresBeforeApplyingBufferedUpdatesInOrder() throws Exception {
        open(1440, 960, 1, true, false);
        waitEvent("snapshot-received");
        assertEquals(0, size("window.radarTestFrames.length"));
        AircraftState first = sessions.advanceTick();
        AircraftState second = sessions.advanceTick();
        waitUntil("window.radarTestEvents.some(e => e.type === 'loading-frame-queued' && e.queuedCount === 2)");
        assertEquals(1, size("window.radarTestPending.size"));
        page.evaluate("window.radarTestResume()");
        ready();
        painted(3);
        assertEquals(6, size("""
                window.radarTestFrames.find(f => f.snapshot).colors.filter(
                  core => core.every(rgba => rgba.join(',') === '156,163,175,255')).length
                """));
        assertTrue((Boolean) page.evaluate("""
                () => {
                    const firstPaint = window.radarTestFrames.find(f => f.snapshot);
                    const updated = window.radarTestFrames.find(f => f.sequenceNumber === 3);
                    return firstPaint.sequenceNumber === 1 && updated.frame >= firstPaint.frame + 2
                        && window.radarTestEvents.some(e => e.type === 'snapshot-ready' && e.queuedCount === 2);
                }
                """));
        assertEquals(GREEN, pixel(first));
        assertEquals(GREEN, pixel(second));
        assertThat(page.locator("#active")).hasText("2");
        assertThat(page.locator("#sequence")).hasText("3");
        assertEquals(List.of(), errors);
    }

    @Test
    void validatesStrictWireValuesAndPreservesLastAcceptedState() throws Exception {
        open(1200, 900, 1, false, false);
        ready();
        assertEquals(Boolean.TRUE, page.evaluate("""
                async () => {
                    const {AircraftStore} = await import('/js/state-store.js');
                    const {RadarRenderer} = await import('/js/radar-renderer.js');
                    const config = await (await fetch('/api/radar/config')).json();
                    const id = config.roster[0].aircraftId;
                    const stream = '3fd8df76-26ff-4aca-98f6-5800b66461ab';
                    const other = '161a3cbd-686d-4056-8565-ee97ad574f95';
                    const state = entry => ({...entry, x: 120, y: 120, altitude: '35000', heading: 90, speed: 440, status: 'LOADING'});
                    const row = state(config.roster[0]);
                    const message = (sequenceNumber, aircraft, streamId = stream) => JSON.stringify({
                       type: sequenceNumber === 1 ? 'SNAPSHOT' : 'AIRCRAFT_UPDATE', streamId, sequenceNumber,
                       timestamp: '2026-12-07T13:14:48.095Z', payload: {aircraft}
                    });
                    const assert = (condition, name) => { if (!condition) throw new Error(name); };
                    const rows = config.roster.map((entry, index) => ({...state(entry), x: 120 + 90 * index}));
                    const store = new AircraftStore(config);
                    assert(store.apply(message(1, rows), 0).action === 'SNAPSHOT', 'valid snapshot');
                    const prior = store.aircraftById(id);
                    assert(Object.isFrozen(prior) && Object.isFrozen(prior.state), 'immutable accepted record');
                    const active = {...row, status: 'ACTIVE'};
                    const faults = [
                        [{altitude: '35000.75'}, 'INVALID_ALTITUDE_FORMAT'],
                        [{altitude: '1e+7'}, 'INVALID_ALTITUDE_FORMAT'],
                        [{altitude: '035000'}, 'INVALID_ALTITUDE_FORMAT'],
                        [{altitude: '35000\\n'}, 'INVALID_ALTITUDE_FORMAT'],
                        [{altitude: 35000}, 'INVALID_ALTITUDE_FORMAT'],
                        [{altitude: null}, 'INVALID_ALTITUDE_FORMAT'],
                        [{altitude: '60001'}, 'ALTITUDE_OUT_OF_RANGE'],
                        [{x: config.width - config.inset + 1}, 'INVALID_COORDINATE'],
                        [{x: '120'}, 'INVALID_COORDINATE'],
                        [{status: 'STALE'}, 'INVALID_STATUS'],
                        [{aircraftId: 'AR-99'}, 'INVALID_AIRCRAFT_ID'],
                        [{callsign: 'WRONG'}, 'INVALID_CALLSIGN'],
                        [{speed: 2.5}, 'INVALID_SPEED'],
                        [{heading: 360}, 'INVALID_HEADING']
                    ];
                    for (const [index, [patch, expected]] of faults.entries()) {
                        const sequence = index + 2;
                        const rejected = store.apply(message(sequence, {...active, ...patch}), sequence);
                        assert(rejected.code === expected && rejected.action === 'UPDATE_REJECTED', expected);
                        assert(store.stats().sequence === sequence && store.aircraftById(id) === prior, 'atomic replacement');
                    }
                    assert(store.view(100, 12000)[0].status === 'ERROR', 'diagnostic projection');
                    const sample = document.createElement('canvas');
                    sample.style.width = config.width + 'px';
                    sample.style.height = config.height + 'px';
                    document.body.append(sample);
                    try {
                        const renderer = new RadarRenderer(sample, config);
                        renderer.resize();
                        renderer.draw(store.view(100, 12000), {offset: () => ({x: 0, y: 0})});
                        const errorColor = sample.getContext('2d').getImageData(
                            Math.floor(row.x * sample.width / config.width),
                            Math.floor(row.y * sample.height / config.height), 1, 1).data;
                        assert(Array.from(errorColor).join(',') === '251,92,102,255', 'solid red error core');
                    } finally {
                        sample.remove();
                    }
                    const next = faults.length + 2;
                    assert(store.apply(message(next, {...active, altitude: '60000'}), 200).action === 'UPDATE', 'recovery');
                    assert(store.aircraftById(id).state.altitude === '60000', 'canonical string');
                    assert(store.view(201, 12000)[0].status === 'ACTIVE', 'error cleared');
                    const serverError = JSON.stringify({type: 'VALIDATION_ERROR', streamId: stream, sequenceNumber: next + 1,
                        timestamp: '2026-12-07T13:14:48.095Z', payload: {code: 'INVALID_ALTITUDE_FORMAT', aircraftId: id,
                            field: 'altitude', receivedValue: '1e+7', lastAcceptedSequenceNumber: next}});
                    assert(store.apply(serverError, 202).action === 'SERVER_ERROR', 'server diagnostic');
                    assert(store.aircraftById(id).acceptedSequence === next, 'server error preserves accepted sequence');
                    assert(store.apply(message(next, active), 203).action === 'IGNORE', 'duplicate');
                    assert(store.apply(message(next + 2, active, other), 204).code === 'STREAM_ID_MISMATCH', 'wrong stream');
                    assert(store.apply(message(next + 3, active), 205).code === 'SEQUENCE_MISMATCH', 'gap');
                    assert(store.apply('{', 206).code === 'INVALID_JSON', 'invalid JSON');
                    const date = JSON.parse(message(next + 2, active));
                    date.timestamp = '2026-02-30T00:00:00.000Z';
                    assert(store.apply(JSON.stringify(date), 207).code === 'INVALID_TIMESTAMP', 'nonexistent calendar date');
                    store.beginConnection();
                    const bad = rows.slice();
                    bad[5] = bad[0];
                    assert(store.apply(message(1, bad, other), 208).code === 'DUPLICATE_AIRCRAFT', 'atomic snapshot validation');
                    assert(store.aircraftById(id).acceptedSequence === next, 'bad snapshot preserves old position');
                    assert(store.apply(message(1, rows, other), 209).action === 'SNAPSHOT', 'fresh stream');
                    return true;
                }
                """));
    }

    @Test
    void supportsHoverFifteenPixelDragAndASeparateTrustedConfirmation() throws Exception {
        open(1440, 960, 1, false, false);
        ready();
        AircraftState target = simulation.snapshot().getFirst();
        var start = viewport(target);
        page.mouse().move(start.get(0).doubleValue(), start.get(1).doubleValue());
        assertThat(page.locator("#callsign")).hasText("AERO01");
        assertThat(page.locator("#track-mode")).hasText("Hovered");
        page.mouse().down();
        page.mouse().move(start.get(0).doubleValue() + 15, start.get(1).doubleValue());
        AircraftState liveUpdate = sessions.advanceTick();
        painted(2);
        page.mouse().up();
        waitEvent("annotation-dragged");
        assertEquals(15, size("window.radarTestEvents.find(e => e.type === 'annotation-dragged').annotationX"));
        assertEquals(0, size("window.radarTestEvents.find(e => e.type === 'annotation-dragged').annotationY"));
        assertEquals(0, size("window.radarTestEvents.filter(e => e.type === 'confirmation-click').length"));
        assertEquals(Boolean.FALSE, page.locator("#radar").evaluate("c => c.hasPointerCapture(window.radarTestPointerId)"));
        assertThat(page.locator("#tracked-callsign")).isHidden();
        assertEquals(GREEN, pixel(liveUpdate));
        assertEquals(liveUpdate, simulation.findById("AR-01").orElseThrow());

        var moved = viewport(liveUpdate);
        page.mouse().click(moved.get(0).doubleValue(), moved.get(1).doubleValue());
        waitEvent("confirmation-click");
        assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
        assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
        assertThat(page.locator("#diagnostics")).containsText("Tracking confirmed · AR-01");
        assertThat(page.locator("#aircraft-sequence")).hasText("2");
        assertEquals(1, size("window.radarTestEvents.filter(e => e.type === 'confirmation-click').length"));
        assertTrue((Boolean) page.evaluate("""
                () => {
                    const events = window.radarTestEvents;
                    const up = events.find(e => e.type === 'annotation-dragged');
                    const click = events.find(e => e.type === 'confirmation-click');
                    return up.trusted && click.trusted && click.at >= up.at && Number.isFinite(click.pointerX)
                        && click.aircraftId === 'AR-01' && click.lastAcceptedSequenceNumber === 2
                        && click.annotationX === 15 && click.streamId === up.streamId;
                }
                """));
        assertEquals(List.of(), writtenFrames);
    }

    @Test
    void confirmsTheAircraftHitOnPressEvenWhenLiveUpdatesMoveItAwayBeforeRelease() throws Exception {
        open(1440, 960, 1, false, false);
        ready();
        AircraftState initial = sessions.advanceTick();
        painted(2);
        assertEquals(GREEN, pixel(initial));
        var pressed = viewport(initial);
        page.mouse().move(pressed.get(0).doubleValue(), pressed.get(1).doubleValue());
        page.mouse().down();
        waitEvent("pointer-down");

        for (int tick = 0; tick < 18; tick++) sessions.advanceTick();
        painted(20);
        AircraftState advanced = simulation.findById("AR-01").orElseThrow();
        assertTrue(viewport(advanced).get(0).doubleValue() - pressed.get(0).doubleValue() > 12);
        page.mouse().up();

        assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
        assertThat(page.locator("#callsign")).hasText("AERO01");
        assertEquals(Boolean.FALSE, page.locator("#radar").evaluate("c => c.hasPointerCapture(window.radarTestPointerId)"));

        var other = viewport(simulation.findById("AR-02").orElseThrow());
        page.mouse().move(other.get(0).doubleValue(), other.get(1).doubleValue());
        assertThat(page.locator("#callsign")).hasText("AERO02");
        assertThat(page.locator("#aircraft-id")).containsText("Hover preview");
        assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
        assertThat(page.locator("#tracked-callsign")).hasText("AERO01");

        page.mouse().move(10, 10);
        for (int tick = 0; tick < 6; tick++) sessions.advanceTick();
        painted(26);
        AircraftState tracked = simulation.findById("AR-01").orElseThrow();
        assertTrue(tracked.x() > advanced.x());
        assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");
        assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
        assertThat(page.locator("#callsign")).hasText("AERO01");
        assertThat(page.locator("#aircraft-sequence")).hasText("26");
        assertEquals(GREEN, pixel(tracked));
        assertEquals(List.of(255, 220, 120, 255), pixel(tracked, 0, -12));
        assertEquals(List.of(), writtenFrames);
    }

    @Test
    void pointerCancellationRestoresTheOffsetAndReleasesCapture() throws Exception {
        open(1440, 960, 1, false, false);
        ready();
        var point = viewport(simulation.snapshot().getFirst());
        page.mouse().move(point.get(0).doubleValue(), point.get(1).doubleValue());
        page.mouse().down();
        page.mouse().move(point.get(0).doubleValue() + 20, point.get(1).doubleValue());
        waitEvent("drag-started");
        page.locator("#radar").evaluate("""
                c => c.dispatchEvent(new PointerEvent('pointercancel', {pointerId: window.radarTestPointerId, bubbles: true}))
                """);
        waitEvent("pointer-cancelled");
        assertEquals(0, size("window.radarTestEvents.find(e => e.type === 'pointer-cancelled').annotationX"));
        assertEquals(Boolean.FALSE, page.locator("#radar").evaluate("c => c.hasPointerCapture(window.radarTestPointerId)"));
        page.mouse().up();
        assertEquals(0, size("window.radarTestEvents.filter(e => e.type === 'confirmation-click').length"));
    }

    @Test
    void usesIsotropicGeometryWithLetterboxingDprAndScrolling() throws Exception {
        open(1440, 950, 2, false, false);
        ready();
        page.setViewportSize(560, 730);
        waitUntil("document.querySelector('#radar').width === Math.round(document.querySelector('#radar').getBoundingClientRect().width * 2)");
        page.evaluate("window.scrollTo(0, 220)");
        waitUntil("window.scrollY > 0");
        AircraftState target = simulation.snapshot().get(1);
        var point = viewport(target);
        assertEquals(GRAY, pixel(target));
        page.mouse().move(point.get(0).doubleValue(), point.get(1).doubleValue());
        assertThat(page.locator("#callsign")).hasText("AERO02");
        assertEquals(Boolean.TRUE, page.evaluate("""
                async () => {
                    const g = await import('/js/geometry.js');
                    const canvas = document.getElementById('radar');
                    const r = canvas.getBoundingClientRect();
                    const fit = g.fitRadar(r.width, r.height, 800, 500);
                    const initial = {x: 130.1, y: 342.4};
                    const at = g.logicalToCanvas(initial, fit);
                    const back = g.canvasToLogical(at, fit);
                    const viewport = g.backingToViewport({
                        x: at.x * canvas.width / r.width, y: at.y * canvas.height / r.height
                    }, r, canvas.width, canvas.height);
                    return fit.y > 0 && canvas.width >= 2 * r.width - 1 && Math.abs(initial.x - back.x) < .001
                        && Math.abs(initial.y - back.y) < .001 && Math.abs(viewport.y - (at.y + r.top)) < .001
                        && window.innerWidth === document.documentElement.scrollWidth;
                }
                """));
        page.getByRole(com.microsoft.playwright.options.AriaRole.BUTTON, new Page.GetByRoleOptions().setName("AERO03")).focus();
        page.keyboard().press("Enter");
        assertThat(page.locator("button[aria-pressed=true]")).hasText("AERO03");
    }

    @Test
    void stalePixelsRecoverFromRealRoundRobinUpdatesWithoutChangingLastGoodState() throws Exception {
        open(1440, 960, 1, false, false);
        ready();
        page.evaluate("""
                () => {
                    const nativeNow = performance.now.bind(performance);
                    window.radarTestTimeOffset = 0;
                    Object.defineProperty(performance, 'now', {value: () => nativeNow() + window.radarTestTimeOffset});
                }
                """);
        AircraftState first = sessions.advanceTick();
        painted(2);
        page.evaluate("window.radarTestTimeOffset += 1499");
        assertThat(page.locator("#stale")).hasText("0");
        page.evaluate("window.radarTestTimeOffset += 12001");
        assertThat(page.locator("#stale")).hasText("6");
        assertEquals(AMBER, pixel(first));
        assertEquals(first, simulation.findById("AR-01").orElseThrow());
        AircraftState next = sessions.advanceTick();
        painted(3);
        assertEquals(GREEN, pixel(next));
        assertThat(page.locator("#stale")).hasText("5");
        assertThat(page.locator("#connection")).hasText("Connected");
    }

    @Test
    void reconnectsOnceWithFreshGraySnapshotAndIgnoresOldSocketCallbacks() throws Exception {
        open(1440, 960, 1, false, true);
        ready();
        String firstId = (String) page.evaluate("window.radarTestFrames.find(f => f.snapshot).streamId");
        sessions.advanceTick();
        painted(2);
        page.evaluate("window.radarTestSockets[0].close(4001, 'Controlled test disconnect')");
        waitEvent("reconnect-scheduled");
        waitUntil("window.radarTestEvents.filter(e => e.type === 'snapshot-ready').length === 2");
        assertNotEquals(firstId, page.evaluate("window.radarTestFrames.filter(f => f.snapshot).at(-1).streamId"));
        assertThat(page.locator("#loading")).hasText("6");
        assertThat(page.locator("#sequence")).hasText("1");
        assertThat(page.locator("#reconnections")).hasText("1");
        assertEquals(GRAY, pixel(simulation.snapshot().getFirst()));
        page.evaluate("""
                () => {
                   const obsolete = window.radarTestSockets[0];
                   obsolete.dispatchEvent(new MessageEvent('message', {data: '{'}));
                   obsolete.dispatchEvent(new CloseEvent('close', {code: 1006}));
                }
                """);
        assertEquals(1, size("window.radarTestEvents.filter(e => e.type === 'reconnect-scheduled').length"));
        assertThat(page.locator("#rejected")).hasText("0");
        AircraftState next = sessions.advanceTick();
        waitUntil("window.radarTestFrames.at(-1).sequenceNumber === 2");
        assertEquals(GREEN, pixel(next));
        page.evaluate("""
                () => {
                    const closeDuringBackoff = event => {
                        if (event.detail.type !== 'reconnect-scheduled') return;
                        document.removeEventListener('radar:diagnostic', closeDuringBackoff);
                        queueMicrotask(() => {
                            window.dispatchEvent(new PageTransitionEvent('pagehide'));
                            window.radarTestDisposed = true;
                        });
                    };
                    document.addEventListener('radar:diagnostic', closeDuringBackoff);
                    window.radarTestSockets.at(-1).close(4001, 'Controlled teardown during backoff');
                }
                """);
        waitUntil("window.radarTestDisposed === true");
        page.clock().fastForward(5_000);
        waitUntil("window.radarTestSockets.every(socket => socket.readyState === WebSocket.CLOSED)");
        assertEquals(2, size("window.radarTestSockets.length"));
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
        assertEquals(List.of(), errors);
    }

    @Test
    void boundsTheLoadingQueueAndDiagnosticHistory() throws Exception {
        open(1440, 960, 1, true, false);
        waitEvent("snapshot-received");
        for (int tick = 1; tick <= 64; tick++) {
            sessions.advanceTick();
            waitUntil("window.radarTestEvents.some(e => e.type === 'loading-frame-queued' && e.queuedCount === " + tick + ")");
        }
        sessions.advanceTick();
        waitUntil("window.radarTestEvents.some(e => e.code === 'LOADING_QUEUE_OVERFLOW')");
        waitUntil("window.radarTestEvents.filter(e => e.type === 'snapshot-received').length === 2");
        assertEquals(1, size("window.radarTestPending.size"));
        page.evaluate("window.radarTestResume()");
        ready();
        assertThat(page.locator("#sequence")).hasText("1");
        assertThat(page.locator("#loading")).hasText("6");
        assertThat(page.locator("#rejected")).hasText("1");
        assertEquals(Boolean.TRUE, page.evaluate("""
                async () => {
                    const {Diagnostics} = await import('/js/diagnostics.js');
                    const log = new Diagnostics(80);
                    for (let i = 0; i < 100; i++) log.record('test', {index: i});
                    return log.total === 100 && log.recent().length === 80 && log.recent().at(-1).index === 20;
                }
                """));
        assertEquals(List.of(), errors);
    }

    private void open(int width, int height, int dpr, boolean pause, boolean clock) throws Exception {
        context = browser.newContext(new Browser.NewContextOptions().setViewportSize(width, height).setDeviceScaleFactor(dpr));
        page = context.newPage();
        page.setDefaultTimeout(6_000);
        if (clock) page.clock().install();
        page.onPageError(errors::add);
        page.onRequest(request -> requests.add(URI.create(request.url())));
        page.onWebSocket(socket -> socket.onFrameSent(frame -> writtenFrames.add(frame.text())));
        page.addInitScript("""
                (() => {
                    window.radarTestEvents = [];
                    window.radarTestFrames = [];
                    window.radarTestSockets = [];
                    const Native = window.WebSocket;
                    window.WebSocket = class extends Native {
                        constructor(...args) { super(...args); window.radarTestSockets.push(this); }
                    };
                    document.addEventListener('radar:diagnostic', e => window.radarTestEvents.push(e.detail));
                    document.addEventListener('pointerdown', e => { window.radarTestPointerId = e.pointerId; });
                    const points = %s;
                    document.addEventListener('radar:frame', e => {
                        const data = {...e.detail};
                        if (data.snapshot) {
                            const c = document.querySelector('#radar');
                            const r = c.getBoundingClientRect();
                            const scale = Math.min(r.width / %d, r.height / %d);
                            const context = c.getContext('2d');
                            data.colors = points.map(p => [[0,0], [2,0], [0,2], [-2,0], [0,-2]].map(([dx,dy]) => {
                                const x = (r.width - %d * scale) / 2 + p.x * scale + dx;
                                const y = (r.height - %d * scale) / 2 + p.y * scale + dy;
                                return Array.from(context.getImageData(
                                    Math.floor(x * c.width / r.width), Math.floor(y * c.height / r.height), 1, 1).data);
                            }));
                        }
                        window.radarTestFrames.push(data);
                    });
                    const nativeRequest = window.requestAnimationFrame.bind(window);
                    const nativeCancel = window.cancelAnimationFrame.bind(window);
                    let paused = %b;
                    let next = -1;
                    const pending = window.radarTestPending = new Map();
                    window.requestAnimationFrame = callback => {
                        if (!paused) return nativeRequest(callback);
                        const id = next--;
                        pending.set(id, callback);
                        return id;
                    };
                    window.cancelAnimationFrame = id => { if (!pending.delete(id)) nativeCancel(id); };
                    window.radarTestResume = () => {
                        paused = false;
                        for (const callback of pending.values()) nativeRequest(callback);
                        pending.clear();
                    };
                })();
                """.formatted(json.writeValueAsString(simulation.snapshot()), WIDTH, HEIGHT, WIDTH, HEIGHT, pause));
        assertEquals(200, page.navigate("http://127.0.0.1:" + port + "/").status());
    }

    private void ready() {
        waitEvent("snapshot-ready");
    }

    private void waitEvent(String name) {
        waitUntil("window.radarTestEvents.some(e => e.type === '" + name + "')");
    }

    private void painted(long sequence) {
        waitUntil("window.radarTestFrames.some(f => f.sequenceNumber === " + sequence + ")");
    }

    private void waitUntil(String expression) {
        page.waitForFunction("() => " + expression, null,
                new Page.WaitForFunctionOptions().setPollingInterval(20).setTimeout(6_000));
    }

    private int size(String expression) {
        return ((Number) page.evaluate(expression)).intValue();
    }

    private List<?> pixel(AircraftState state) {
        return pixel(state, 0, 0);
    }

    private List<?> pixel(AircraftState state, int offsetX, int offsetY) {
        return (List<?>) page.locator("#radar").evaluate("""
                (c, point) => {
                    const r = c.getBoundingClientRect();
                    const scale = Math.min(r.width / point.width, r.height / point.height);
                    const x = (r.width - point.width * scale) / 2 + point.x * scale + point.offsetX;
                    const y = (r.height - point.height * scale) / 2 + point.y * scale + point.offsetY;
                    return Array.from(c.getContext('2d').getImageData(
                      Math.floor(x * c.width / r.width), Math.floor(y * c.height / r.height), 1, 1).data);
                }
                """, Map.of("x", state.x(), "y", state.y(), "width", WIDTH, "height", HEIGHT,
                "offsetX", offsetX, "offsetY", offsetY));
    }

    @SuppressWarnings("unchecked")
    private List<Number> viewport(AircraftState state) {
        return (List<Number>) page.locator("#radar").evaluate("""
                (c, point) => {
                    const r = c.getBoundingClientRect();
                    const scale = Math.min(r.width / point.width, r.height / point.height);
                    return [r.left + (r.width - point.width * scale) / 2 + point.x * scale,
                      r.top + (r.height - point.height * scale) / 2 + point.y * scale];
                }
                """, geometry(state));
    }

    private Map<String, Object> geometry(AircraftState state) {
        return Map.of("x", state.x(), "y", state.y(), "width", WIDTH, "height", HEIGHT);
    }
}
