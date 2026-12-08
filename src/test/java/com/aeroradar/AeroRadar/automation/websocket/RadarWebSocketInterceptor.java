package com.aeroradar.AeroRadar.automation.websocket;

import com.microsoft.playwright.Page;
import com.microsoft.playwright.WebSocketFrame;
import com.microsoft.playwright.WebSocketRoute;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import static com.aeroradar.AeroRadar.automation.websocket.InterceptedFrame.ForwardingStatus;

/** Owns a dedicated Playwright page and keeps its routing and diagnostics on the page's owner thread. */
public final class RadarWebSocketInterceptor implements AutoCloseable {
    public static final int DEFAULT_HISTORY_LIMIT = 64;
    public static final int DEFAULT_QUEUE_CAPACITY = 64;

    public record MutationRecord(InterceptedFrame frame, FrameMutationPolicy.Mutation change) {}

    public enum ConnectionEventType { OPENED, CLOSED }
    public enum CloseOrigin { BROWSER, SERVER, INTERCEPTOR, PAGE }
    public record ConnectionEvent(long connectionId, ConnectionEventType type, String streamId,
                                  CloseOrigin closeOrigin, Integer closeCode, long observedNanos) {}

    private final Page page;
    private final FrameMutationPolicy mutationPolicy;
    private final Deque<MutationRecord> mutations = new ArrayDeque<>();
    private final InterceptionMode mode;
    private final int queueCapacity;
    private final FibonacciDelayPolicy policy = new FibonacciDelayPolicy();
    private final Deque<DelayedFrame> delayHistory = new ArrayDeque<>();
    private int highWaterMark;
    private long cancelled;
    private long overflows;
    private final Thread owner = Thread.currentThread();
    private final int historyLimit;
    private final Consumer<InterceptedFrame> observer;
    private final Set<Connection> active = new HashSet<>();
    private final Deque<InterceptedFrame> frames = new ArrayDeque<>();
    private final Deque<ConnectionEvent> events = new ArrayDeque<>();
    private boolean closed;
    private long intercepted;
    private long forwarded;
    private long snapshots;
    private long aircraftUpdates;
    private long parsingFailures;
    private long duplicateOrOutdated;
    private long missingSequences;
    private long streamMismatches;
    private long forwardingFailures;
    private long closedBeforeForwarding;
    private long connectionsOpened;
    private long connectionsClosed;
    private long minLatency = Long.MAX_VALUE;
    private long maxLatency;

    public RadarWebSocketInterceptor(Page page, URI dashboard) {
        this(page, dashboard, DEFAULT_HISTORY_LIMIT, frame -> {});
    }

    public RadarWebSocketInterceptor(Page page, URI dashboard, int historyLimit, Consumer<InterceptedFrame> observer) {
        this(page, dashboard, historyLimit, observer, InterceptionMode.PASS_THROUGH, DEFAULT_QUEUE_CAPACITY);
    }

    public RadarWebSocketInterceptor(Page page, URI dashboard, InterceptionMode mode) {
        this(page, dashboard, DEFAULT_HISTORY_LIMIT, frame -> {}, mode, DEFAULT_QUEUE_CAPACITY);
    }

    public RadarWebSocketInterceptor(Page page, URI dashboard, int historyLimit, Consumer<InterceptedFrame> observer,
                                    InterceptionMode mode, int queueCapacity) {
        this(page, dashboard, historyLimit, observer, mode, queueCapacity, FrameMutationPolicy.IDENTITY);
    }

    public RadarWebSocketInterceptor(Page page, URI dashboard, int historyLimit, Consumer<InterceptedFrame> observer,
                                    InterceptionMode mode, int queueCapacity, FrameMutationPolicy mutationPolicy) {
        URI endpoint = endpointFor(dashboard);
        this.mutationPolicy = Objects.requireNonNull(mutationPolicy);
        if (queueCapacity < 1) throw new IllegalArgumentException("Queue capacity must be positive");
        this.mode = Objects.requireNonNull(mode);
        this.queueCapacity = queueCapacity;
        if (historyLimit < 1) throw new IllegalArgumentException("History limit must be positive");
        if (!"about:blank".equals(page.url())) {
            throw new IllegalArgumentException("Install radar routing on a fresh page before navigation");
        }
        this.page = page;
        this.historyLimit = historyLimit;
        this.observer = Objects.requireNonNull(observer);
        page.routeWebSocket(url -> endpoint.equals(URI.create(url)), this::connect);
        page.onClose(ignored -> pageClosed());
    }

    private void connect(WebSocketRoute browser) {
        checkOwner();
        if (closed) {
            browser.close(closeOptions(1000, "Interception finished"));
            return;
        }
        WebSocketRoute server = browser.connectToServer();
        Connection connection = new Connection(++connectionsOpened, browser, server, queueCapacity);
        active.add(connection);
        retain(events, new ConnectionEvent(connection.id, ConnectionEventType.OPENED, null, null, null, System.nanoTime()));
        // Keeping the browser's onMessage unregistered preserves Playwright's upstream pass-through.
        server.onMessage(frame -> receive(connection, frame));
        browser.onClose((code, reason) -> requestClose(connection, CloseOrigin.BROWSER, code, reason));
        server.onClose((code, reason) -> serverClosed(connection, code, reason));
    }

