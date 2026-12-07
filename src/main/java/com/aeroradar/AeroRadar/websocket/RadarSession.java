package com.aeroradar.AeroRadar.websocket;

import com.fasterxml.jackson.databind.ObjectWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.function.Consumer;

import static com.aeroradar.AeroRadar.validation.AircraftStateValidator.MAX_SEQUENCE_NUMBER;

final class RadarSession {
    private static final Logger log = LoggerFactory.getLogger(RadarSession.class);

    private final UUID streamId = UUID.randomUUID();
    private final WebSocketSession socket;
    private final ObjectWriter json;
    private final int capacity;
    private final Consumer<RadarSession> onExit;
    private final Thread writer;
    private final ArrayDeque<RadarMessage> pending = new ArrayDeque<>();
    private long sequence;
    private CloseStatus closeStatus;

    RadarSession(WebSocketSession socket, ObjectWriter json, int capacity, Consumer<RadarSession> onExit) {
        this.socket = socket;
        this.json = json;
        this.capacity = capacity;
        this.onExit = onExit;
        writer = Thread.ofPlatform().daemon().name("radar-writer-" + streamId).unstarted(this::writeMessages);
    }

    String id() {
        return socket.getId();
    }

    UUID streamId() {
        return streamId;
    }

    void start() {
        writer.start();
    }

    synchronized boolean enqueue(RadarMessage.Type type, String timestamp, RadarMessage.Payload payload) {
        if (closeStatus != null || pending.size() == capacity || sequence == MAX_SEQUENCE_NUMBER) {
            return false;
        }
        pending.addLast(new RadarMessage(type, streamId, ++sequence, timestamp, payload));
        notifyAll();
        return true;
    }

    synchronized void stop(CloseStatus status) {
        if (closeStatus == null) {
            closeStatus = status;
            pending.clear();
            notifyAll();
        }
    }

    boolean awaitExit(Duration timeout) throws InterruptedException {
        return writer.join(timeout);
    }

    void interrupt() {
        writer.interrupt();
    }

    private synchronized RadarMessage nextMessage() throws InterruptedException {
        while (pending.isEmpty() && closeStatus == null) {
            wait();
        }
        return pending.pollFirst();
    }

    private void writeMessages() {
        try {
            RadarMessage message;
            while ((message = nextMessage()) != null) {
                if (!socket.isOpen()) {
                    stop(CloseStatus.NORMAL);
                    break;
                }
                socket.sendMessage(new TextMessage(json.writeValueAsString(message)));
            }
        } catch (InterruptedException interrupted) {
            stop(CloseStatus.GOING_AWAY);
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException failure) {
            stop(CloseStatus.SERVER_ERROR);
            log.warn("radar_send_failed streamId={} failureType={}", streamId, failure.getClass().getSimpleName());
        } finally {
            try {
                closeSocket(socket, statusForClose());
            } finally {
                onExit.accept(this);
            }
        }
    }

    private synchronized CloseStatus statusForClose() {
        return closeStatus == null ? CloseStatus.SERVER_ERROR : closeStatus;
    }

    static void closeSocket(WebSocketSession socket, CloseStatus status) {
        if (socket.isOpen()) {
            try {
                socket.close(status);
            } catch (IOException | RuntimeException failure) {
                log.debug("radar_close_failed failureType={}", failure.getClass().getSimpleName());
            }
        }
    }
}
