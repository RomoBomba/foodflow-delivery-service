package com.foodflow.notification;

import jakarta.servlet.http.HttpSession;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class OrderUpdatesSocket extends TextWebSocketHandler {
    static final String AUDIENCE = "foodflowAudience";
    private static final TextMessage CHANGED = new TextMessage("changed");
    private static final TextMessage HEARTBEAT = new TextMessage("heartbeat");
    private final ConcurrentMap<String, Connection> connections = new ConcurrentHashMap<>();

    record Audience(UUID userId, HttpSession httpSession, String httpSessionId) {
        boolean isValid() {
            try {
                httpSession.getCreationTime();
                return httpSessionId.equals(httpSession.getId());
            } catch (IllegalStateException expired) {
                return false;
            }
        }
    }

    private record Connection(Audience audience, WebSocketSession socket) { }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (!(session.getAttributes().get(AUDIENCE) instanceof Audience audience)) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        session.setTextMessageSizeLimit(1024);
        session.setBinaryMessageSizeLimit(1024);
        var connection = new Connection(audience, new ConcurrentWebSocketSessionDecorator(session, 5_000, 32_768));
        connections.put(session.getId(), connection);
        if (!audience.isValid()) {
            close(connection, CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        Connection connection = connections.get(session.getId());
        if (connection != null) {
            close(connection, CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        session.close(CloseStatus.POLICY_VIOLATION);
    }

    void closeForSession(String sessionId) {
        connections.values().stream()
                .filter(connection -> connection.audience().httpSessionId().equals(sessionId))
                .forEach(connection -> close(connection, CloseStatus.POLICY_VIOLATION));
    }

    @Async
    @TransactionalEventListener
    public void onChange(NotificationSignal signal) {
        connections.values().stream()
                .filter(connection -> signal.recipients().contains(connection.audience().userId()))
                .forEach(connection -> send(connection, CHANGED));
    }

    @Scheduled(fixedDelay = 20_000)
    public void heartbeat() {
        connections.values().forEach(connection -> send(connection, HEARTBEAT));
    }

    private void send(Connection connection, TextMessage message) {
        if (!connection.audience().isValid()) {
            close(connection, CloseStatus.POLICY_VIOLATION);
            return;
        }
        try {
            connection.socket().sendMessage(message);
        } catch (IOException | RuntimeException closed) {
            close(connection, CloseStatus.SERVER_ERROR);
        }
    }

    private void close(Connection connection, CloseStatus status) {
        if (!connections.remove(connection.socket().getId(), connection)) return;
        try {
            connection.socket().close(status);
        } catch (IOException | RuntimeException closed) {
            // The transport can close while the session is being removed.
        }
    }
}
