package com.aeroradar.AeroRadar.websocket;

import com.aeroradar.AeroRadar.config.WebSocketProperties;
import jakarta.websocket.Session;
import org.apache.tomcat.websocket.Constants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.NativeWebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public final class RadarWebSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(RadarWebSocketHandler.class);
    private final RadarSessionManager sessions;
    private final long sendTimeoutMillis;

    public RadarWebSocketHandler(RadarSessionManager sessions, WebSocketProperties properties) {
        this.sessions = sessions;
        sendTimeoutMillis = properties.sendTimeout().toMillis();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) {
        if (socket instanceof NativeWebSocketSession nativeSocket) {
            Session session = nativeSocket.getNativeSession(Session.class);
            if (session != null) {
                session.getUserProperties().put(Constants.BLOCKING_SEND_TIMEOUT_PROPERTY, sendTimeoutMillis);
                session.getUserProperties().put(Constants.SESSION_CLOSE_TIMEOUT_PROPERTY, sendTimeoutMillis);
            }
        }
        sessions.register(socket);
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        sessions.disconnect(socket, CloseStatus.POLICY_VIOLATION);
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession socket, BinaryMessage message) {
        sessions.disconnect(socket, CloseStatus.POLICY_VIOLATION);
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable error) {
        log.warn("radar_transport_error failureType={}", error.getClass().getSimpleName());
        sessions.disconnect(socket, CloseStatus.SERVER_ERROR);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        sessions.disconnect(socket, CloseStatus.NORMAL);
    }
}
