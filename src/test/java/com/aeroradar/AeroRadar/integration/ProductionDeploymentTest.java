
package com.aeroradar.AeroRadar.integration;

import com.aeroradar.AeroRadar.websocket.RadarSessionManager;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.WaitUntilState;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("production")
class ProductionDeploymentTest {
    private static final String TEST_PASSWORD = "fixture-only";
    private static final AtomicReference<String> BACKEND = new AtomicReference<>();
    private static Path tlsDirectory;
    private static HttpsServer frontend;
    private static SSLContext tls;

    @LocalServerPort int backendPort;
    @Autowired RadarSessionManager sessions;

    @DynamicPropertySource
    static void configureTls(DynamicPropertyRegistry registry) throws Exception {
        tlsDirectory = Files.createTempDirectory("radar-tls-test-");
        Path keyStore = tlsDirectory.resolve("loopback.p12");
        var keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
        var command = new ProcessBuilder(keytool.toString(), "-genkeypair", "-keyalg", "RSA", "-keysize", "2048",
                "-storetype", "PKCS12", "-keystore", keyStore.toString(), "-storepass", TEST_PASSWORD,
                "-alias", "radar-test", "-dname", "CN=localhost", "-ext", "SAN=ip:127.0.0.1", "-validity", "2")
                .redirectErrorStream(true).start();
        try {
            if (!command.waitFor(20, java.util.concurrent.TimeUnit.SECONDS) || command.exitValue() != 0) {
                throw new IOException("Could not generate the temporary test certificate");
            }
            KeyStore keys = KeyStore.getInstance("PKCS12");
            char[] password = TEST_PASSWORD.toCharArray();
            try (var input = Files.newInputStream(keyStore)) {
                keys.load(input, password);
            }
            var keyFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyFactory.init(keys, password);
            var trustFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustFactory.init(keys);
            tls = SSLContext.getInstance("TLS");
            tls.init(keyFactory.getKeyManagers(), trustFactory.getTrustManagers(), null);
            frontend = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            frontend.setHttpsConfigurator(new HttpsConfigurator(tls));
            frontend.createContext("/", ProductionDeploymentTest::serveStatic);
            frontend.start();
            registry.add("FRONTEND_ORIGIN", ProductionDeploymentTest::frontendOrigin);
            registry.add("server.ssl.enabled", () -> "true");
            registry.add("server.ssl.key-store", () -> keyStore.toUri().toString());
            registry.add("server.ssl.key-store-type", () -> "PKCS12");
            registry.add("server.ssl.key-store-password", () -> TEST_PASSWORD);
        } catch (Exception failure) {
            stopFrontend();
            throw failure;
        } finally {
            if (command.isAlive()) command.destroyForcibly();
        }
    }

    @AfterAll
    static void stopFrontend() throws IOException {
        if (frontend != null) frontend.stop(0);
        if (tlsDirectory != null) {
            Files.deleteIfExists(tlsDirectory.resolve("loopback.p12"));
            Files.deleteIfExists(tlsDirectory);
        }
    }

