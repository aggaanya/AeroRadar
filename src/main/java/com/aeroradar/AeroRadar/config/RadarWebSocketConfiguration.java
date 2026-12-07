package com.aeroradar.AeroRadar.config;

import com.aeroradar.AeroRadar.simulation.SimulationScheduler;
import com.aeroradar.AeroRadar.websocket.RadarSessionManager;
import com.aeroradar.AeroRadar.websocket.RadarWebSocketHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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

    public RadarWebSocketConfiguration(RadarWebSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/radar").addInterceptors(new LoopbackHandshake());
    }

    @Bean
    SimulationScheduler simulationScheduler(SimulationProperties properties, RadarSessionManager sessions,
                                            @Value("${aeroradar.simulation.scheduling-enabled:true}") boolean enabled) {
        return new SimulationScheduler(properties.tickDuration(), enabled, sessions::advanceTick);
    }

    private static class LoopbackHandshake implements HandshakeInterceptor {
        @Override
        public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Map<String, Object> attributes) {
            InetSocketAddress remote = request.getRemoteAddress();
            String host = request.getURI().getHost();
            boolean local = remote != null && remote.getAddress() != null && remote.getAddress().isLoopbackAddress()
                    && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host));
            if (!local) {
                response.setStatusCode(HttpStatus.FORBIDDEN);
            }
            return local;
        }

        @Override
        public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Exception exception) {
        }
    }
}