    private void receive(Connection connection, WebSocketFrame frame) {
        checkOwner();
        long receivedAt = System.nanoTime();
        long index = ++intercepted;
        String original = frame.text();
        InterceptedFrame.Metadata metadata = InterceptedFrame.inspect(original);
        observeSequence(connection, metadata);
        if (closed || connection.closingFrom != null || !active.contains(connection)) {
            closedBeforeForwarding++;
            publish(new InterceptedFrame(index, connection.id, original, metadata, receivedAt, null,
                    ForwardingStatus.CONNECTION_CLOSED));
            return;
        }
        long connectionIndex = ++connection.received;
        if (mode == InterceptionMode.PASS_THROUGH) {
            dispatch(connection, new Pending(index, frame, original, metadata, receivedAt, connectionIndex, 0, 0));
            return;
        }
        long delay = policy.delayMillis(connectionIndex);
        var queue = connection.queue;
        var pending = new Pending(index, frame, original, metadata, receivedAt, connectionIndex, delay,
                Math.min(queue.size() + 1, queueCapacity));
        if (!queue.offer(receivedAt, MILLISECONDS.toNanos(delay), pending)) {
            overflows++;
            complete(connection, pending, null, ForwardingStatus.OVERFLOW);
        } else {
            highWaterMark = Math.max(highWaterMark, queue.size());
        }
    }

    private void dispatch(Connection connection, Pending pending) {
        var change = mutationPolicy.mutate(pending.original(), pending.metadata());
        long forwardingAt = System.nanoTime();
        try {
            if (pending.original() == null) {
                connection.browser.send(pending.frame().binary());
            } else {
                connection.browser.send(change == null ? pending.original() : change.replacement());
            }
        } catch (RuntimeException failure) {
            forwardingFailures++;
            complete(connection, pending, forwardingAt, ForwardingStatus.FAILED);
            throw failure;
        }
        forwarded++;
        long latency = forwardingAt - pending.arrived();
        minLatency = Math.min(minLatency, latency);
        maxLatency = Math.max(maxLatency, latency);
        var recorded = complete(connection, pending, forwardingAt, ForwardingStatus.FORWARDED);
        if (change != null) retain(mutations, new MutationRecord(recorded, change));
    }

    private InterceptedFrame complete(Connection connection, Pending pending, Long dispatched, ForwardingStatus status) {
        var frame = new InterceptedFrame(pending.index(), connection.id, pending.original(), pending.metadata(),
                pending.arrived(), dispatched, status);
        if (mode == InterceptionMode.FIBONACCI_DELAY) {
            retain(delayHistory, new DelayedFrame(frame, pending.connectionIndex(), pending.delayMillis(),
                    pending.arrived() + MILLISECONDS.toNanos(pending.delayMillis()), pending.queueDepth()));
        }
        publish(frame);
        return frame;
    }

    /** Pumps Playwright events and submits due FIFO heads on the Playwright owner thread. */
    public void await(BooleanSupplier condition, Duration timeout) {
        checkOwner();
        if (timeout.toMillis() < 1) throw new IllegalArgumentException("Timeout must be at least 1 ms");
        page.waitForCondition(() -> {
            for (Connection connection : List.copyOf(active)) {
                while (connection.closingFrom == null && active.contains(connection)) {
                    Pending pending = connection.queue.pollDue(System.nanoTime());
                    if (pending == null) break;
                    dispatch(connection, pending);
                }
            }
            return condition.getAsBoolean();
        }, new Page.WaitForConditionOptions().setTimeout(timeout.toMillis()));
    }

    public List<MutationRecord> mutations() {
        checkOwner();
        return List.copyOf(mutations);
    }

    public List<DelayedFrame> delayedFrames() {
        checkOwner();
        return List.copyOf(delayHistory);
    }

    public DelayStatistics delayStatistics() {
        checkOwner();
        return new DelayStatistics(highWaterMark, cancelled, overflows);
    }

    private void observeSequence(Connection connection, InterceptedFrame.Metadata metadata) {
        if ("SNAPSHOT".equals(metadata.messageType())) snapshots++;
        if ("AIRCRAFT_UPDATE".equals(metadata.messageType())) aircraftUpdates++;
        if (metadata.error() != null) parsingFailures++;
        if (metadata.streamId() == null || metadata.sequenceNumber() == null) return;

        if (connection.streamId == null) connection.streamId = metadata.streamId();
        if (!connection.streamId.equals(metadata.streamId())) {
            streamMismatches++;
            return;
        }
        long sequence = metadata.sequenceNumber();
        if (sequence <= connection.lastSequence) {
            duplicateOrOutdated++;
        } else {
            missingSequences += sequence - connection.lastSequence - 1;
            connection.lastSequence = sequence;
        }
    }