    @Test
    void exposesHealthAndConfigurationWithExactCorsAndNoCredentials() throws Exception {
        try (var http = HttpClient.newBuilder().sslContext(tls).build()) {
            assertEquals("{\"status\":\"UP\"}", request(http, "/health", null, false).body());
            var config = request(http, "/api/radar/config", frontendOrigin(), false);
            assertEquals(200, config.statusCode());
            assertEquals(frontendOrigin(), config.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
            assertTrue(config.headers().firstValue("Access-Control-Allow-Credentials").isEmpty());
            var payload = new com.fasterxml.jackson.databind.ObjectMapper().readTree(config.body());
            assertEquals(6, payload.path("roster").size());
            assertEquals(960, payload.path("width").asInt());
            var preflight = request(http, "/api/radar/config", frontendOrigin(), true);
            assertEquals(200, preflight.statusCode());
            assertEquals("GET", preflight.headers().firstValue("Access-Control-Allow-Methods").orElseThrow());
            for (String origin : List.of("https://other.example", "null", frontendOrigin() + ".example")) {
                for (boolean options : List.of(false, true)) {
                    var denied = request(http, "/api/radar/config", origin, options);
                    assertEquals(403, denied.statusCode(), origin);
                    assertTrue(denied.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
                }
            }
        }
    }

    @Test
    void allowsOnlyExactWebSocketOriginAndKeepsStreamReadOnly() {
        var websocket = URI.create(backendOrigin().replace("https:", "wss:") + "/ws/radar");
        try (var http = HttpClient.newBuilder().sslContext(tls).build()) {
            var received = new java.util.concurrent.CompletableFuture<String>();
            var closed = new java.util.concurrent.CompletableFuture<Integer>();
            var socket = http.newWebSocketBuilder().header("Origin", frontendOrigin())
                    .buildAsync(websocket, new java.net.http.WebSocket.Listener() {
                        private final StringBuilder message = new StringBuilder();

                        @Override
                        public java.util.concurrent.CompletionStage<?> onText(java.net.http.WebSocket socket,
                                                                              CharSequence part, boolean last) {
                            message.append(part);
                            if (last && !received.isDone()) received.complete(message.toString());
                            if (last) message.setLength(0);
                            socket.request(1);
                            return null;
                        }

                        @Override
                        public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket socket,
                                                                               int code, String reason) {
                            closed.complete(code);
                            return null;
                        }
                    }).orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).join();
            try {
                assertTrue(received.orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).join().contains("\"type\":\"SNAPSHOT\""));
                socket.sendText("unsupported client write", true).join();
                assertEquals(1008, closed.orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).join());
            } finally {
                socket.abort();
            }
            for (String origin : new String[]{null, "null", "https://other.example", backendOrigin()}) {
                var builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5));
                if (origin != null) builder.header("Origin", origin);
                var rejection = assertThrows(CompletionException.class, () -> builder
                        .buildAsync(websocket, new java.net.http.WebSocket.Listener() {}).join());
                var handshake = assertInstanceOf(WebSocketHandshakeException.class, rejection.getCause());
                assertEquals(403, handshake.getResponse().statusCode(), origin);
            }
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    @Test
    void rendersAndTracksAcrossSeparateHttpsAndWssOrigins() {
        BACKEND.set(backendOrigin());
        var errors = new ArrayList<String>();
        var sockets = new ArrayList<String>();
        var configRequests = new ArrayList<String>();
        try (var playwright = Playwright.create(new Playwright.CreateOptions()
                     .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             var browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
             var context = browser.newContext(new com.microsoft.playwright.Browser.NewContextOptions()
                     .setIgnoreHTTPSErrors(true).setViewportSize(1440, 960))) {
            Page page = context.newPage();
            page.onPageError(errors::add);
            page.onConsoleMessage(message -> { if ("error".equals(message.type())) errors.add(message.text()); });
            page.onRequest(request -> { if (request.url().endsWith("/api/radar/config")) configRequests.add(request.url()); });
            page.onWebSocket(socket -> sockets.add(socket.url()));
            page.addInitScript("""
                    window.radarObservations = {gray: false, tracks: {}, events: [], socket: null};
                    const Base = window.WebSocket;
                    window.WebSocket = class extends Base {
                        constructor(url) {
                            super(url);
                            radarObservations.socket = this;
                            this.addEventListener('message', event => {
                                const message = JSON.parse(event.data);
                                if (message.type === 'AIRCRAFT_UPDATE') {
                                    const aircraft = message.payload.aircraft;
                                    radarObservations.tracks[aircraft.aircraftId] = aircraft;
                                }
                            });
                        }
                    };
                    document.addEventListener('radar:frame', event => {
                        if (event.detail.snapshot && document.querySelector('#loading').textContent === '6') {
                            radarObservations.gray = true;
                        }
                    });
                    document.addEventListener('radar:diagnostic', event => {
                        const events = radarObservations.events;
                        if (events.length === 64) events.shift();
                        events.push(event.detail);
                    });
                    """);
            assertEquals(200, page.navigate(frontendOrigin(), new Page.NavigateOptions()
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)).status());
            assertThat(page.locator("#active")).hasText("6");
            assertEquals(true, page.evaluate("radarObservations.gray"));
            assertEquals(List.of(backendOrigin() + "/api/radar/config"), configRequests);

            var center = markerCenter(page);
            page.mouse().move(center.getFirst(), center.getLast());
            assertThat(page.locator("#callsign")).hasText("AERO01");
            page.mouse().down();
            page.mouse().move(center.getFirst() + 15, center.getLast());
            page.mouse().up();
            page.waitForFunction("() => radarObservations.events.some(e => e.type === 'annotation-dragged' && e.aircraftId === 'AR-01' && e.annotationX === 15)");
            assertThat(page.locator("#track-status")).hasAttribute("data-confirmed", "false");
            center = markerCenter(page);
            page.mouse().click(center.getFirst(), center.getLast());
            assertThat(page.locator("#tracked-callsign")).hasText("AERO01");
            page.mouse().move(1, 1);
            String x = page.locator("#coordinate-x").innerText();
            assertThat(page.locator("#coordinate-x")).not().hasText(x);
            assertThat(page.locator("#track-mode")).hasText("Tracking confirmed");

            page.evaluate("radarObservations.socket.close(4001, 'Test reconnect')");
            assertThat(page.locator("#reconnections")).hasText("1");
            assertThat(page.locator("#active")).hasText("6");
            String wss = backendOrigin().replace("https:", "wss:") + "/ws/radar";
            assertEquals(List.of(wss, wss), sockets);
            assertTrue(errors.isEmpty(), errors.toString());
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> sessions.activeSessions() == 0);
    }

    private static List<Double> markerCenter(Page page) {
        List<?> coordinates = (List<?>) page.evaluate("""
                () => {
                    const point = radarObservations.tracks['AR-01'];
                    const r = document.querySelector('#radar').getBoundingClientRect();
                    const scale = Math.min(r.width / 960, r.height / 640);
                    return [r.left + (r.width - 960 * scale) / 2 + point.x * scale,
                            r.top + (r.height - 640 * scale) / 2 + point.y * scale];
                }
                """);
        return coordinates.stream().map(value -> ((Number) value).doubleValue()).toList();
    }

    private HttpResponse<String> request(HttpClient http, String path, String origin, boolean options)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(backendOrigin() + path)).timeout(Duration.ofSeconds(5));
        if (origin != null) request.header("Origin", origin);
        if (options) request.header("Access-Control-Request-Method", "GET")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody());
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void serveStatic(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            byte[] content;
            if ("/js/runtime-config.js".equals(path)) {
                content = ("export const backendOrigin = \"" + BACKEND.get() + "\";\n").getBytes(StandardCharsets.UTF_8);
            } else {
                if ("/".equals(path)) path = "/index.html";
                if (!path.matches("/(?:index\\.html|js/[a-z-]+\\.js|css/[a-z-]+\\.css)")) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                try (var data = ProductionDeploymentTest.class.getResourceAsStream("/static" + path)) {
                    if (data == null) {
                        exchange.sendResponseHeaders(404, -1);
                        return;
                    }
                    content = data.readAllBytes();
                }
            }
            String mime = path.endsWith(".js") ? "text/javascript" : path.endsWith(".css") ? "text/css" : "text/html";
            exchange.getResponseHeaders().set("Content-Type", mime + "; charset=UTF-8");
            exchange.sendResponseHeaders(200, content.length);
            exchange.getResponseBody().write(content);
        }
    }

    private static String frontendOrigin() {
        return "https://127.0.0.1:" + frontend.getAddress().getPort();
    }

    private String backendOrigin() {
        return "https://127.0.0.1:" + backendPort;
    }
}
