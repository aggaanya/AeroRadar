package com.aeroradar.AeroRadar.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.net.URI;

@Configuration(proxyBeanMethods = false)
@Profile("production")
public class ProductionWebConfiguration implements WebMvcConfigurer {
    private final String frontendOrigin;

    public ProductionWebConfiguration(@Value("${FRONTEND_ORIGIN:}") String frontendOrigin) {
        this.frontendOrigin = requireHttpsOrigin(frontendOrigin);
    }

    static String requireHttpsOrigin(String origin) {
        try {
            URI uri = URI.create(origin);
            if ("https".equals(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && (uri.getPort() == -1 || uri.getPort() > 0 && uri.getPort() < 65536 && uri.getPort() != 443)
                    && origin.equals("https://" + uri.getHost().toLowerCase(java.util.Locale.ROOT)
                            + (uri.getPort() == -1 ? "" : ":" + uri.getPort()))) {
                return origin;
            }
        } catch (IllegalArgumentException ignored) {
            // Report the setting name without logging the supplied value.
        }
        throw new IllegalArgumentException("FRONTEND_ORIGIN must be one canonical HTTPS origin without a trailing slash");
    }

    String frontendOrigin() {
        return frontendOrigin;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/radar/config")
                .allowedOrigins(frontendOrigin)
                .allowedMethods("GET")
                .allowCredentials(false);
    }
}