    private void publish(InterceptedFrame frame) {
        retain(frames, frame);
        observer.accept(frame);
    }

    private void requestClose(Connection connection, CloseOrigin from, Integer code, String reason) {
        checkOwner();
        if (!active.contains(connection) || connection.closingFrom != null) return;
        connection.closingFrom = from;
        cancelPending(connection);
        // The upstream leg is a native browser WebSocket and accepts only these caller-supplied codes.
        Integer wireCode = code != null && (code == 1000 || code >= 3000 && code <= 4999) ? code : null;
        connection.server.close(closeOptions(wireCode, reason));
    }

    private void serverClosed(Connection connection, Integer code, String reason) {
        checkOwner();
        CloseOrigin origin = connection.closingFrom == null ? CloseOrigin.SERVER : connection.closingFrom;
        if (finish(connection, origin, code)) {
            connection.browser.close(closeOptions(code, reason));
        }
    }

    private boolean finish(Connection connection, CloseOrigin origin, Integer code) {
        if (!active.remove(connection)) return false;
        cancelPending(connection);
        // Keep retired routes inert until Playwright disposes them with the page.
        connection.server.onMessage(ignored -> {});
        connection.server.onClose((ignoredCode, ignoredReason) -> {});
        connection.browser.onClose((ignoredCode, ignoredReason) -> {});
        connectionsClosed++;
        retain(events, new ConnectionEvent(connection.id, ConnectionEventType.CLOSED, connection.streamId,
                origin, code, System.nanoTime()));
        return true;
    }

    private void cancelPending(Connection connection) {
        while (connection.queue.size() > 0) {
            cancelled++;
            complete(connection, connection.queue.removeFirst(), null, ForwardingStatus.CANCELLED);
        }
    }

    private void pageClosed() {
        checkOwner();
        closed = true;
        List.copyOf(active).forEach(connection -> finish(connection, CloseOrigin.PAGE, null));
    }

    public List<InterceptedFrame> frames() {
        checkOwner();
        return List.copyOf(frames);
    }

    public List<ConnectionEvent> connectionEvents() {
        checkOwner();
        return List.copyOf(events);
    }

    public InterceptionStatistics statistics() {
        checkOwner();
        return new InterceptionStatistics(intercepted, forwarded, snapshots, aircraftUpdates, parsingFailures,
                duplicateOrOutdated, missingSequences, streamMismatches, forwardingFailures, closedBeforeForwarding,
                connectionsOpened, connectionsClosed, forwarded == 0 ? null : minLatency,
                forwarded == 0 ? null : maxLatency);
    }

    private <T> void retain(Deque<T> history, T entry) {
        if (history.size() == historyLimit) history.removeFirst();
        history.addLast(entry);
    }

    @Override
    public void close() {
        checkOwner();
        if (closed) return;
        closed = true;
        try {
            List.copyOf(active).forEach(connection -> requestClose(connection, CloseOrigin.INTERCEPTOR, 1000,
                    "Interception finished"));
            if (!active.isEmpty() && !page.isClosed()) {
                page.waitForCondition(() -> active.isEmpty() || page.isClosed(),
                        new Page.WaitForConditionOptions().setTimeout(5_000));
            }
        } finally {
            try {
                if (!page.isClosed()) page.close();
            } finally {
                pageClosed();
            }
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Radar interception belongs to its Playwright owner thread");
        }
    }

    private static WebSocketRoute.CloseOptions closeOptions(Integer code, String reason) {
        var options = new WebSocketRoute.CloseOptions();
        if (code != null) options.setCode(code);
        if (reason != null) options.setReason(reason);
        return options;
    }

    private static URI endpointFor(URI dashboard) {
        String scheme = Objects.toString(dashboard.getScheme(), "").toLowerCase(Locale.ROOT);
        String host = dashboard.getHost();
        if (!("http".equals(scheme) || "https".equals(scheme))
                || !("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host))
                || dashboard.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Radar routing requires a loopback HTTP dashboard");
        }
        boolean secure = "https".equals(scheme);
        int port = dashboard.getPort() == (secure ? 443 : 80) ? -1 : dashboard.getPort();
        try {
            return new URI(secure ? "wss" : "ws", null, host, port, "/ws/radar", null, null);
        } catch (URISyntaxException invalid) {
            throw new IllegalArgumentException("Invalid radar dashboard URI", invalid);
        }
    }

    private record Pending(long index, WebSocketFrame frame, String original, InterceptedFrame.Metadata metadata,
                           long arrived, long connectionIndex, long delayMillis, int queueDepth) {}

    private static final class Connection {
        private final long id;
        private final WebSocketRoute browser;
        private final WebSocketRoute server;
        private final DelayedFrameQueue<Pending> queue;
        private long received;
        private String streamId;
        private long lastSequence;
        private CloseOrigin closingFrom;

        private Connection(long id, WebSocketRoute browser, WebSocketRoute server, int capacity) {
            this.id = id;
            this.browser = browser;
            this.server = server;
            this.queue = new DelayedFrameQueue<>(capacity);
        }
    }
}
