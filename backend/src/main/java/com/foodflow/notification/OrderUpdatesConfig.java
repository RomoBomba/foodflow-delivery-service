package com.foodflow.notification;

import com.foodflow.identity.IdentityQueryService;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionIdListener;
import jakarta.servlet.http.HttpSessionListener;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.security.Principal;
import java.util.Map;

@Configuration
@EnableWebSocket
@EnableAsync(proxyTargetClass = true)
@EnableScheduling
public class OrderUpdatesConfig implements WebSocketConfigurer {
    private final OrderUpdatesSocket socket;
    private final IdentityQueryService identity;

    public OrderUpdatesConfig(OrderUpdatesSocket socket, IdentityQueryService identity) {
        this.socket = socket;
        this.identity = identity;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socket, "/api/order-events").addInterceptors(new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                           WebSocketHandler handler, Map<String, Object> attributes) {
                var servlet = ((ServletServerHttpRequest) request).getServletRequest();
                HttpSession session = servlet.getSession(false);
                Principal principal = request.getPrincipal();
                if (session == null || principal == null) {
                    response.setStatusCode(HttpStatus.UNAUTHORIZED);
                    return false;
                }
                attributes.put(OrderUpdatesSocket.AUDIENCE,
                        new OrderUpdatesSocket.Audience(identity.getUserId(principal.getName()), session, session.getId()));
                return true;
            }

            @Override
            public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Exception exception) { }
        });
    }

    @Bean
    ServletListenerRegistrationBean<SessionChanges> orderSocketSessionListener() {
        return new ServletListenerRegistrationBean<>(new SessionChanges(socket));
    }

    private record SessionChanges(OrderUpdatesSocket socket) implements HttpSessionListener, HttpSessionIdListener {
        @Override
        public void sessionDestroyed(HttpSessionEvent event) {
            socket.closeForSession(event.getSession().getId());
        }

        @Override
        public void sessionIdChanged(HttpSessionEvent event, String oldSessionId) {
            socket.closeForSession(oldSessionId);
        }
    }
}
