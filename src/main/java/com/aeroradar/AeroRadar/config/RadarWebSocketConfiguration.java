package com.aeroradar.AeroRadar.config;

import com.aeroradar.AeroRadar.simulation.SimulationScheduler;
import com.aeroradar.AeroRadar.websocket.RadarSessionManager;
import com.aeroradar.AeroRadar.websocket.RadarWebSocketHandler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.net.InetSocketAddress;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableWebSocket
@EnableConfigurationProperties(WebSocketProperties.class)
public class RadarWebSocketConfiguration implements WebSocketConfigurer {
    private final RadarWebSocketHandler handler;

    private final ProductionWebConfiguration production;

    public RadarWebSocketConfiguration(RadarWebSocketHandler handler,
                                       ObjectProvider<ProductionWebConfiguration> production) {
        this.handler = handler;
        this.production = production.getIfAvailable();
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var endpoint = registry.addHandler(handler, "/ws/radar");
        if (production == null) {
            endpoint.addInterceptors(new LoopbackHandshake());
        } else {
            String origin = production.frontendOrigin();
            endpoint.setAllowedOrigins(origin).addInterceptors(new ExactOriginHandshake(origin));
        }
    }

    @Bean
    SimulationScheduler simulationScheduler(SimulationProperties properties, RadarSessionManager sessions,
                                            @Value("${aeroradar.simulation.scheduling-enabled:true}") boolean enabled) {
        return new SimulationScheduler(properties.tickDuration(), enabled, sessions::advanceTick);
    }

    private record ExactOriginHandshake(String origin) implements HandshakePolicy {
        @Override
        public boolean allows(ServerHttpRequest request) {
            return java.util.List.of(origin).equals(request.getHeaders().get(HttpHeaders.ORIGIN));
        }
    }

    private static class LoopbackHandshake implements HandshakePolicy {
        @Override
        public boolean allows(ServerHttpRequest request) {
            InetSocketAddress remote = request.getRemoteAddress();
            String host = request.getURI().getHost();
            return remote != null && remote.getAddress() != null && remote.getAddress().isLoopbackAddress()
                    && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host));
        }
    }

    private interface HandshakePolicy extends HandshakeInterceptor {
        boolean allows(ServerHttpRequest request);

        @Override
        default boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Map<String, Object> attributes) {
            boolean allowed = allows(request);
            if (!allowed) {
                response.setStatusCode(HttpStatus.FORBIDDEN);
            }
            return allowed;
        }

        @Override
        default void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Exception exception) {
        }
    }
}
